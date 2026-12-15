package com.cloudforge.controlplane.command.validation;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.workload.WorkloadStartPayload;
import com.cloudforge.common.workload.WorkloadTargetPayload;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Validates command-specific payload contracts.
 *
 * Validation is independent of database persistence
 * and command lifecycle transitions.
 */

@Component
public final class CommandPayloadValidator {

    private static final String MESSAGE_FIELD =
            "message";

    private final ObjectMapper objectMapper;

    public CommandPayloadValidator(
            ObjectMapper objectMapper
    ) {

        this.objectMapper = Objects.requireNonNull(
                objectMapper,
                "ObjectMapper is required"
        );
    }

    // ========================================================
    // A. Request-level validation
    // ========================================================

    public void validate(
            CommandCreationRequest request
    ) {

        Objects.requireNonNull(
                request,
                "Command creation request is required"
        );

        validate(
                request.commandType(),
                request.payloadVersion(),
                request.payload()
        );
    }

    // ========================================================
    // B. Command-specific validation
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

        switch (commandType) {

            case NO_OP -> validateNoOp(payload);

            case WORKLOAD_START -> validateWorkloadPayload(
                    payload,
                    WorkloadStartPayload.class
            );

            case WORKLOAD_STOP, WORKLOAD_RESTART ->
                    validateWorkloadPayload(
                            payload,
                            WorkloadTargetPayload.class
                    );
        }

        validateSerializedSize(payload);
    }

    // ========================================================
    // C. NO_OP payload contract
    // ========================================================

    private void validateNoOp(JsonNode payload) {

        boolean hasMessage = payload.has(MESSAGE_FIELD);

        int expectedFieldCount = hasMessage ? 1 : 0;

        if (payload.size() != expectedFieldCount) {

            throw new IllegalArgumentException(
                    "NO_OP payload contains unsupported fields"
            );
        }

        if (!hasMessage) {
            return;
        }

        JsonNode messageNode = payload.get(
                MESSAGE_FIELD
        );

        if (!messageNode.isTextual()) {

            throw new IllegalArgumentException(
                    "NO_OP message must be a string"
            );
        }

        String message = messageNode.textValue();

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

    /**
     * Workload payloads are valid if they can be read, because
     * the payload types check their own values.
     */
    private void validateWorkloadPayload(
            JsonNode payload,
            Class<?> payloadType
    ) {

        try {

            objectMapper.treeToValue(payload, payloadType);

        } catch (JsonProcessingException exception) {

            throw new IllegalArgumentException(
                    "Workload command payload is invalid"
            );
        }
    }

    // ========================================================
    // D. Serialized payload size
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
    // E. Unicode integrity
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

                char next = value.charAt(index + 1);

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