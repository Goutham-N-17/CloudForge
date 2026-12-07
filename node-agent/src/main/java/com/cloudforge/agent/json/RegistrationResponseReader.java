package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentRegistrationResponse;
import com.cloudforge.common.enums.NodeStatus;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Strict reader for initial node registration responses.
 *
 * Validates the JSON representation before constructing
 * the registration response DTO.
 *
 * Raw response contents and parser exceptions must
 * never be exposed through application diagnostics.
 */
public final class RegistrationResponseReader {

    private static final Set<String> REQUIRED_FIELDS =
            Set.of(
                    "nodeId",
                    "nodeName",
                    "status",
                    "registrationEpoch",
                    "credential",
                    "heartbeatIntervalSeconds",
                    "registeredAt"
            );

    private static final Pattern UUID_PATTERN =
            Pattern.compile(
                    "[0-9a-fA-F]{8}-"
                            + "[0-9a-fA-F]{4}-"
                            + "[0-9a-fA-F]{4}-"
                            + "[0-9a-fA-F]{4}-"
                            + "[0-9a-fA-F]{12}"
            );

    private final ObjectMapper objectMapper;

    public RegistrationResponseReader() {

        this.objectMapper = AgentJson.createMapper();
    }

    // ==========================================
    // Public response reader
    // ==========================================

    public AgentRegistrationResponse read(
            String responseBody
    ) throws IOException {

        if (responseBody == null
                || responseBody.isBlank()) {

            throw invalidResponse();
        }

        try {

            JsonNode root =
                    objectMapper.readTree(responseBody);

            validateResponseStructure(root);

            UUID nodeId =
                    readUuid(root, "nodeId");

            String nodeName =
                    readRequiredText(root, "nodeName");

            NodeStatus status =
                    readNodeStatus(root);

            long registrationEpoch =
                    readRequiredLong(
                            root,
                            "registrationEpoch"
                    );

            String credential =
                    readRequiredText(root, "credential");

            int heartbeatIntervalSeconds =
                    readRequiredInt(
                            root,
                            "heartbeatIntervalSeconds"
                    );

            Instant registeredAt =
                    readRequiredInstant(
                            root,
                            "registeredAt"
                    );

            return new AgentRegistrationResponse(
                    nodeId,
                    nodeName,
                    status,
                    registrationEpoch,
                    credential,
                    heartbeatIntervalSeconds,
                    registeredAt
            );

        } catch (JsonProcessingException
                 | IllegalArgumentException
                 | DateTimeParseException exception) {

            // Deliberately do not attach the original
            // exception because it may contain secrets.

            throw invalidResponse();
        }
    }

    // ==========================================
    // JSON structure validation
    // ==========================================

    private static void validateResponseStructure(
            JsonNode root
    ) {

        if (root == null || !root.isObject()) {

            throw new IllegalArgumentException(
                    "Registration response must be an object"
            );
        }

        if (root.size() != REQUIRED_FIELDS.size()) {

            throw new IllegalArgumentException(
                    "Invalid registration response field count"
            );
        }

        for (String field : REQUIRED_FIELDS) {

            if (!root.hasNonNull(field)) {

                throw new IllegalArgumentException(
                        "Required registration field is missing"
                );
            }
        }
    }

    // ==========================================
    // Strict text reader
    // ==========================================

    private static String readRequiredText(
            JsonNode root,
            String fieldName
    ) {

        JsonNode value = root.get(fieldName);

        if (value == null || !value.isTextual()) {

            throw new IllegalArgumentException(
                    "Invalid registration text field"
            );
        }

        return value.textValue();
    }

    // ==========================================
    // Strict integer reader
    // ==========================================

    private static int readRequiredInt(
            JsonNode root,
            String fieldName
    ) {

        JsonNode value = root.get(fieldName);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToInt()) {

            throw new IllegalArgumentException(
                    "Invalid registration integer field"
            );
        }

        return value.intValue();
    }

    // ==========================================
    // Strict long reader
    // ==========================================

    private static long readRequiredLong(
            JsonNode root,
            String fieldName
    ) {

        JsonNode value = root.get(fieldName);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToLong()) {

            throw new IllegalArgumentException(
                    "Invalid registration long field"
            );
        }

        return value.longValue();
    }

    // ==========================================
    // UUID validation
    // ==========================================

    private static UUID readUuid(
            JsonNode root,
            String fieldName
    ) {

        String value =
                readRequiredText(root, fieldName);

        if (!UUID_PATTERN.matcher(value).matches()) {

            throw new IllegalArgumentException(
                    "Invalid registered node ID"
            );
        }

        return UUID.fromString(value);
    }

    // ==========================================
    // Lifecycle status validation
    // ==========================================

    private static NodeStatus readNodeStatus(
            JsonNode root
    ) {

        String value =
                readRequiredText(root, "status");

        if (!NodeStatus.REGISTERING.name()
                .equals(value)) {

            throw new IllegalArgumentException(
                    "Invalid initial node status"
            );
        }

        return NodeStatus.REGISTERING;
    }

    // ==========================================
    // Timestamp validation
    // ==========================================

    private static Instant readRequiredInstant(
            JsonNode root,
            String fieldName
    ) {

        String value =
                readRequiredText(root, fieldName);

        if (!value.endsWith("Z")) {

            throw new IllegalArgumentException(
                    "Registration timestamp must use UTC"
            );
        }

        return Instant.parse(value);
    }

    // ==========================================
    // Sanitized exception
    // ==========================================

    private static IOException invalidResponse() {

        return new IOException(
                "Invalid registration response"
        );
    }
}