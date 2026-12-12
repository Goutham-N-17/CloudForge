package com.cloudforge.agent.command.execution;

import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Objects;

/**
 * Performs command-specific payload validation
 * on the CloudForge Node Agent.
 *
 * Validation is independent of Control Plane
 * communication, command allocation, execution
 * lease ownership and lifecycle persistence.
 *
 * Payloads must be validated before performing
 * any command-specific execution side effects.
 */
public final class CommandPayloadValidator {

    // ========================================================
    // A. Constants and dependencies
    // ========================================================

    private static final String MESSAGE_FIELD =
            "message";

    private final ObjectMapper objectMapper;

    // ========================================================
    // B. Constructor
    // ========================================================

    public CommandPayloadValidator() {

        this.objectMapper =
                AgentJson.createMapper();
    }

    // ========================================================
    // C. Assignment-level validation
    // ========================================================

    /**
     * Validates the command-specific payload contained
     * in an execution assignment.
     */
    public void validate(
            AgentCommandAssignment assignment
    ) {

        Objects.requireNonNull(
                assignment,
                "Command assignment is required"
        );

        validate(

                assignment.commandType(),

                assignment.payloadVersion(),

                assignment.payload()
        );
    }

    // ========================================================
    // D. Command-specific validation
    // ========================================================

    public void validate(

            CommandType commandType,

            int payloadVersion,

            JsonNode payload

    ) {

        Objects.requireNonNull(
                commandType,
                "Command type is required"
        );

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

        // Only explicitly supported command types
        // may pass semantic validation.

        switch (commandType) {

            case NO_OP -> validateNoOp(payload);

            default -> throw new IllegalArgumentException(
                    "Unsupported command type"
            );
        }

        validateSerializedSize(payload);
    }

    // ========================================================
    // E. NO_OP payload validation
    // ========================================================

    private static void validateNoOp(
            JsonNode payload
    ) {

        boolean hasMessage =
                payload.has(MESSAGE_FIELD);

        int expectedFieldCount =
                hasMessage ? 1 : 0;

        // The optional message is the only permitted field.

        if (payload.size() != expectedFieldCount) {

            throw new IllegalArgumentException(
                    "NO_OP payload contains unsupported fields"
            );
        }

        // An empty JSON object is a valid NO_OP payload.

        if (!hasMessage) {

            return;
        }

        JsonNode messageNode =
                payload.get(MESSAGE_FIELD);

        if (!messageNode.isTextual()) {

            throw new IllegalArgumentException(
                    "NO_OP message must be a string"
            );
        }

        String message =
                messageNode.textValue();

        if (message.isBlank()) {

            throw new IllegalArgumentException(
                    "NO_OP message cannot be blank"
            );
        }

        if (message.length()
                > CommandLimits.MAX_NO_OP_MESSAGE_LENGTH) {

            throw new IllegalArgumentException(
                    "NO_OP message exceeds maximum length"
            );
        }

        if (message.codePoints()
                .anyMatch(Character::isISOControl)) {

            throw new IllegalArgumentException(
                    "NO_OP message contains control characters"
            );
        }

        if (!hasValidUnicode(message)) {

            throw new IllegalArgumentException(
                    "NO_OP message contains invalid Unicode"
            );
        }
    }

    // ========================================================
    // F. Serialized payload size validation
    // ========================================================

    private void validateSerializedSize(
            JsonNode payload
    ) {

        byte[] serializedPayload;

        try {

            serializedPayload =
                    objectMapper.writeValueAsBytes(
                            payload
                    );

        } catch (JsonProcessingException exception) {

            // Do not expose the original parser or
            // serialization exception to callers.

            throw new IllegalArgumentException(
                    "Command payload cannot be serialized"
            );
        }

        if (!CommandLimits.isValidPayloadSize(
                serializedPayload.length
        )) {

            throw new IllegalArgumentException(
                    "Command payload exceeds allowed size"
            );
        }
    }

    // ========================================================
    // G. Unicode integrity validation
    // ========================================================

    private static boolean hasValidUnicode(
            String value
    ) {

        for (int index = 0;
                index < value.length();
                index++) {

            char current =
                    value.charAt(index);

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
}