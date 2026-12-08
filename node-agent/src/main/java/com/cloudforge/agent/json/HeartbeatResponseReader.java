package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentHeartbeatResponse;
import com.cloudforge.common.enums.NodeStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

public final class HeartbeatResponseReader {

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    public AgentHeartbeatResponse read(String json)
            throws IOException {

        try {

            if (json == null || json.isBlank()) {
                throw invalidResponse();
            }

            JsonNode root = mapper.readTree(json);

            if (root == null
                    || !root.isObject()
                    || root.size() != 7) {

                throw invalidResponse();
            }

            String rawNodeId =
                    requireText(root, "nodeId");

            UUID nodeId = UUID.fromString(rawNodeId);

            if (!nodeId.toString().equals(rawNodeId)) {
                throw invalidResponse();
            }

            long registrationEpoch =
                    requirePositiveLong(
                            root, "registrationEpoch"
                    );

            long acceptedSequence =
                    requirePositiveLong(
                            root, "acceptedSequence"
                    );

            NodeStatus status = NodeStatus.valueOf(
                    requireText(root, "status")
            );

            JsonNode reconciliation =
                    root.get("reconciliationRequired");

            if (reconciliation == null
                    || !reconciliation.isBoolean()) {

                throw invalidResponse();
            }

            long interval = requirePositiveLong(
                    root, "heartbeatIntervalSeconds"
            );

            if (interval > Integer.MAX_VALUE) {
                throw invalidResponse();
            }

            String rawTimestamp =
                    requireText(root, "serverTime");

            if (!rawTimestamp.endsWith("Z")) {
                throw invalidResponse();
            }

            Instant serverTime =
                    Instant.parse(rawTimestamp);

            return new AgentHeartbeatResponse(

                    nodeId,

                    registrationEpoch,

                    acceptedSequence,

                    status,

                    reconciliation.booleanValue(),

                    (int) interval,

                    serverTime
            );

        } catch (IOException | RuntimeException exception) {

            throw invalidResponse();
        }
    }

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

    private static IOException invalidResponse() {

        return new IOException(
                "Invalid heartbeat response JSON"
        );
    }
}