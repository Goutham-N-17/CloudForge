package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Represents a definitive execution result submitted
 * by an authenticated Node Agent.
 *
 * This request validates structural invariants only.
 *
 * Authentication, command ownership, lease ownership,
 * serialized result size and lifecycle eligibility
 * are verified by subsequent application layers.
 */
public record CommandResultRequest(

        UUID attemptId,

        long registrationEpoch,

        String leaseToken,

        CommandAttemptStatus status,

        JsonNode result,

        String errorCode,

        String errorMessage

) {

    // ========================================================
    // A. Lease token format
    // ========================================================

    private static final Pattern LEASE_TOKEN_PATTERN =
            Pattern.compile(
                    "[A-Za-z0-9_-]{43}"
            );

    // ========================================================
    // B. Canonical constructor
    // ========================================================

    public CommandResultRequest {

        Objects.requireNonNull(
                attemptId,
                "Command attempt ID is required"
        );

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        validateLeaseToken(leaseToken);

        Objects.requireNonNull(
                status,
                "Execution result status is required"
        );

        if (result != null && !result.isObject()) {

            throw new IllegalArgumentException(
                    "Execution result must be a JSON object"
            );
        }

        switch (status) {

            case SUCCEEDED -> {

                if (result == null) {

                    throw new IllegalArgumentException(
                            "Successful execution requires a result"
                    );
                }

                if (errorCode != null
                        || errorMessage != null) {

                    throw new IllegalArgumentException(
                            "Successful execution cannot contain error information"
                    );
                }
            }

            case FAILED -> {

                validateErrorText(
                        errorCode,
                        CommandLimits.MAX_ERROR_CODE_LENGTH,
                        true,
                        "Execution error code"
                );

                validateErrorText(
                        errorMessage,
                        CommandLimits.MAX_ERROR_MESSAGE_LENGTH,
                        false,
                        "Execution error message"
                );
            }

            default -> throw new IllegalArgumentException(
                    "Unsupported execution result status"
            );
        }

        // Protect the request against external changes
        // to the supplied JSON object.

        result = result == null
                ? null
                : result.deepCopy();
    }

    // ========================================================
    // C. Lease token validation
    // ========================================================

    private static void validateLeaseToken(
            String leaseToken
    ) {

        if (leaseToken == null
                || !LEASE_TOKEN_PATTERN
                        .matcher(leaseToken)
                        .matches()) {

            throw new IllegalArgumentException(
                    "Invalid execution lease token format"
            );
        }

        byte[] decodedToken = null;

        try {

            decodedToken = Base64.getUrlDecoder()
                    .decode(leaseToken);

            if (decodedToken.length
                    != CommandLimits.LEASE_TOKEN_BYTES) {

                throw new IllegalArgumentException(
                        "Invalid execution lease token format"
                );
            }

            String canonicalToken =
                    Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(decodedToken);

            if (!canonicalToken.equals(leaseToken)) {

                throw new IllegalArgumentException(
                        "Invalid execution lease token format"
                );
            }

        } catch (IllegalArgumentException exception) {

            // Never attach the original decoding exception
            // or expose the supplied token.

            throw new IllegalArgumentException(
                    "Invalid execution lease token format"
            );

        } finally {

            if (decodedToken != null) {

                Arrays.fill(
                        decodedToken,
                        (byte) 0
                );
            }
        }
    }

    // ========================================================
    // D. Error text validation
    // ========================================================

    private static void validateErrorText(
            String value,
            int maximumLength,
            boolean required,
            String fieldName
    ) {

        if (value == null) {

            if (required) {

                throw new IllegalArgumentException(
                        fieldName + " is required"
                );
            }

            return;
        }

        if (value.isBlank()) {

            throw new IllegalArgumentException(
                    fieldName + " cannot be blank"
            );
        }

        if (!value.equals(value.strip())) {

            throw new IllegalArgumentException(
                    fieldName
                            + " cannot contain surrounding whitespace"
            );
        }

        if (value.length() > maximumLength) {

            throw new IllegalArgumentException(
                    fieldName + " exceeds maximum length"
            );
        }

        if (value.codePoints()
                .anyMatch(Character::isISOControl)) {

            throw new IllegalArgumentException(
                    fieldName + " contains control characters"
            );
        }

        if (!hasValidUnicode(value)) {

            throw new IllegalArgumentException(
                    fieldName + " contains invalid Unicode"
            );
        }
    }

    // ========================================================
    // E. Unicode integrity validation
    // ========================================================

    private static boolean hasValidUnicode(
            String value
    ) {

        for (int index = 0;
                index < value.length();
                index++) {

            char current = value.charAt(index);

            if (Character.isHighSurrogate(current)) {

                if (index + 1 >= value.length()) {

                    return false;
                }

                if (!Character.isLowSurrogate(
                        value.charAt(index + 1)
                )) {

                    return false;
                }

                index++;

            } else if (
                    Character.isLowSurrogate(current)
            ) {

                return false;
            }
        }

        return true;
    }

    // ========================================================
    // F. Defensive JSON accessor
    // ========================================================

    @Override
    public JsonNode result() {

        return result == null
                ? null
                : result.deepCopy();
    }

    // ========================================================
    // G. Execution status helpers
    // ========================================================

    public boolean isSucceeded() {

        return status
                == CommandAttemptStatus.SUCCEEDED;
    }

    public boolean isFailed() {

        return status
                == CommandAttemptStatus.FAILED;
    }

    // ========================================================
    // H. Sanitized diagnostic representation
    // ========================================================

    @Override
    public String toString() {

        return "CommandResultRequest["

                + "attemptId=" + attemptId

                + ", registrationEpoch="
                + registrationEpoch

                + ", leaseToken=[REDACTED]"

                + ", status=" + status

                + ", result="
                + (result == null
                        ? "null"
                        : "[REDACTED]")

                + ", errorCode="
                + (errorCode == null
                        ? "null"
                        : "[REDACTED]")

                + ", errorMessage="
                + (errorMessage == null
                        ? "null"
                        : "[REDACTED]")

                + "]";
    }
}