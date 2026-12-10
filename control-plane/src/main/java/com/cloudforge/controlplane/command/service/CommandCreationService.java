package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.dto.CommandCreationResult;
import com.cloudforge.controlplane.command.exception.CommandIdempotencyViolationClassifier;
import com.cloudforge.controlplane.command.validation.CommandPayloadValidator;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

/**
 * Public internal service for durable command creation.
 *
 * Coordinates request validation, transactional creation
 * and recovery from concurrent idempotency collisions.
 */
@Service
public class CommandCreationService {

    private final CommandPayloadValidator payloadValidator;

    private final CommandCreationTransaction creationTransaction;

    private final CommandIdempotencyViolationClassifier
            violationClassifier;

    // ========================================================
    // A. Constructor dependency injection
    // ========================================================

    public CommandCreationService(

            CommandPayloadValidator payloadValidator,

            CommandCreationTransaction creationTransaction,

            CommandIdempotencyViolationClassifier violationClassifier

    ) {

        this.payloadValidator =
                Objects.requireNonNull(payloadValidator);

        this.creationTransaction =
                Objects.requireNonNull(creationTransaction);

        this.violationClassifier =
                Objects.requireNonNull(violationClassifier);
    }

    // ========================================================
    // B. Public command creation operation
    // ========================================================

    /**
     * Creates a durable logical command or returns
     * an existing compatible command.
     *
     * Must not be invoked inside an existing transaction.
     */
    @Transactional(
            propagation = Propagation.NEVER
    )
    public CommandCreationResult create(
            CommandCreationRequest request
    ) {

        Objects.requireNonNull(
                request,
                "Command creation request is required"
        );

        payloadValidator.validate(request);

        try {

            return creationTransaction.create(request);

        } catch (RuntimeException failure) {

            // Unrelated failures must propagate unchanged.

            if (!violationClassifier
                    .isIdempotencyViolation(failure)) {

                throw failure;
            }

            // The failed creation transaction has already
            // completed rollback through its Spring proxy.
            //
            // Recovery executes in a separate transaction.

            return recoverCollision(request, failure);
        }
    }

    // ========================================================
    // C. Concurrent idempotency collision recovery
    // ========================================================

    private CommandCreationResult recoverCollision(

            CommandCreationRequest request,

            RuntimeException originalFailure

    ) {

        return creationTransaction
                .recoverIdempotencyCollision(request)
                .orElseThrow(() -> originalFailure);
    }
}