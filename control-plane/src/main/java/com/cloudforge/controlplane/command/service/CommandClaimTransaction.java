package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.command.CommandLimits;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.repository.CommandRepository;

import com.cloudforge.controlplane.command.security.CommandLeaseToken;
import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;

import com.cloudforge.controlplane.node.entity.Node;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Internal transactional command allocation component.
 *
 * Authenticates the requesting node, selects an eligible
 * pending command and atomically persists its execution
 * attempt.
 *
 * The raw execution lease token is never persisted.
 */
@Service
public class CommandClaimTransaction {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final CommandClaimAuthenticator authenticator;

    private final CommandClaimEligibilityPolicy eligibilityPolicy;

    private final CommandRepository commandRepository;

    private final CommandLeaseTokenService leaseTokenService;

    private final EntityManager entityManager;

    private final Clock clock;

    private final CommandLifecycleCoordinator lifecycleCoordinator =
            new CommandLifecycleCoordinator();

    // ========================================================
    // B. Constructor dependency injection
    // ========================================================

    public CommandClaimTransaction(
            CommandClaimAuthenticator authenticator,
            CommandClaimEligibilityPolicy eligibilityPolicy,
            CommandRepository commandRepository,
            CommandLeaseTokenService leaseTokenService,
            EntityManager entityManager,
            Clock clock
    ) {

        this.authenticator =
                Objects.requireNonNull(authenticator);

        this.eligibilityPolicy =
                Objects.requireNonNull(eligibilityPolicy);

        this.commandRepository =
                Objects.requireNonNull(commandRepository);

        this.leaseTokenService =
                Objects.requireNonNull(leaseTokenService);

        this.entityManager =
                Objects.requireNonNull(entityManager);

        this.clock =
                Objects.requireNonNull(clock);
    }

    // ========================================================
    // C. Transactional command allocation
    // ========================================================

    /**
     * Allocates at most one eligible pending command.
     *
     * Node authentication, command state transition
     * and execution attempt insertion occur within
     * the same database transaction.
     */
    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED
    )
    public Optional<CommandClaimResponse> claim(
            UUID nodeId,
            String rawCredential,
            CommandClaimRequest request
    ) {

        Objects.requireNonNull(
                nodeId,
                "Target node ID is required"
        );

        Objects.requireNonNull(
                request,
                "Command claim request is required"
        );

        // ----------------------------------------------------
        // C.1 Lock and authenticate the requesting node
        // ----------------------------------------------------

        Node node = authenticator.authenticateForClaim(
                nodeId,
                rawCredential,
                request
        );

        // ----------------------------------------------------
        // C.2 Validate current polling eligibility
        // ----------------------------------------------------

        Instant selectionTime = currentTime();

        eligibilityPolicy.validatePollingEligibility(
                node,
                selectionTime
        );

        // ----------------------------------------------------
        // C.3 Atomically select and lock a candidate command
        // ----------------------------------------------------

        Optional<UUID> candidateId =
                commandRepository
                        .findNextClaimableCommandIdForUpdate(
                                nodeId,
                                selectionTime,
                                !node.isReconciliationRequired()
                        );

        if (candidateId.isEmpty()) {

            return Optional.empty();
        }

        // ----------------------------------------------------
        // C.4 Obtain the selected managed command
        // ----------------------------------------------------

        Command command = commandRepository
                .findByIdForUpdate(candidateId.get())
                .orElseThrow(
                        () -> new IllegalStateException(
                                "Selected command no longer exists"
                        )
                );

        entityManager.refresh(
                command,
                LockModeType.PESSIMISTIC_WRITE
        );

        // ----------------------------------------------------
        // C.5 Verify command ownership
        // ----------------------------------------------------

        if (!nodeId.equals(command.getNodeId())) {

            throw new IllegalStateException(
                    "Selected command belongs to another node"
            );
        }

        // ----------------------------------------------------
        // C.6 Revalidate after acquiring database locks
        // ----------------------------------------------------

        Instant validationTime = currentTime();

        if (validationTime.isBefore(selectionTime)
                || validationTime.isBefore(
                        command.getUpdatedAt()
                )) {

            throw new IllegalStateException(
                    "Server time moved backwards during claiming"
            );
        }

        eligibilityPolicy.validateCommandEligibility(
                node,
                command.getCommandType(),
                validationTime
        );

        if (!command.isClaimableAt(validationTime)) {

            // The selected command may have expired
            // after candidate selection.

            return Optional.empty();
        }

        // ----------------------------------------------------
        // C.7 Generate execution lease security material
        // ----------------------------------------------------

        CommandLeaseToken leaseToken =
                leaseTokenService.generate();

        UUID attemptId = UUID.randomUUID();

        // ----------------------------------------------------
        // C.8 Obtain final allocation timestamp
        // ----------------------------------------------------

        Instant claimedAt = currentTime();

        if (claimedAt.isBefore(validationTime)) {

            throw new IllegalStateException(
                    "Server time moved backwards during claiming"
            );
        }

        eligibilityPolicy.validateCommandEligibility(
                node,
                command.getCommandType(),
                claimedAt
        );

        if (!command.isClaimableAt(claimedAt)) {

            return Optional.empty();
        }

        // ----------------------------------------------------
        // C.9 Allocate execution attempt
        // ----------------------------------------------------

        CommandAttempt attempt =
                lifecycleCoordinator.claim(
                        command,
                        attemptId,
                        node.getRegistrationEpoch(),
                        leaseToken.tokenHash(),
                        CommandLimits.leaseDuration(
                                command.getCommandType()
                        ),
                        claimedAt
                );

        // ----------------------------------------------------
        // C.10 Persist execution attempt atomically
        // ----------------------------------------------------

        entityManager.persist(attempt);

        // Hibernate dirty checking persists the
        // managed command's lifecycle transition.
        //
        // Explicit commandRepository.save(command)
        // is unnecessary.

        entityManager.flush();

        // ----------------------------------------------------
        // C.11 Construct immutable claim response
        // ----------------------------------------------------

        return Optional.of(
                buildResponse(
                        command,
                        attempt,
                        leaseToken
                )
        );
    }

    // ========================================================
    // D. Authoritative server timestamp
    // ========================================================

    private Instant currentTime() {

        return clock.instant()
                .truncatedTo(ChronoUnit.MICROS);
    }

    // ========================================================
    // E. Claim response construction
    // ========================================================

    private CommandClaimResponse buildResponse(
            Command command,
            CommandAttempt attempt,
            CommandLeaseToken leaseToken
    ) {

        return new CommandClaimResponse(

                command.getId(),

                attempt.getId(),

                command.getNodeId(),

                attempt.getRegistrationEpoch(),

                command.getCommandType(),

                command.getPayloadVersion(),

                command.getPayload(),

                attempt.getAttemptNumber(),

                command.getMaxAttempts(),

                leaseToken.rawToken(),

                attempt.getClaimedAt(),

                attempt.getLeaseExpiresAt(),

                command.getExpiresAt()
        );
    }
}