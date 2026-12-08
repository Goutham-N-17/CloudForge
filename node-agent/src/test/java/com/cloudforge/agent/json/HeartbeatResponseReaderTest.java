package com.cloudforge.agent.json;

import com.cloudforge.common.enums.NodeStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HeartbeatResponseReaderTest {

    private static final String VALID_RESPONSE = """
            {
              "nodeId": "550e8400-e29b-41d4-a716-446655440000",
              "registrationEpoch": 1,
              "acceptedSequence": 10,
              "status": "READY",
              "reconciliationRequired": true,
              "heartbeatIntervalSeconds": 10,
              "serverTime": "2026-12-08T04:00:00Z"
            }
            """;

    private final HeartbeatResponseReader reader =
            new HeartbeatResponseReader();

    @Test
    void shouldReadValidResponse() throws Exception {

        var response = reader.read(VALID_RESPONSE);

        assertEquals(
                UUID.fromString(
                        "550e8400-e29b-41d4-a716-446655440000"
                ),
                response.nodeId()
        );

        assertEquals(1, response.registrationEpoch());
        assertEquals(10, response.acceptedSequence());
        assertEquals(NodeStatus.READY, response.status());
        assertTrue(response.reconciliationRequired());
        assertEquals(10, response.heartbeatIntervalSeconds());

        assertEquals(
                Instant.parse("2026-12-08T04:00:00Z"),
                response.serverTime()
        );
    }

    @Test
    void shouldAcceptDrainingStatus() throws Exception {

        var response = reader.read(
                VALID_RESPONSE.replace(
                        "\"READY\"", "\"DRAINING\""
                )
        );

        assertEquals(NodeStatus.DRAINING, response.status());
    }

    @Test
    void shouldAcceptReconciledResponse() throws Exception {

        var response = reader.read(
                VALID_RESPONSE.replace("true", "false")
        );

        assertFalse(response.reconciliationRequired());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "null",
            "[]",
            "{}",
            "not-json",
            "123"
    })
    void shouldRejectInvalidDocuments(String json) {

        assertThrows(
                IOException.class,
                () -> reader.read(json)
        );
    }

    @Test
    void shouldRejectNullInput() {

        assertThrows(
                IOException.class,
                () -> reader.read(null)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "registrationEpoch",
            "acceptedSequence",
            "status",
            "reconciliationRequired",
            "heartbeatIntervalSeconds",
            "serverTime"
    })
    void shouldRejectMissingFields(String field) throws Exception {

        var mapper = AgentJson.createMapper();

        var root =
                (com.fasterxml.jackson.databind.node.ObjectNode)
                        mapper.readTree(VALID_RESPONSE);

        root.remove(field);

        assertThrows(
                IOException.class,
                () -> reader.read(root.toString())
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "registrationEpoch",
            "acceptedSequence",
            "status",
            "reconciliationRequired",
            "heartbeatIntervalSeconds",
            "serverTime"
    })
    void shouldRejectNullFields(String field) throws Exception {

        var mapper = AgentJson.createMapper();

        var root =
                (com.fasterxml.jackson.databind.node.ObjectNode)
                        mapper.readTree(VALID_RESPONSE);

        root.putNull(field);

        assertThrows(
                IOException.class,
                () -> reader.read(root.toString())
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "-1",
            "1.5",
            "\"1\"",
            "true",
            "9223372036854775808"
    })
    void shouldRejectInvalidEpoch(String value) {

        String json = VALID_RESPONSE.replace(
                "\"registrationEpoch\": 1",
                "\"registrationEpoch\": " + value
        );

        assertThrows(
                IOException.class,
                () -> reader.read(json)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "-1",
            "10.5",
            "\"10\"",
            "false",
            "9223372036854775808"
    })
    void shouldRejectInvalidSequence(String value) {

        String json = VALID_RESPONSE.replace(
                "\"acceptedSequence\": 10",
                "\"acceptedSequence\": " + value
        );

        assertThrows(
                IOException.class,
                () -> reader.read(json)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "-1",
            "1.5",
            "\"10\"",
            "true",
            "2147483648"
    })
    void shouldRejectInvalidInterval(String value) {

        String json = VALID_RESPONSE.replace(
                "\"heartbeatIntervalSeconds\": 10",
                "\"heartbeatIntervalSeconds\": " + value
        );

        assertThrows(
                IOException.class,
                () -> reader.read(json)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DISABLED",
            "REMOVED",
            "REGISTERING",
            "SUSPECT",
            "UNREACHABLE",
            "ready",
            "UNKNOWN"
    })
    void shouldRejectInvalidStatus(String status) {

        assertThrows(
                IOException.class,
                () -> reader.read(
                        VALID_RESPONSE.replace("READY", status)
                )
        );
    }

    @Test
    void shouldRejectInvalidUuid() {

        assertThrows(
                IOException.class,
                () -> reader.read(
                        VALID_RESPONSE.replace(
                                "550e8400-e29b-41d4-a716-446655440000",
                                "invalid-uuid"
                        )
                )
        );
    }

    @Test
    void shouldRejectInvalidTimestamp() {

        assertThrows(
                IOException.class,
                () -> reader.read(
                        VALID_RESPONSE.replace(
                                "2026-12-08T04:00:00Z",
                                "invalid-time"
                        )
                )
        );
    }

    @Test
    void shouldRejectNonUtcTimestamp() {

        assertThrows(
                IOException.class,
                () -> reader.read(
                        VALID_RESPONSE.replace(
                                "2026-12-08T04:00:00Z",
                                "2026-12-08T09:30:00+05:30"
                        )
                )
        );
    }

    @Test
    void shouldRejectStringBoolean() {

        assertThrows(
                IOException.class,
                () -> reader.read(
                        VALID_RESPONSE.replace(
                                "true", "\"true\""
                        )
                )
        );
    }

    @Test
    void shouldRejectUnknownField() {

        String json = VALID_RESPONSE.replace(
                "\"status\": \"READY\"",
                "\"status\": \"READY\", \"unexpected\": 123"
        );

        assertThrows(
                IOException.class,
                () -> reader.read(json)
        );
    }

    @Test
    void shouldRejectDuplicateField() {

        String json = VALID_RESPONSE.replace(
                "\"status\": \"READY\"",
                "\"status\": \"READY\", \"status\": \"DRAINING\""
        );

        assertThrows(
                IOException.class,
                () -> reader.read(json)
        );
    }

    @Test
    void shouldRejectTrailingJson() {

        assertThrows(
                IOException.class,
                () -> reader.read(VALID_RESPONSE + "{}")
        );
    }

    @Test
    void shouldSanitizeExceptionMessage() {

        IOException exception = assertThrows(
                IOException.class,
                () -> reader.read("sensitive-server-data")
        );

        assertEquals(
                "Invalid heartbeat response JSON",
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }
}