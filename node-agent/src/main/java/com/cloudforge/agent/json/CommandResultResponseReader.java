package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentCommandResultResponse;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Strictly deserializes command result acknowledgements
 * received from the Control Plane.
 *
 * This reader validates JSON structure and field types.
 *
 * Transport security, response body limits and
 * acknowledgement matching belong to the HTTP client.
 */
public final class CommandResultResponseReader {

    // ========================================================
    // A. Expected response contract
    // ========================================================

    private static final Set<String> EXPECTED_FIELDS = Set.of(
            "commandId",
            "attemptId",
            "nodeId",
            "registrationEpoch",
            "commandStatus",
            "attemptStatus",
            "attemptNumber",
            "finishedAt",
            "idempotentReplay"
    );

    private static final String INVALID_RESPONSE_MESSAGE =
            "Invalid command result response JSON";

    private final ObjectMapper objectMapper =
            AgentJson.createMapper();

    // ========================================================
    // B. Public deserialization entry point
    // ========================================================

    public AgentCommandResultResponse read(String json)
            throws IOException {

        try {

            if (json == null || json.isBlank()) {
                throw invalidResponse();
            }

            JsonNode root = objectMapper.readTree(json);

            validateResponseStructure(root);

            return new AgentCommandResultResponse(
                    requireUuid(root, "commandId"),
                    requireUuid(root, "attemptId"),
                    requireUuid(root, "nodeId"),
                    requirePositiveLong(
                            root,
                            "registrationEpoch"
                    ),
                    requireCommandStatus(root),
                    requireAttemptStatus(root),
                    requirePositiveInt(root, "attemptNumber"),
                    requireInstant(root, "finishedAt"),
                    requireBoolean(root, "idempotentReplay")
            );

        } catch (IOException | RuntimeException exception) {

            // Never retain parser exceptions or constructor
            // exceptions that may contain response data.

            throw invalidResponse();
        }
    }

    // ========================================================
    // C. Exact response structure validation
    // ========================================================

    private static void validateResponseStructure(
            JsonNode root
    ) throws IOException {

        if (root == null || !root.isObject()) {
            throw invalidResponse();
        }

        if (root.size() != EXPECTED_FIELDS.size()) {
            throw invalidResponse();
        }

        for (String fieldName : EXPECTED_FIELDS) {

            if (!root.hasNonNull(fieldName)) {
                throw invalidResponse();
            }
        }
    }

    // ========================================================
    // D. Required textual field
    // ========================================================

    private static String requireText(
            JsonNode root,
            String fieldName
    ) throws IOException {

        JsonNode value = root.get(fieldName);

        if (value == null || !value.isTextual()) {
            throw invalidResponse();
        }

        String text = value.textValue();

        if (text == null || text.isBlank()) {
            throw invalidResponse();
        }

        return text;
    }

    // ========================================================
    // E. Canonical UUID validation
    // ========================================================

    private static UUID requireUuid(
            JsonNode root,
            String fieldName
    ) throws IOException {

        String text = requireText(root, fieldName);

        UUID identifier = UUID.fromString(text);

        if (!identifier.toString().equals(text)) {
            throw invalidResponse();
        }

        return identifier;
    }

    // ========================================================
    // F. Positive integral long validation
    // ========================================================

    private static long requirePositiveLong(
            JsonNode root,
            String fieldName
    ) throws IOException {

        JsonNode value = root.get(fieldName);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToLong()) {

            throw invalidResponse();
        }

        long number = value.longValue();

        if (number <= 0) {
            throw invalidResponse();
        }

        return number;
    }

    // ========================================================
    // G. Positive integral integer validation
    // ========================================================

    private static int requirePositiveInt(
            JsonNode root,
            String fieldName
    ) throws IOException {

        JsonNode value = root.get(fieldName);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToInt()) {

            throw invalidResponse();
        }

        int number = value.intValue();

        if (number <= 0) {
            throw invalidResponse();
        }

        return number;
    }

    // ========================================================
    // H. Command lifecycle status
    // ========================================================

    private static CommandStatus requireCommandStatus(
            JsonNode root
    ) throws IOException {

        return CommandStatus.valueOf(
                requireText(root, "commandStatus")
        );
    }

    // ========================================================
    // I. Attempt lifecycle status
    // ========================================================

    private static CommandAttemptStatus requireAttemptStatus(
            JsonNode root
    ) throws IOException {

        return CommandAttemptStatus.valueOf(
                requireText(root, "attemptStatus")
        );
    }

    // ========================================================
    // J. UTC completion timestamp
    // ========================================================

    private static Instant requireInstant(
            JsonNode root,
            String fieldName
    ) throws IOException {

        String text = requireText(root, fieldName);

        if (!text.endsWith("Z")) {
            throw invalidResponse();
        }

        return Instant.parse(text);
    }

    // ========================================================
    // K. Strict boolean validation
    // ========================================================

    private static boolean requireBoolean(
            JsonNode root,
            String fieldName
    ) throws IOException {

        JsonNode value = root.get(fieldName);

        if (value == null || !value.isBoolean()) {
            throw invalidResponse();
        }

        return value.booleanValue();
    }

    // ========================================================
    // L. Sanitized exception creation
    // ========================================================

    private static IOException invalidResponse() {

        return new IOException(INVALID_RESPONSE_MESSAGE);
    }
}