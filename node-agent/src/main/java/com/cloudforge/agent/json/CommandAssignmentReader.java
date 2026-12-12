package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentCommandAssignment;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/**
 * Strict JSON reader for command execution assignments
 * received from the CloudForge Control Plane.
 *
 * Rejects malformed, ambiguous or unsupported assignments
 * without exposing sensitive response contents.
 */
public final class CommandAssignmentReader {

    // ========================================================
    // A. JSON contract configuration
    // ========================================================

    private static final int EXPECTED_FIELD_COUNT = 13;

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    // ========================================================
    // B. Command assignment deserialization
    // ========================================================

    public AgentCommandAssignment read(String json)
            throws IOException {

        try {

            if (json == null || json.isBlank()) {

                throw invalidResponse();
            }

            JsonNode root = mapper.readTree(json);

            if (root == null
                    || !root.isObject()
                    || root.size() != EXPECTED_FIELD_COUNT) {

                throw invalidResponse();
            }

            // Command and execution identities.

            UUID commandId =
                    requireUuid(root, "commandId");

            UUID attemptId =
                    requireUuid(root, "attemptId");

            UUID nodeId =
                    requireUuid(root, "nodeId");

            long registrationEpoch =
                    requirePositiveLong(
                            root,
                            "registrationEpoch"
                    );

            // Command execution contract.

            CommandType commandType =
                    CommandType.valueOf(
                            requireText(root, "commandType")
                    );

            int payloadVersion =
                    requirePositiveInt(
                            root,
                            "payloadVersion"
                    );

            JsonNode payload =
                    requirePayload(root);

            // Execution attempt information.

            int attemptNumber =
                    requirePositiveInt(
                            root,
                            "attemptNumber"
                    );

            int maxAttempts =
                    requirePositiveInt(
                            root,
                            "maxAttempts"
                    );

            // Execution lease ownership.

            String leaseToken =
                    requireText(root, "leaseToken");

            // Execution time boundaries.

            Instant claimedAt =
                    requireTimestamp(root, "claimedAt");

            Instant leaseExpiresAt =
                    requireTimestamp(
                            root,
                            "leaseExpiresAt"
                    );

            Instant commandExpiresAt =
                    requireTimestamp(
                            root,
                            "commandExpiresAt"
                    );

            // Domain-level validation is performed
            // by the assignment record constructor.

            return new AgentCommandAssignment(

                    commandId,

                    attemptId,

                    nodeId,

                    registrationEpoch,

                    commandType,

                    payloadVersion,

                    payload,

                    attemptNumber,

                    maxAttempts,

                    leaseToken,

                    claimedAt,

                    leaseExpiresAt,

                    commandExpiresAt
            );

        } catch (IOException | RuntimeException exception) {

            // Never propagate raw parser diagnostics,
            // execution lease tokens or command payloads.

            throw invalidResponse();
        }
    }

    // ========================================================
    // C. Strict text validation
    // ========================================================

    private static String requireText(
            JsonNode root,
            String field
    ) throws IOException {

        JsonNode value = root.get(field);

        if (value == null
                || !value.isTextual()
                || value.textValue().isBlank()) {

            throw invalidResponse();
        }

        return value.textValue();
    }

    // ========================================================
    // D. Canonical UUID validation
    // ========================================================

    private static UUID requireUuid(
            JsonNode root,
            String field
    ) throws IOException {

        String rawValue = requireText(root, field);

        UUID uuid = UUID.fromString(rawValue);

        if (!uuid.toString().equals(rawValue)) {

            throw invalidResponse();
        }

        return uuid;
    }

    // ========================================================
    // E. Strict numeric validation
    // ========================================================

    private static long requirePositiveLong(
            JsonNode root,
            String field
    ) throws IOException {

        JsonNode value = root.get(field);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToLong()
                || value.longValue() <= 0) {

            throw invalidResponse();
        }

        return value.longValue();
    }

    private static int requirePositiveInt(
            JsonNode root,
            String field
    ) throws IOException {

        long value = requirePositiveLong(root, field);

        if (value > Integer.MAX_VALUE) {

            throw invalidResponse();
        }

        return (int) value;
    }

    // ========================================================
    // F. Command payload validation
    // ========================================================

    private JsonNode requirePayload(
            JsonNode root
    ) throws IOException {

        JsonNode payload = root.get("payload");

        if (payload == null || !payload.isObject()) {

            throw invalidResponse();
        }

        byte[] serializedPayload =
                mapper.writeValueAsBytes(payload);

        if (!CommandLimits.isValidPayloadSize(
                serializedPayload.length
        )) {

            throw invalidResponse();
        }

        return payload;
    }

    // ========================================================
    // G. UTC timestamp validation
    // ========================================================

    private static Instant requireTimestamp(
            JsonNode root,
            String field
    ) throws IOException {

        String rawTimestamp =
                requireText(root, field);

        if (!rawTimestamp.endsWith("Z")) {

            throw invalidResponse();
        }

        return Instant.parse(rawTimestamp);
    }

    // ========================================================
    // H. Sanitized response failure
    // ========================================================

    private static IOException invalidResponse() {

        return new IOException(
                "Invalid command assignment response JSON"
        );
    }
}