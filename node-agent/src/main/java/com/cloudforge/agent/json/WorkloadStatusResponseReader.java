package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentWorkloadStatusResponse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Strict reader for workload status report responses.
 */
public final class WorkloadStatusResponseReader {

    private static final Set<String> OUTCOMES = Set.of(
            "RECORDED",
            "UNCHANGED",
            "STALE_GENERATION",
            "UNKNOWN_WORKLOAD"
    );

    private final ObjectMapper mapper = AgentJson.createMapper();

    public AgentWorkloadStatusResponse read(String json)
            throws IOException {

        try {
            JsonNode root = mapper.readTree(json);

            if (root == null
                    || !root.isObject()
                    || root.size() != 4) {
                throw invalidResponse();
            }

            JsonNode results = root.get("results");

            if (results == null || !results.isArray()) {
                throw invalidResponse();
            }

            List<AgentWorkloadStatusResponse.Result> parsed =
                    new ArrayList<>();

            for (JsonNode result : results) {

                if (!result.isObject() || result.size() != 2) {
                    throw invalidResponse();
                }

                String outcome = requireText(result, "outcome");

                if (!OUTCOMES.contains(outcome)) {
                    throw invalidResponse();
                }

                parsed.add(new AgentWorkloadStatusResponse.Result(
                        requireUuid(result, "workloadId"),
                        outcome
                ));
            }

            return new AgentWorkloadStatusResponse(
                    requireUuid(root, "nodeId"),
                    requirePositiveLong(root, "registrationEpoch"),
                    requirePositiveLong(root, "acceptedSequence"),
                    parsed
            );

        } catch (IOException | RuntimeException exception) {
            throw invalidResponse();
        }
    }

    private static UUID requireUuid(JsonNode node, String field)
            throws IOException {

        String text = requireText(node, field);
        UUID value = UUID.fromString(text);

        if (!value.toString().equals(text)) {
            throw invalidResponse();
        }

        return value;
    }

    private static String requireText(JsonNode node, String field)
            throws IOException {

        JsonNode value = node.get(field);

        if (value == null || !value.isTextual()) {
            throw invalidResponse();
        }

        return value.textValue();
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

    private static IOException invalidResponse() {
        return new IOException("Invalid workload status response JSON");
    }
}
