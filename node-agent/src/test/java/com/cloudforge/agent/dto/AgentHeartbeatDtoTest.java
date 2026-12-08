package com.cloudforge.agent.dto;

import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.common.enums.NodeStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AgentHeartbeatDtoTest {

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final Instant NOW =
            Instant.parse("2026-12-08T04:00:00Z");

    @Test
    void shouldCreateValidRequest() {

        var request = new AgentHeartbeatRequest(
                1, 10, 25.5, 1024, 5000L, 2
        );

        assertEquals(1, request.registrationEpoch());
        assertEquals(10, request.sequence());
        assertEquals(25.5, request.cpuUsagePercent());
        assertEquals(1024, request.memoryUsedMib());
        assertEquals(5000L, request.diskFreeMib());
        assertEquals(2, request.runningWorkloads());
    }

    @Test
    void shouldAllowUnknownDiskAvailability() {

        var request = new AgentHeartbeatRequest(
                1, 1, 0, 0, null, 0
        );

        assertNull(request.diskFreeMib());
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void shouldRejectInvalidEpoch(long epoch) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatRequest(
                        epoch, 1, 10, 100, null, 0
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void shouldRejectInvalidSequence(long sequence) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatRequest(
                        1, sequence, 10, 100, null, 0
                )
        );
    }

    @ParameterizedTest
    @ValueSource(doubles = {
            -0.01,
            100.01,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY
    })
    void shouldRejectInvalidCpuUsage(double usage) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatRequest(
                        1, 1, usage, 100, null, 0
                )
        );
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, 100.0})
    void shouldAllowCpuBoundaries(double usage) {

        assertDoesNotThrow(
                () -> new AgentHeartbeatRequest(
                        1, 1, usage, 0, 0L, 0
                )
        );
    }

    @Test
    void shouldRejectNegativeMemoryUsage() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatRequest(
                        1, 1, 10, -1, null, 0
                )
        );
    }

    @Test
    void shouldRejectNegativeDiskAvailability() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatRequest(
                        1, 1, 10, 100, -1L, 0
                )
        );
    }

    @Test
    void shouldRejectNegativeWorkloadCount() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatRequest(
                        1, 1, 10, 100, null, -1
                )
        );
    }

    @Test
    void shouldSerializeOnlyExpectedRequestFields()
            throws Exception {

        var request = new AgentHeartbeatRequest(
                1, 10, 25.5, 1024, null, 0
        );

        var mapper = AgentJson.createMapper();

        var json = mapper.readTree(
                mapper.writeValueAsString(request)
        );

        assertEquals(6, json.size());
        assertEquals(1, json.get("registrationEpoch").asLong());
        assertEquals(10, json.get("sequence").asLong());
        assertEquals(25.5, json.get("cpuUsagePercent").asDouble());
        assertEquals(1024, json.get("memoryUsedMib").asLong());
        assertTrue(json.get("diskFreeMib").isNull());
        assertEquals(0, json.get("runningWorkloads").asInt());

        assertFalse(json.has("credential"));
        assertFalse(json.has("enrollmentToken"));
    }

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {"READY", "DRAINING"}
    )
    void shouldAcceptValidResponseStatus(NodeStatus status) {

        var response = new AgentHeartbeatResponse(
                NODE_ID, 1, 10, status,
                true, 10, NOW
        );

        assertEquals(NODE_ID, response.nodeId());
        assertEquals(1, response.registrationEpoch());
        assertEquals(10, response.acceptedSequence());
        assertEquals(status, response.status());
        assertTrue(response.reconciliationRequired());
        assertEquals(10, response.heartbeatIntervalSeconds());
        assertEquals(NOW, response.serverTime());
    }

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {"READY", "DRAINING"},
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectUnexpectedResponseStatus(
            NodeStatus status
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatResponse(
                        NODE_ID, 1, 10, status,
                        true, 10, NOW
                )
        );
    }

    @Test
    void shouldRejectInvalidResponseEpoch() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatResponse(
                        NODE_ID, 0, 10, NodeStatus.READY,
                        true, 10, NOW
                )
        );
    }

    @Test
    void shouldRejectInvalidAcceptedSequence() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatResponse(
                        NODE_ID, 1, 0, NodeStatus.READY,
                        true, 10, NOW
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void shouldRejectInvalidHeartbeatInterval(int interval) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AgentHeartbeatResponse(
                        NODE_ID, 1, 10, NodeStatus.READY,
                        true, interval, NOW
                )
        );
    }

    @Test
    void shouldRejectMissingNodeId() {

        assertThrows(
                NullPointerException.class,
                () -> new AgentHeartbeatResponse(
                        null, 1, 10, NodeStatus.READY,
                        true, 10, NOW
                )
        );
    }

    @Test
    void shouldRejectMissingStatus() {

        assertThrows(
                NullPointerException.class,
                () -> new AgentHeartbeatResponse(
                        NODE_ID, 1, 10, null,
                        true, 10, NOW
                )
        );
    }

    @Test
    void shouldRejectMissingServerTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new AgentHeartbeatResponse(
                        NODE_ID, 1, 10, NodeStatus.READY,
                        true, 10, null
                )
        );
    }

    @Test
    void shouldAllowReconciledNodeResponse() {

        var response = new AgentHeartbeatResponse(
                NODE_ID, 1, 10, NodeStatus.READY,
                false, 10, NOW
        );

        assertFalse(response.reconciliationRequired());
    }
}