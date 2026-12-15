package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.domain.CommandResultAuthorizationPolicy;
import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectionReason;
import com.cloudforge.controlplane.command.domain.CommandResultReplayPolicy;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.cloudforge.controlplane.command.validation.CommandResultValidator;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.workload.service.WorkloadCommandCompletion;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Performs authenticated command result reporting inside
 * a dedicated database transaction.
 *
 * <p>Database locks are acquired in the following order:</p>
 *
 * <ol>
 *     <li>Node</li>
 *     <li>Command</li>
 *     <li>Command attempt</li>
 * </ol>
 *
 * <p>The transaction supports both first-time result
 * acceptance and identical authorized terminal replays.</p>
 *
 * <p>Command and attempt lifecycle modifications are
 * persisted atomically. This component does not perform
 * automatic command retries or result submission retries.</p>
 */
@Service
public class CommandResultTransaction {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final CommandResultAuthenticator authenticator;

    private final CommandRepository commandRepository;

    private final CommandAttemptRepository attemptRepository;

    private final CommandResultAuthorizationPolicy
            authorizationPolicy;

    private final CommandResultValidator resultValidator;

    private final CommandResultReplayPolicy replayPolicy;

    private final CommandLifecycleCoordinator
            lifecycleCoordinator;

    private final WorkloadCommandCompletion workloadCompletion;

    private final EntityManager entityManager;

    private final Clock clock;

    // ========================================================
    // B. Constructor
    // ========================================================

    public CommandResultTransaction(
            CommandResultAuthenticator authenticator,
            CommandRepository commandRepository,
            CommandAttemptRepository attemptRepository,
            CommandResultAuthorizationPolicy authorizationPolicy,
            CommandResultValidator resultValidator,
            CommandResultReplayPolicy replayPolicy,
            CommandLifecycleCoordinator lifecycleCoordinator,
            WorkloadCommandCompletion workloadCompletion,
            EntityManager entityManager,
            Clock clock
    ) {

        this.authenticator =
                Objects.requireNonNull(
                        authenticator,
                        "Command result authenticator is required"
                );

        this.commandRepository =
                Objects.requireNonNull(
                        commandRepository,
                        "Command repository is required"
                );

        this.attemptRepository =
                Objects.requireNonNull(
                        attemptRepository,
                        "Command attempt repository is required"
                );

        this.authorizationPolicy =
                Objects.requireNonNull(
                        authorizationPolicy,
                        "Command result authorization policy is required"
                );

        this.resultValidator =
                Objects.requireNonNull(
                        resultValidator,
                        "Command result validator is required"
                );

        this.replayPolicy =
                Objects.requireNonNull(
                        replayPolicy,
                        "Command result replay policy is required"
                );

        this.lifecycleCoordinator =
                Objects.requireNonNull(
                        lifecycleCoordinator,
                        "Command lifecycle coordinator is required"
                );

        this.workloadCompletion =
                Objects.requireNonNull(
                        workloadCompletion,
                        "Workload command completion is required"
                );

        this.entityManager =
                Objects.requireNonNull(
                        entityManager,
                        "Entity manager is required"
                );

        this.clock =
                Objects.requireNonNull(
                        clock,
                        "Server clock is required"
                );
    }

    // ========================================================
    // C. Transactional result reporting
    // ========================================================

    /**
     * Authenticates, authorizes and persists a command result.
     *
     * <p>An identical authorized replay returns the original
     * persisted completion timestamp without applying another
     * command lifecycle transition.</p>
     *
     * @param nodeId submitting node identifier
     * @param commandId reported command identifier
     * @param rawCredential presented node credential
     * @param request execution result submission
     * @return command result acknowledgement
     */
    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED
    )
    public CommandResultResponse reportResult(
            UUID nodeId,
            UUID commandId,
            String rawCredential,
            CommandResultRequest request
    ) {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                commandId,
                "Command ID is required"
        );

        Objects.requireNonNull(
                request,
                "Command result request is required"
        );

        // ----------------------------------------------------
        // 1. Authenticate and lock the node
        // ----------------------------------------------------

        Node node =
                authenticator.authenticateForResult(
                        nodeId,
                        rawCredential,
                        request
                );

        // ----------------------------------------------------
        // 2. Retrieve and lock the command
        // ----------------------------------------------------

        Command command =
                lockCommand(commandId);

        validateCommandOwnership(
                node,
                command
        );

        // ----------------------------------------------------
        // 3. Retrieve and lock the execution attempt
        // ----------------------------------------------------

        CommandAttempt attempt =
                lockAttempt(
                        commandId,
                        request.attemptId()
                );

        // ----------------------------------------------------
        // 4. Validate execution authorization
        // ----------------------------------------------------

        authorizationPolicy.validateAuthorization(
                node,
                command,
                attempt,
                request
        );

        // ----------------------------------------------------
        // 5. Validate submitted result contents
        // ----------------------------------------------------

        resultValidator.validate(
                command.getCommandType(),
                request
        );

        // ----------------------------------------------------
        // 6. Evaluate an existing terminal result
        // ----------------------------------------------------

        Optional<CommandResultResponse> replay =
                replayPolicy.evaluateReplay(
                        command,
                        attempt,
                        request
                );

        if (replay.isPresent()) {

            return replay.get();
        }

        // ----------------------------------------------------
        // 7. Determine server completion time
        // ----------------------------------------------------

        Instant completionTime =
                clock.instant().truncatedTo(
                        ChronoUnit.MICROS
                );

        // ----------------------------------------------------
        // 8. Validate first-time result eligibility
        // ----------------------------------------------------

        authorizationPolicy.validateNewResultEligibility(
                command,
                attempt,
                completionTime
        );

        // ----------------------------------------------------
        // 9. Apply command and attempt lifecycle transitions
        // ----------------------------------------------------

        applyResult(
                command,
                attempt,
                request,
                completionTime
        );

        if (request.status() == CommandAttemptStatus.SUCCEEDED) {

            workloadCompletion.onSucceeded(
                    node,
                    command,
                    completionTime
            );
        }

        // ----------------------------------------------------
        // 10. Flush pending database changes
        // ----------------------------------------------------

        entityManager.flush();

        // ----------------------------------------------------
        // 11. Construct acknowledgement from entity state
        // ----------------------------------------------------

        return createAcceptedResponse(
                command,
                attempt
        );
    }

    // ========================================================
    // D. Command locking
    // ========================================================

    private Command lockCommand(UUID commandId) {

        Command command =
                commandRepository
                        .findByIdForUpdate(commandId)
                        .orElseThrow(
                                () -> rejected(
                                        CommandResultRejectionReason
                                                .COMMAND_NOT_FOUND
                                )
                        );

        try {

            entityManager.refresh(
                    command,
                    LockModeType.PESSIMISTIC_WRITE
            );

        } catch (EntityNotFoundException exception) {

            throw rejected(
                    CommandResultRejectionReason
                            .COMMAND_NOT_FOUND
            );
        }

        return command;
    }

    // ========================================================
    // E. Command ownership validation
    // ========================================================

    private static void validateCommandOwnership(
            Node node,
            Command command
    ) {

        if (!node.getId().equals(
                command.getNodeId()
        )) {

            throw rejected(
                    CommandResultRejectionReason
                            .COMMAND_OWNERSHIP_MISMATCH
            );
        }
    }

    // ========================================================
    // F. Execution attempt locking
    // ========================================================

    private CommandAttempt lockAttempt(
            UUID commandId,
            UUID attemptId
    ) {

        CommandAttempt attempt =
                attemptRepository
                        .findByIdAndCommandIdForUpdate(
                                attemptId,
                                commandId
                        )
                        .orElseThrow(
                                () -> rejected(
                                        CommandResultRejectionReason
                                                .ATTEMPT_NOT_FOUND
                                )
                        );

        try {

            entityManager.refresh(
                    attempt,
                    LockModeType.PESSIMISTIC_WRITE
            );

        } catch (EntityNotFoundException exception) {

            throw rejected(
                    CommandResultRejectionReason
                            .ATTEMPT_NOT_FOUND
            );
        }

        return attempt;
    }

    // ========================================================
    // G. Apply execution result
    // ========================================================

    private void applyResult(
            Command command,
            CommandAttempt attempt,
            CommandResultRequest request,
            Instant completionTime
    ) {

        switch (request.status()) {

            case SUCCEEDED ->

                lifecycleCoordinator.succeed(
                        command,
                        attempt,
                        request.result(),
                        completionTime
                );

            case FAILED ->

                lifecycleCoordinator.fail(
                        command,
                        attempt,
                        request.errorCode(),
                        request.errorMessage(),
                        request.result(),
                        false,
                        Duration.ZERO,
                        completionTime
                );

            default ->

                throw new IllegalArgumentException(
                        "Unsupported command result status"
                );
        }
    }

    // ========================================================
    // H. Newly accepted result acknowledgement
    // ========================================================

    private static CommandResultResponse createAcceptedResponse(
            Command command,
            CommandAttempt attempt
    ) {

        return new CommandResultResponse(

                command.getId(),

                attempt.getId(),

                command.getNodeId(),

                attempt.getRegistrationEpoch(),

                command.getStatus(),

                attempt.getStatus(),

                attempt.getAttemptNumber(),

                attempt.getFinishedAt(),

                false
        );
    }

    // ========================================================
    // I. Sanitized domain rejection
    // ========================================================

    private static CommandResultRejectedException rejected(
            CommandResultRejectionReason reason
    ) {

        return new CommandResultRejectedException(
                reason
        );
    }
}