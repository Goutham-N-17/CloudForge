
package com.cloudforge.agent.json;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class AgentJsonTest {

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    record SampleMessage(
            String status,
            Instant timestamp
    ) {
    }

    @Test
    void shouldSerializeAndDeserializeInstant()
            throws Exception {

        Instant timestamp =
                Instant.parse("2026-12-02T10:00:00Z");

        SampleMessage original =
                new SampleMessage("UP", timestamp);

        String json =
                mapper.writeValueAsString(original);

        assertTrue(
                json.contains("2026-12-02T10:00:00Z")
        );

        SampleMessage restored =
                mapper.readValue(
                        json,
                        SampleMessage.class
                );

        assertEquals(original, restored);
    }

    @Test
    void shouldRejectDuplicateKeys() {

        String json =
                """
                {
                    "status": "UP",
                    "status": "DOWN"
                }
                """;

        assertThrows(
                JsonProcessingException.class,
                () -> mapper.readTree(json)
        );
    }

    @Test
    void shouldRejectTrailingJsonContent() {

        String json =
                """
                {"status":"UP"} {"status":"DOWN"}
                """;

        assertThrows(
                JsonProcessingException.class,
                () -> mapper.readTree(json)
        );
    }

    @Test
    void shouldRejectUnknownProperties() {

        String json =
                """
                {
                    "status": "UP",
                    "timestamp": "2026-12-02T10:00:00Z",
                    "unexpected": true
                }
                """;

        assertThrows(
                JsonProcessingException.class,
                () -> mapper.readValue(
                        json,
                        SampleMessage.class
                )
        );
    }

    @Test
    void shouldRejectMalformedJson() {

        assertThrows(
                JsonProcessingException.class,
                () -> mapper.readTree(
                        "{\"status\":"
                )
        );
    }
}
