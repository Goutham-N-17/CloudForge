package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentWorkloadInventoryResponse;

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

class WorkloadInventoryResponseReaderTest {

    private static final ObjectMapper MAPPER = AgentJson.createMapper();

    private static final UUID NODE_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440000");

    private final WorkloadInventoryResponseReader reader =
            new WorkloadInventoryResponseReader();

    @Test
    void shouldReadAcceptedInventory() throws IOException {

        assertEquals(
                new AgentWorkloadInventoryResponse(
                        NODE_ID, 2, 17, true, 1, 2, 3, 4, 5, 6, 7),
                reader.read(valid().toString())
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "matching", "missing", "mismatched", "uncertain",
            "unexpected", "untracked", "resolvedCommands"
    })
    void shouldRequireEveryCount(String count) {

        assertInvalid(root -> root.remove(count));
        assertInvalid(root -> root.put(count, -1));
        assertInvalid(root -> root.put(count, 1.5));
        assertInvalid(root -> root.put(count, "1"));
        assertInvalid(root -> root.put(count, 1L + Integer.MAX_VALUE));
    }

    @Test
    void shouldRejectMissingOrAdditionalFields() {

        assertInvalid(root -> root.remove("nodeId"));
        assertInvalid(root -> root.remove("reconciliationRequired"));
        assertInvalid(root -> root.put("extra", 1));

        // Same number of fields, but one of them unknown.
        assertInvalid(root -> {
            root.remove("acceptedSequence");
            root.put("sequence", 17);
        });
    }

    @Test
    void shouldRejectInvalidValues() {

        assertInvalid(root -> root.put("nodeId", "node"));
        assertInvalid(root -> root.put(
                "nodeId", NODE_ID.toString().toUpperCase()));
        assertInvalid(root -> root.put("registrationEpoch", 0));
        assertInvalid(root -> root.put("acceptedSequence", "17"));
        assertInvalid(root -> root.put("reconciliationRequired", "true"));
        assertInvalid(root -> root.put("reconciliationRequired", 1));
        assertInvalid(root -> root.putNull("reconciliationRequired"));
    }

    @Test
    void shouldRejectInputThatIsNotAnObject() {

        for (String json : List.of("", "null", "[]", "1", "{")) {
            IOException failure = assertThrows(
                    IOException.class,
                    () -> reader.read(json)
            );
            assertEquals(
                    "Invalid workload inventory response JSON",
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
        root.put("reconciliationRequired", true);
        root.put("matching", 1);
        root.put("missing", 2);
        root.put("mismatched", 3);
        root.put("uncertain", 4);
        root.put("unexpected", 5);
        root.put("untracked", 6);
        root.put("resolvedCommands", 7);

        return root;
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
