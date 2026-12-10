package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable internal request for creating a logical command.
 *
 * Command identity, lifecycle state and authoritative
 * timestamps are assigned by the Control Plane.
 */
public record CommandCreationRequest(

        UUID nodeId,

        CommandType commandType,

        JsonNode payload,

        int payloadVersion,

        UUID idempotencyKey,

        int priority,

        int maxAttempts,

        Duration initialDelay,

        Duration validityDuration

) {

    // ========================================================
    // A. Compact canonical constructor
    // ========================================================

    public CommandCreationRequest {

        Objects.requireNonNull(
                nodeId,
                "Target node ID is required"
        );

        Objects.requireNonNull(
                commandType,
                "Command type is required"
        );

        Objects.requireNonNull(
                idempotencyKey,
                "Idempotency key is required"
        );

        if (payload == null || !payload.isObject()) {

            throw new IllegalArgumentException(
                    "Command payload must be a JSON object"
            );
        }

        if (!CommandLimits.isSupportedPayloadVersion(
                payloadVersion
        )) {

            throw new IllegalArgumentException(
                    "Unsupported command payload version"
            );
        }

        if (!CommandLimits.isValidPriority(priority)) {

            throw new IllegalArgumentException(
                    "Invalid command priority"
            );
        }

        if (!CommandLimits.isValidMaxAttempts(
                maxAttempts
        )) {

            throw new IllegalArgumentException(
                    "Invalid maximum attempt count"
            );
        }

        if (!CommandLimits.isValidInitialDelay(
                initialDelay
        )) {

            throw new IllegalArgumentException(
                    "Invalid initial command delay"
            );
        }

        if (!CommandLimits.isValidCommandValidity(
                validityDuration
        )) {

            throw new IllegalArgumentException(
                    "Invalid command validity duration"
            );
        }

        if (!CommandLimits.isValidSchedulingWindow(
                initialDelay,
                validityDuration
        )) {

            throw new IllegalArgumentException(
                    "Command availability must precede expiration"
            );
        }

        // Prevent callers from modifying the stored payload.

        payload = payload.deepCopy();
    }

    // ========================================================
    // B. Default configuration factory
    // ========================================================

    /**
     * Creates a request using standard command defaults.
     */
    public static CommandCreationRequest withDefaults(
            UUID nodeId,
            CommandType commandType,
            JsonNode payload,
            UUID idempotencyKey
    ) {

        return new CommandCreationRequest(
                nodeId,
                commandType,
                payload,
                CommandLimits.PAYLOAD_VERSION_1,
                idempotencyKey,
                CommandLimits.DEFAULT_PRIORITY,
                CommandLimits.DEFAULT_MAX_ATTEMPTS,
                CommandLimits.DEFAULT_INITIAL_DELAY,
                CommandLimits.DEFAULT_COMMAND_VALIDITY
        );
    }

    // ========================================================
    // C. Defensive payload accessor
    // ========================================================

    @Override
    public JsonNode payload() {

        return payload.deepCopy();
    }

    // ========================================================
    // D. Safe diagnostic representation
    // ========================================================

    @Override
    public String toString() {

        return "CommandCreationRequest["
                + "nodeId=" + nodeId
                + ", commandType=" + commandType
                + ", payload=REDACTED"
                + ", payloadVersion=" + payloadVersion
                + ", idempotencyKey=" + idempotencyKey
                + ", priority=" + priority
                + ", maxAttempts=" + maxAttempts
                + ", initialDelay=" + initialDelay
                + ", validityDuration=" + validityDuration
                + "]";
    }
}