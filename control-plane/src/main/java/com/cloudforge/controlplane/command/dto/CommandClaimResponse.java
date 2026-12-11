package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Immutable response representing a successfully
 * allocated command execution attempt.
 *
 * Contains a sensitive execution lease token that
 * must never be written to application logs.
 */
public record CommandClaimResponse(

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
    // A. Lease token format
    // ========================================================

    private static final Pattern LEASE_TOKEN_PATTERN =
            Pattern.compile("[A-Za-z0-9_-]{43}");

    private static final Base64.Decoder TOKEN_DECODER =
            Base64.getUrlDecoder();

    private static final Base64.Encoder TOKEN_ENCODER =
            Base64.getUrlEncoder().withoutPadding();

    // ========================================================
    // B. Constructor invariant validation
    // ========================================================

    public CommandClaimResponse {

        Objects.requireNonNull(commandId);

        Objects.requireNonNull(attemptId);

        Objects.requireNonNull(nodeId);

        Objects.requireNonNull(commandType);

        Objects.requireNonNull(claimedAt);

        Objects.requireNonNull(leaseExpiresAt);

        Objects.requireNonNull(commandExpiresAt);

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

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

        if (!CommandLimits.isValidMaxAttempts(
                maxAttempts
        )) {

            throw new IllegalArgumentException(
                    "Invalid maximum attempts"
            );
        }

        if (attemptNumber < 1
                || attemptNumber > maxAttempts) {

            throw new IllegalArgumentException(
                    "Invalid execution attempt number"
            );
        }

        if (!isValidLeaseToken(leaseToken)) {

            throw new IllegalArgumentException(
                    "Invalid execution lease token format"
            );
        }

        if (!leaseExpiresAt.isAfter(claimedAt)) {

            throw new IllegalArgumentException(
                    "Lease expiration must follow claiming"
            );
        }

        if (leaseExpiresAt.isAfter(commandExpiresAt)) {

            throw new IllegalArgumentException(
                    "Lease cannot exceed command expiration"
            );
        }

        if (!hasMicrosecondPrecision(claimedAt)
                || !hasMicrosecondPrecision(leaseExpiresAt)
                || !hasMicrosecondPrecision(commandExpiresAt)) {

            throw new IllegalArgumentException(
                    "Invalid command timestamp precision"
            );
        }

        // Protect the response from external payload mutation.

        payload = payload.deepCopy();
    }

    // ========================================================
    // C. Defensive payload access
    // ========================================================

    @Override
    public JsonNode payload() {

        return payload.deepCopy();
    }

    // ========================================================
    // D. Lease token validation
    // ========================================================

    private static boolean isValidLeaseToken(
            String token
    ) {

        if (token == null
                || !LEASE_TOKEN_PATTERN.matcher(token).matches()) {

            return false;
        }

        byte[] decoded;

        try {

            decoded = TOKEN_DECODER.decode(token);

        } catch (IllegalArgumentException exception) {

            return false;
        }

        try {

            return decoded.length
                    == CommandLimits.LEASE_TOKEN_BYTES

                    && TOKEN_ENCODER
                            .encodeToString(decoded)
                            .equals(token);

        } finally {

            Arrays.fill(decoded, (byte) 0);
        }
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
    // F. Secure string representation
    // ========================================================

    @Override
    public String toString() {

        return "CommandClaimResponse["

                + "commandId=" + commandId

                + ", attemptId=" + attemptId

                + ", nodeId=" + nodeId

                + ", registrationEpoch=" + registrationEpoch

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