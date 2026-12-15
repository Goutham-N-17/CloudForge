package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentWorkloadInventoryResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * Reads a workload inventory response strictly: every field is
 * required, no other field is allowed and counts are not
 * negative.
 */
public final class WorkloadInventoryResponseReader {

    private static final List<String> COUNTS = List.of(
            "matching",
            "missing",
            "mismatched",
            "uncertain",
            "unexpected",
            "untracked",
            "resolvedCommands"
    );

    private static final int FIELDS = 4 + COUNTS.size();

    private final ObjectMapper mapper = AgentJson.createMapper();

    public AgentWorkloadInventoryResponse read(String json)
            throws IOException {

        try {
            JsonNode root = mapper.readTree(json);

            if (root == null
                    || !root.isObject()
                    || root.size() != FIELDS) {
                throw invalidResponse();
            }

            JsonNode required = root.get("reconciliationRequired");

            if (required == null || !required.isBoolean()) {
                throw invalidResponse();
            }

            int[] counts = new int[COUNTS.size()];

            for (int index = 0; index < counts.length; index++) {
                counts[index] = requireCount(root, COUNTS.get(index));
            }

            return new AgentWorkloadInventoryResponse(
                    requireUuid(root, "nodeId"),
                    requirePositiveLong(root, "registrationEpoch"),
                    requirePositiveLong(root, "acceptedSequence"),
                    required.booleanValue(),
                    counts[0],
                    counts[1],
                    counts[2],
                    counts[3],
                    counts[4],
                    counts[5],
                    counts[6]
            );

        } catch (IOException | RuntimeException exception) {
            throw invalidResponse();
        }
    }

    private static UUID requireUuid(JsonNode node, String field)
            throws IOException {

        JsonNode value = node.get(field);

        if (value == null || !value.isTextual()) {
            throw invalidResponse();
        }

        UUID parsed = UUID.fromString(value.textValue());

        if (!parsed.toString().equals(value.textValue())) {
            throw invalidResponse();
        }

        return parsed;
    }

    private static long requirePositiveLong(JsonNode node, String field)
            throws IOException {

        JsonNode value = node.get(field);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToLong()
                || value.longValue() <= 0) {
            throw invalidResponse();
        }

        return value.longValue();
    }

    private static int requireCount(JsonNode node, String field)
            throws IOException {

        JsonNode value = node.get(field);

        if (value == null
                || !value.isIntegralNumber()
                || !value.canConvertToInt()
                || value.intValue() < 0) {
            throw invalidResponse();
        }

        return value.intValue();
    }

    private static IOException invalidResponse() {
        return new IOException("Invalid workload inventory response JSON");
    }
}
