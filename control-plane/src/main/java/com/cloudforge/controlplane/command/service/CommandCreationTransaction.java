package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.dto.CommandCreationResult;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.exception.CommandCreationException;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.validation.CommandIdempotencyValidator;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;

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
 * Internal transactional command creation component.
 *
 * Owns the database transaction responsible for
 * creating a durable logical command.
 */
@Service
public class CommandCreationTransaction {

    private final NodeRepository nodeRepository;

    private final CommandRepository commandRepository;

    private final CommandNodeEligibilityPolicy eligibilityPolicy;

    private final CommandIdempotencyValidator idempotencyValidator;

    private final EntityManager entityManager;

    private final Clock clock;

    // ========================================================
    // A. Constructor dependency injection
    // ========================================================

    public CommandCreationTransaction(

            NodeRepository nodeRepository,

            CommandRepository commandRepository,

            CommandNodeEligibilityPolicy eligibilityPolicy,

            CommandIdempotencyValidator idempotencyValidator,

            EntityManager entityManager,

            Clock clock

    ) {

        this.nodeRepository =
                Objects.requireNonNull(nodeRepository);

        this.commandRepository =
                Objects.requireNonNull(commandRepository);

        this.eligibilityPolicy =
                Objects.requireNonNull(eligibilityPolicy);

        this.idempotencyValidator =
                Objects.requireNonNull(idempotencyValidator);

        this.entityManager =
                Objects.requireNonNull(entityManager);

        this.clock =
                Objects.requireNonNull(clock);
    }

    // ========================================================
    // B. Transactional creation
    // ========================================================

    /**
     * Creates a new command or returns a compatible
     * existing command.
     *
     * The caller must validate the request payload
     * before invoking this operation.
     */
    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED
    )
    public CommandCreationResult create(
            CommandCreationRequest request
    ) {

        Objects.requireNonNull(
                request,
                "Command creation request is required"
        );

        // ----------------------------------------------------
        // B.1 Fast path for an existing idempotency key
        // ----------------------------------------------------

        Optional<Command> existingCommand =
                commandRepository.findByIdempotencyKey(
                        request.idempotencyKey()
                );

        if (existingCommand.isPresent()) {

            return replay(
                    request,
                    existingCommand.get()
            );
        }

        // ----------------------------------------------------
        // B.2 Acquire target node row lock
        // ----------------------------------------------------

        Node node = nodeRepository.findByIdForUpdate(
                request.nodeId()
        ).orElseThrow(
                () -> new CommandCreationException(
                        CommandCreationException.Reason
                                .NODE_NOT_FOUND
                )
        );

        // ----------------------------------------------------
        // B.3 Recheck idempotency after acquiring the lock
        // ----------------------------------------------------

        existingCommand =
                commandRepository.findByIdempotencyKey(
                        request.idempotencyKey()
                );

        if (existingCommand.isPresent()) {

            return replay(
                    request,
                    existingCommand.get()
            );
        }

        // ----------------------------------------------------
        // B.4 Obtain authoritative server timestamp
        // ----------------------------------------------------

        Instant now = clock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        // ----------------------------------------------------
        // B.5 Validate current node eligibility
        // ----------------------------------------------------

        eligibilityPolicy.validate(
                node,
                request.commandType(),
                now
        );

        // ----------------------------------------------------
        // B.6 Calculate command scheduling timestamps
        // ----------------------------------------------------

        Instant availableAt =
                now.plus(request.initialDelay());

        Instant expiresAt =
                now.plus(request.validityDuration());

        // ----------------------------------------------------
        // B.7 Construct new pending command
        // ----------------------------------------------------

        Command command = Command.createPending(

                UUID.randomUUID(),

                request.nodeId(),

                request.commandType(),

                request.payload(),

                request.payloadVersion(),

                request.idempotencyKey(),

                request.priority(),

                request.maxAttempts(),

                availableAt,

                expiresAt,

                now
        );

        // ----------------------------------------------------
        // B.8 Insert and flush
        // ----------------------------------------------------

        entityManager.persist(command);

        entityManager.flush();

        // ----------------------------------------------------
        // B.9 Construct immutable response snapshot
        // ----------------------------------------------------

        return CommandCreationResult.from(
                command,
                true
        );
    }

    // ========================================================
// C. Independent idempotency collision recovery
// ========================================================

/**
 * Resolves an idempotency collision after the original
 * creation transaction has rolled back.
 *
 * This operation never creates or modifies commands.
 */
@Transactional(
        propagation = Propagation.REQUIRES_NEW,
        isolation = Isolation.READ_COMMITTED,
        readOnly = true
)
public Optional<CommandCreationResult>
        recoverIdempotencyCollision(
                CommandCreationRequest request
        ) {

    Objects.requireNonNull(
            request,
            "Command creation request is required"
    );

    return commandRepository.findByIdempotencyKey(
                    request.idempotencyKey()
            )
            .map(
                    existingCommand ->
                            replay(
                                    request,
                                    existingCommand
                            )
            );
}

    // ========================================================
    // D. Existing command replay
    // ========================================================

    private CommandCreationResult replay(

            CommandCreationRequest request,

            Command existingCommand

    ) {

        idempotencyValidator.validate(
                request,
                existingCommand
        );

        return CommandCreationResult.from(
                existingCommand,
                false
        );
    }
}