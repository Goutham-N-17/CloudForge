package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.controlplane.command.entity.Command;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable snapshot returned by command creation.
 *
 * A successful request may create a new command
 * or return an existing compatible command.
 */
public record CommandCreationResult(

        UUID commandId,

        UUID nodeId,

        CommandType commandType,

        UUID idempotencyKey,

        CommandStatus status,

        int attemptCount,

        int maxAttempts,

        Instant availableAt,

        Instant expiresAt,

        Instant createdAt,

        Instant completedAt,

        boolean newlyCreated

) {

    // ========================================================
    // A. Result validation
    // ========================================================

    public CommandCreationResult {

        Objects.requireNonNull(
                commandId,
                "Command ID is required"
        );

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                commandType,
                "Command type is required"
        );

        Objects.requireNonNull(
                idempotencyKey,
                "Idempotency key is required"
        );

        Objects.requireNonNull(
                status,
                "Command status is required"
        );

        Objects.requireNonNull(
                availableAt,
                "Availability timestamp is required"
        );

        Objects.requireNonNull(
                expiresAt,
                "Expiration timestamp is required"
        );

        Objects.requireNonNull(
                createdAt,
                "Creation timestamp is required"
        );

        if (!CommandLimits.isValidMaxAttempts(maxAttempts)|| attemptCount < 0
        || attemptCount > maxAttempts) {

            throw new IllegalArgumentException(
                    "Invalid command attempt information"
            );
        }

        if (availableAt.isBefore(createdAt)
                || !availableAt.isBefore(expiresAt)) {

            throw new IllegalArgumentException(
                    "Invalid command scheduling timestamps"
            );
        }

        if (status.isTerminal()
                != (completedAt != null)) {

            throw new IllegalArgumentException(
                    "Invalid command completion information"
            );
        }

        if (completedAt != null
                && completedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Completion cannot precede creation"
            );
        }

        if (newlyCreated
                && (status != CommandStatus.PENDING
                    || attemptCount != 0)) {

            throw new IllegalArgumentException(
                    "New command must be pending and unclaimed"
            );
        }
    }

    // ========================================================
    // B. Entity-to-result factory
    // ========================================================

    public static CommandCreationResult from(

            Command command,

            boolean newlyCreated

    ) {

        Objects.requireNonNull(
                command,
                "Command is required"
        );

        return new CommandCreationResult(
                command.getId(),
                command.getNodeId(),
                command.getCommandType(),
                command.getIdempotencyKey(),
                command.getStatus(),
                command.getAttemptCount(),
                command.getMaxAttempts(),
                command.getAvailableAt(),
                command.getExpiresAt(),
                command.getCreatedAt(),
                command.getCompletedAt(),
                newlyCreated
        );
    }

    // ========================================================
    // C. Convenience method
    // ========================================================

    public boolean isIdempotentReplay() {

        return !newlyCreated;
    }
}