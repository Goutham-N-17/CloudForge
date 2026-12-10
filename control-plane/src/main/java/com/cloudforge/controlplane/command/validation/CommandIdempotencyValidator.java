package com.cloudforge.controlplane.command.validation;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.exception.CommandCreationException;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;

/**
 * Compares incoming command creation requests against
 * immutable parameters of previously persisted commands.
 *
 * Mutable lifecycle state does not participate
 * in idempotency compatibility checks.
 */
@Component
public final class CommandIdempotencyValidator {

    // ========================================================
    // A. Compatibility validation
    // ========================================================

    public void validate(
            CommandCreationRequest request,
            Command existingCommand
    ) {

        if (!isCompatible(request, existingCommand)) {

            throw new CommandCreationException(
                    CommandCreationException.Reason
                            .IDEMPOTENCY_CONFLICT
            );
        }
    }

    // ========================================================
    // B. Original request comparison
    // ========================================================

    public boolean isCompatible(
            CommandCreationRequest request,
            Command existingCommand
    ) {

        Objects.requireNonNull(
                request,
                "Command creation request is required"
        );

        Objects.requireNonNull(
                existingCommand,
                "Existing command is required"
        );

        return request.idempotencyKey()
                    .equals(existingCommand.getIdempotencyKey())

                && request.nodeId()
                    .equals(existingCommand.getNodeId())

                && request.commandType()
                    == existingCommand.getCommandType()

                && request.payloadVersion()
                    == existingCommand.getPayloadVersion()

                && request.priority()
                    == existingCommand.getPriority()

                && request.maxAttempts()
                    == existingCommand.getMaxAttempts()

                && request.payload()
                    .equals(existingCommand.getPayload())

                && request.initialDelay()
                    .equals(originalInitialDelay(existingCommand))

                && request.validityDuration()
                    .equals(originalValidityDuration(existingCommand));
    }

    // ========================================================
    // C. Original scheduling parameters
    // ========================================================

    private Duration originalInitialDelay(
            Command command
    ) {

        return Duration.between(
                command.getCreatedAt(),
                command.getInitialAvailableAt()
        );
    }

    private Duration originalValidityDuration(
            Command command
    ) {

        return Duration.between(
                command.getCreatedAt(),
                command.getExpiresAt()
        );
    }
}