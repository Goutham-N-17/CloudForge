package com.cloudforge.agent.dto;

import com.cloudforge.agent.security.SecretFormatValidator;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable command execution assignment received
 * from the CloudForge Control Plane.
 *
 * Structural validation does not establish remote
 * authorization or current lease ownership.
 */
public record AgentCommandAssignment(

        UUID commandId,

        UUID attemptId,

        UUID nodeId,

        long registrationEpoch,

        CommandType commandType,

        int payloadVersion,

        JsonNode payload,

        int attemptNumber,

        int maxAttempts,

        String leaseToken,

        Instant claimedAt,

        Instant leaseExpiresAt,

        Instant commandExpiresAt

) {

    // ========================================================
    // A. Assignment validation
    // ========================================================

    public AgentCommandAssignment {

        Objects.requireNonNull(
                commandId,
                "Command ID is required"
        );

        Objects.requireNonNull(
                attemptId,
                "Attempt ID is required"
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
                claimedAt,
                "Claim timestamp is required"
        );

        Objects.requireNonNull(
                leaseExpiresAt,
                "Lease expiration timestamp is required"
        );

        Objects.requireNonNull(
                commandExpiresAt,
                "Command expiration timestamp is required"
        );

        // Registration generation validation.

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        // Payload contract validation.

        if (!CommandLimits.isSupportedPayloadVersion(
                payloadVersion
        )) {

            throw new IllegalArgumentException(
                    "Unsupported command payload version"
            );
        }

        if (payload == null || !payload.isObject()) {

            throw new IllegalArgumentException(
                    "Command payload must be a JSON object"
            );
        }

        // Execution attempt validation.

        if (!CommandLimits.isValidMaxAttempts(
                maxAttempts
        )) {

            throw new IllegalArgumentException(
                    "Invalid maximum execution attempts"
            );
        }

        if (attemptNumber < CommandLimits.MIN_ATTEMPTS
                || attemptNumber > maxAttempts) {

            throw new IllegalArgumentException(
                    "Invalid execution attempt number"
            );
        }

        // Canonical execution lease token validation.

        SecretFormatValidator.requireValid(
                leaseToken
        );

        // Execution timestamp ordering.

        if (!claimedAt.isBefore(leaseExpiresAt)) {

            throw new IllegalArgumentException(
                    "Lease expiration must follow claim timestamp"
            );
        }

        if (leaseExpiresAt.isAfter(commandExpiresAt)) {

            throw new IllegalArgumentException(
                    "Lease expiration exceeds command deadline"
            );
        }

        // Preserve PostgreSQL-compatible precision.

        if (!hasMicrosecondPrecision(claimedAt)
                || !hasMicrosecondPrecision(leaseExpiresAt)
                || !hasMicrosecondPrecision(commandExpiresAt)) {

            throw new IllegalArgumentException(
                    "Invalid command timestamp precision"
            );
        }

        // Prevent mutation through the original JSON object.

        payload = payload.deepCopy();
    }

    // ========================================================
    // B. Defensive payload access
    // ========================================================

    @Override
    public JsonNode payload() {

        return payload.deepCopy();
    }

    // ========================================================
    // C. Assignment identity verification
    // ========================================================

    public boolean matchesIdentity(
            UUID expectedNodeId,
            long expectedRegistrationEpoch
    ) {

        return nodeId.equals(expectedNodeId)

                && registrationEpoch
                        == expectedRegistrationEpoch;
    }

    // ========================================================
    // D. Execution lease checks
    // ========================================================

    /**
     * Checks the assignment's temporal execution window.
     *
     * This is a local timestamp check, not authoritative
     * server-side lease ownership verification.
     */
    public boolean hasValidLeaseAt(
            Instant timestamp
    ) {

        Objects.requireNonNull(
                timestamp,
                "Validation timestamp is required"
        );

        return !timestamp.isBefore(claimedAt)

                && timestamp.isBefore(leaseExpiresAt)

                && timestamp.isBefore(commandExpiresAt);
    }

    public boolean isLeaseExpiredAt(
            Instant timestamp
    ) {

        Objects.requireNonNull(
                timestamp,
                "Validation timestamp is required"
        );

        return !timestamp.isBefore(leaseExpiresAt);
    }

    public boolean isCommandExpiredAt(
            Instant timestamp
    ) {

        Objects.requireNonNull(
                timestamp,
                "Validation timestamp is required"
        );

        return !timestamp.isBefore(commandExpiresAt);
    }

    // ========================================================
    // E. Timestamp precision
    // ========================================================

    private static boolean hasMicrosecondPrecision(
            Instant timestamp
    ) {

        return timestamp.getNano() % 1000 == 0;
    }

    // ========================================================
    // F. Sensitive diagnostic output protection
    // ========================================================

    @Override
    public String toString() {

        return "AgentCommandAssignment["

                + "commandId=" + commandId

                + ", attemptId=" + attemptId

                + ", nodeId=" + nodeId

                + ", registrationEpoch="
                + registrationEpoch

                + ", commandType=" + commandType

                + ", payloadVersion=" + payloadVersion

                + ", payload=[REDACTED]"

                + ", attemptNumber=" + attemptNumber

                + ", maxAttempts=" + maxAttempts

                + ", leaseToken=[REDACTED]"

                + ", claimedAt=" + claimedAt

                + ", leaseExpiresAt=" + leaseExpiresAt

                + ", commandExpiresAt=" + commandExpiresAt

                + "]";
    }
}