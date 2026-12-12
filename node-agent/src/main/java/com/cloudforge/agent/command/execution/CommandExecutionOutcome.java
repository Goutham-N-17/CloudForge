package com.cloudforge.agent.command.execution;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Objects;

/**
 * Represents the local outcome of command execution.
 *
 * An execution outcome does not establish that the
 * Control Plane has accepted or persisted the result.
 *
 * Assignment identity, lease ownership and result
 * reporting are handled separately.
 */
public record CommandExecutionOutcome(

        CommandAttemptStatus status,

        JsonNode result,

        String errorCode,

        String errorMessage

) {

    // ========================================================
    // A. Outcome validation
    // ========================================================

    public CommandExecutionOutcome {

        Objects.requireNonNull(
                status,
                "Execution outcome status is required"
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
                            "Successful execution cannot contain errors"
                    );
                }
            }

            case FAILED -> {

                validateErrorText(

                        errorCode,

                        CommandLimits.MAX_ERROR_CODE_LENGTH,

                        true
                );

                validateErrorText(

                        errorMessage,

                        CommandLimits.MAX_ERROR_MESSAGE_LENGTH,

                        false
                );
            }

            default -> throw new IllegalArgumentException(

                    "Unsupported execution outcome status"
            );
        }

        // Prevent external mutation of result data.

        if (result != null) {

            result = result.deepCopy();
        }
    }

    // ========================================================
    // B. Successful outcome factory
    // ========================================================

    public static CommandExecutionOutcome succeeded(
            JsonNode result
    ) {

        return new CommandExecutionOutcome(

                CommandAttemptStatus.SUCCEEDED,

                result,

                null,

                null
        );
    }

    // ========================================================
    // C. Failed outcome factories
    // ========================================================

    public static CommandExecutionOutcome failed(
            String errorCode,
            String errorMessage
    ) {

        return failed(
                errorCode,
                errorMessage,
                null
        );
    }

    public static CommandExecutionOutcome failed(
            String errorCode,
            String errorMessage,
            JsonNode result
    ) {

        return new CommandExecutionOutcome(

                CommandAttemptStatus.FAILED,

                result,

                errorCode,

                errorMessage
        );
    }

    // ========================================================
    // D. Outcome classification
    // ========================================================

    public boolean isSucceeded() {

        return status == CommandAttemptStatus.SUCCEEDED;
    }

    public boolean isFailed() {

        return status == CommandAttemptStatus.FAILED;
    }

    // ========================================================
    // E. Defensive result access
    // ========================================================

    @Override
    public JsonNode result() {

        return result == null

                ? null

                : result.deepCopy();
    }

    // ========================================================
    // F. Error text validation
    // ========================================================

    private static void validateErrorText(

            String value,

            int maximumLength,

            boolean required

    ) {

        if (value == null) {

            if (required) {

                throw new IllegalArgumentException(
                        "Execution error code is required"
                );
            }

            return;
        }

        if (value.isBlank()) {

            throw new IllegalArgumentException(
                    "Execution error text cannot be blank"
            );
        }

        if (!value.equals(value.strip())) {

            throw new IllegalArgumentException(
                    "Execution error text cannot contain surrounding whitespace"
            );
        }

        if (value.length() > maximumLength) {

            throw new IllegalArgumentException(
                    "Execution error text exceeds maximum length"
            );
        }

        if (value.codePoints()
                .anyMatch(Character::isISOControl)) {

            throw new IllegalArgumentException(
                    "Execution error text contains control characters"
            );
        }

        if (!hasValidUnicode(value)) {

            throw new IllegalArgumentException(
                    "Execution error text contains invalid Unicode"
            );
        }
    }

    // ========================================================
    // G. Unicode integrity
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

                char next =
                        value.charAt(index + 1);

                if (!Character.isLowSurrogate(next)) {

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
    // H. Sensitive diagnostic protection
    // ========================================================

    @Override
    public String toString() {

        return "CommandExecutionOutcome["

                + "status=" + status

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