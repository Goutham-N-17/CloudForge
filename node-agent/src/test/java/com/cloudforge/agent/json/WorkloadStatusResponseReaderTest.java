package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentWorkloadStatusResponse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkloadStatusResponseReaderTest {

    private static final ObjectMapper MAPPER = AgentJson.createMapper();

    private static final UUID NODE_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440000");

    private static final UUID WORKLOAD_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440001");

    private final WorkloadStatusResponseReader reader =
            new WorkloadStatusResponseReader();

    @Test
    void shouldReadAcknowledgedReport() throws IOException {

        assertEquals(
                new AgentWorkloadStatusResponse(
                        NODE_ID,
                        2,
                        17,
                        List.of(new AgentWorkloadStatusResponse.Result(
                                WORKLOAD_ID,
                                "RECORDED"
                        ))
                ),
                reader.read(valid().toString())
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "RECORDED", "UNCHANGED", "STALE_GENERATION",
            "UNKNOWN_WORKLOAD"
    })
    void shouldAcceptEveryKnownOutcome(String outcome)
            throws IOException {

        ObjectNode response = valid();
        ((ObjectNode) response.get("results").get(0))
                .put("outcome", outcome);

        assertEquals(
                outcome,
                reader.read(response.toString())
                        .results()
                        .get(0)
                        .outcome()
        );
    }

    @Test
    void shouldRejectMissingOrAdditionalFields() {

        assertInvalid(root -> root.remove("nodeId"));
        assertInvalid(root -> root.remove("results"));
        assertInvalid(root -> root.put("extra", 1));
        assertInvalid(root -> root.remove("acceptedSequence")
                .toString());
        assertInvalid(root -> result(root).remove("outcome"));
        assertInvalid(root -> result(root).put("extra", 1));
    }

    @Test
    void shouldRejectInvalidValues() {

        assertInvalid(root -> root.put("nodeId", "node"));
        assertInvalid(root -> root.put(
                "nodeId", NODE_ID.toString().toUpperCase()));
        assertInvalid(root -> root.put("registrationEpoch", 0));
        assertInvalid(root -> root.put("registrationEpoch", "2"));
        assertInvalid(root -> root.put("acceptedSequence", 1.5));
        assertInvalid(root -> root.put("results", "none"));
        assertInvalid(root -> result(root).put("outcome", "LOST"));
        assertInvalid(root -> result(root).put("outcome", 1));
        assertInvalid(root -> result(root).putNull("workloadId"));
    }

    @Test
    void shouldRejectInputThatIsNotAnObject() {

        for (String json : List.of("", "null", "[]", "1", "{")) {
            IOException failure = assertThrows(
                    IOException.class,
                    () -> reader.read(json)
            );
            assertEquals(
                    "Invalid workload status response JSON",
                    failure.getMessage()
            );
        }
    }

    // ========================================================
    // Helpers
    // ========================================================

    private static ObjectNode valid() {

        ObjectNode root = MAPPER.createObjectNode();
        root.put("nodeId", NODE_ID.toString());
        root.put("registrationEpoch", 2);
        root.put("acceptedSequence", 17);

        ObjectNode result = root.putArray("results").addObject();
        result.put("workloadId", WORKLOAD_ID.toString());
        result.put("outcome", "RECORDED");

        return root;
    }

    private static ObjectNode result(ObjectNode root) {
        return (ObjectNode) root.get("results").get(0);
    }

    private void assertInvalid(Consumer<ObjectNode> change) {

        ObjectNode response = valid();
        change.accept(response);

        assertThrows(
                IOException.class,
                () -> reader.read(response.toString())
        );
    }
}
