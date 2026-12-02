
package com.cloudforge.controlplane.node.dto;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.entity.Node;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NodeQueryDtoTest {

    private static final UUID NODE_ID =
            UUID.fromString(
                    "123e4567-e89b-42d3-a456-426614174000"
            );

    private static final Instant NOW =
            Instant.parse("2026-11-30T11:30:00Z");


    
    private Node sampleNode(
            NodeStatus status,
            boolean reconciliationRequired
    ) {

        Node node = mock(Node.class);

        // Node identity

        when(node.getId()).thenReturn(NODE_ID);

        when(node.getNodeName()).thenReturn("worker-01");

        when(node.getHostname()).thenReturn("worker-host");

        when(node.getPlatform()).thenReturn("linux");

        when(node.getArchitecture()).thenReturn("amd64");

        when(node.getOsVersion()).thenReturn("Ubuntu 24.04");

        when(node.getAgentVersion()).thenReturn("0.1.0");


        // Registered resource capacities

        when(node.getCpuCapacityMillicores())
            .thenReturn(4000);

        when(node.getMemoryCapacityMib())
            .thenReturn(4096L);

        when(node.getDiskCapacityMib())
            .thenReturn(51200L);


    // Unknown initial resource utilization

        when(node.getCpuUsagePercent())
            .thenReturn(null);

        when(node.getMemoryUsedMib())
            .thenReturn(null);

        when(node.getDiskFreeMib())
            .thenReturn(null);

        when(node.getRunningWorkloads())
            .thenReturn(null);


    // Node lifecycle information

        when(node.getStatus()).thenReturn(status);

        when(node.getRegistrationEpoch())
            .thenReturn(1L);

        when(node.getLastHeartbeatSequence())
            .thenReturn(0L);

        when(node.getLastHeartbeatAt())
            .thenReturn(null);

        when(node.getStatusChangedAt())
            .thenReturn(NOW);

        when(node.getLastInventoryAt())
            .thenReturn(null);

        when(node.isReconciliationRequired())
                .thenReturn(reconciliationRequired);


        // Audit timestamps

        when(node.getCreatedAt()).thenReturn(NOW);

        when(node.getUpdatedAt()).thenReturn(NOW);

        when(node.getRemovedAt()).thenReturn(
                status == NodeStatus.REMOVED ? NOW : null
        );

        return node;
    }



    private NodeQueryResponse sampleResponse() {

        return NodeQueryResponse.from(
                sampleNode(
                        NodeStatus.REGISTERING,
                        true
                )
        );
    }


    private ObjectMapper objectMapper() {

        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(
                        SerializationFeature
                                .WRITE_DATES_AS_TIMESTAMPS
                );
    }


    // ==========================================
    // Node entity conversion
    // ==========================================

    @Test
    void shouldMapNodeIdentityAndCapacity() {

        var response = sampleResponse();

        assertEquals(NODE_ID, response.nodeId());

        assertEquals(
                "worker-01",
                response.nodeName()
        );

        assertEquals(
                "worker-host",
                response.hostname()
        );

        assertEquals("linux", response.platform());

        assertEquals("amd64", response.architecture());

        assertEquals(
                "Ubuntu 24.04",
                response.osVersion()
        );

        assertEquals(
                "0.1.0",
                response.agentVersion()
        );

        assertEquals(
                4000,
                response.cpuCapacityMillicores()
        );

        assertEquals(
                4096L,
                response.memoryCapacityMib()
        );

        assertEquals(
                51200L,
                response.diskCapacityMib().longValue()
        );

        assertEquals(
                NodeStatus.REGISTERING,
                response.status()
        );

        assertEquals(1L, response.registrationEpoch());

        assertEquals(0L, response.lastHeartbeatSequence());

        assertEquals(NOW, response.createdAt());

        assertFalse(response.schedulable());
    }


    @Test
    void shouldPreserveUnknownInitialMetrics() {

        var response = sampleResponse();

        assertNull(response.cpuUsagePercent());

        assertNull(response.memoryUsedMib());

        assertNull(response.diskFreeMib());

        assertNull(response.runningWorkloads());

        assertNull(response.lastHeartbeatAt());

        assertNull(response.lastInventoryAt());
    }


    @Test
    void shouldMapReportedHeartbeatMetrics() {

        Node node = sampleNode(
                NodeStatus.READY,
                false
        );

        when(node.getCpuUsagePercent())
                .thenReturn(24.5);

        when(node.getMemoryUsedMib())
                .thenReturn(1536L);

        when(node.getDiskFreeMib())
                .thenReturn(40960L);

        when(node.getRunningWorkloads())
                .thenReturn(2);

        when(node.getLastHeartbeatSequence())
                .thenReturn(125L);

        when(node.getLastHeartbeatAt())
                .thenReturn(NOW);

        var response = NodeQueryResponse.from(node);

        assertEquals(
                24.5,
                response.cpuUsagePercent().doubleValue()
        );

        assertEquals(
                1536L,
                response.memoryUsedMib().longValue()
        );

        assertEquals(
                40960L,
                response.diskFreeMib().longValue()
        );

        assertEquals(
                2,
                response.runningWorkloads().intValue()
        );

        assertEquals(
                125L,
                response.lastHeartbeatSequence()
        );

        assertEquals(NOW, response.lastHeartbeatAt());

        assertTrue(response.schedulable());
    }


    @Test
    void shouldRejectNullNode() {

        assertThrows(
                NullPointerException.class,
                () -> NodeQueryResponse.from(null)
        );
    }


    // ==========================================
    // Scheduling eligibility
    // ==========================================

    @Test
    void shouldAllowReadyReconciledNode() {

        var response = NodeQueryResponse.from(
                sampleNode(NodeStatus.READY, false)
        );

        assertTrue(response.schedulable());
    }


    @Test
    void shouldRejectReadyNodeRequiringReconciliation() {

        var response = NodeQueryResponse.from(
                sampleNode(NodeStatus.READY, true)
        );

        assertFalse(response.schedulable());
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = "READY",
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectNonReadyNodesForScheduling(
            NodeStatus status
    ) {

        var response = NodeQueryResponse.from(
                sampleNode(status, false)
        );

        assertFalse(response.schedulable());
    }


    // ==========================================
    // JSON contract
    // ==========================================

    @Test
    void shouldSerializeOnlyApprovedNodeFields()
            throws Exception {

        var mapper = objectMapper();

        var json = mapper.readTree(
                mapper.writeValueAsString(
                        sampleResponse()
                )
        );

        assertEquals(25, json.size());

        assertEquals(
                NODE_ID.toString(),
                json.get("nodeId").asText()
        );

        assertEquals(
                "REGISTERING",
                json.get("status").asText()
        );

        assertEquals(
                NOW.toString(),
                json.get("createdAt").asText()
        );

        assertFalse(
                json.get("schedulable").asBoolean()
        );

        assertTrue(
                json.get("cpuUsagePercent").isNull()
        );

        assertFalse(json.has("credential"));

        assertFalse(json.has("credentialHash"));

        assertFalse(json.has("enrollmentToken"));

        assertFalse(json.has("tokenHash"));

        assertFalse(json.has("version"));
    }


    // ==========================================
    // Pagination
    // ==========================================

    @Test
    void shouldMapFirstPage() {

        var source = new PageImpl<>(
                List.of(
                        sampleNode(
                                NodeStatus.REGISTERING,
                                true
                        )
                ),
                PageRequest.of(0, 1),
                3
        );

        var response = NodePageResponse.from(source);

        assertEquals(1, response.nodes().size());

        assertEquals(0, response.page());

        assertEquals(1, response.size());

        assertEquals(3L, response.totalElements());

        assertEquals(3, response.totalPages());

        assertTrue(response.hasNext());

        assertFalse(response.hasPrevious());
    }


    @Test
    void shouldMapLastPage() {

        var source = new PageImpl<>(
                List.of(
                        sampleNode(
                                NodeStatus.READY,
                                false
                        )
                ),
                PageRequest.of(2, 1),
                3
        );

        var response = NodePageResponse.from(source);

        assertEquals(2, response.page());

        assertEquals(3, response.totalPages());

        assertFalse(response.hasNext());

        assertTrue(response.hasPrevious());
    }


    @Test
    void shouldMapEmptyPage() {

        var source = new PageImpl<Node>(
                List.of(),
                PageRequest.of(0, 20),
                0
        );

        var response = NodePageResponse.from(source);

        assertTrue(response.nodes().isEmpty());

        assertEquals(0L, response.totalElements());

        assertEquals(0, response.totalPages());

        assertFalse(response.hasNext());

        assertFalse(response.hasPrevious());
    }


    @Test
    void shouldDefensivelyCopyNodeList() {

        List<NodeQueryResponse> original =
                new ArrayList<>();

        original.add(sampleResponse());

        var response = new NodePageResponse(
                original,
                0,
                20,
                1,
                1,
                false,
                false
        );

        original.clear();

        assertEquals(1, response.nodes().size());

        assertThrows(
                UnsupportedOperationException.class,
                () -> response.nodes().clear()
        );
    }


    @Test
    void shouldRejectNegativePageNumber() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodePageResponse(
                        List.of(),
                        -1,
                        20,
                        0,
                        0,
                        false,
                        false
                )
        );
    }


    @Test
    void shouldRejectZeroPageSize() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodePageResponse(
                        List.of(),
                        0,
                        0,
                        0,
                        0,
                        false,
                        false
                )
        );
    }


    @Test
    void shouldRejectNegativePaginationTotals() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodePageResponse(
                        List.of(),
                        0,
                        20,
                        -1,
                        0,
                        false,
                        false
                )
        );
    }


    @Test
    void shouldRejectNodeCountExceedingPageSize() {

        var node = sampleResponse();

        assertThrows(
                IllegalArgumentException.class,
                () -> new NodePageResponse(
                        List.of(node, node),
                        0,
                        1,
                        2,
                        2,
                        true,
                        false
                )
        );
    }


    @Test
    void shouldSerializePaginationContract()
            throws Exception {

        var response = new NodePageResponse(
                List.of(sampleResponse()),
                0,
                20,
                1,
                1,
                false,
                false
        );

        var mapper = objectMapper();

        var json = mapper.readTree(
                mapper.writeValueAsString(response)
        );

        assertEquals(7, json.size());

        assertEquals(1, json.get("nodes").size());

        assertEquals(0, json.get("page").asInt());

        assertEquals(20, json.get("size").asInt());

        assertEquals(
                1L,
                json.get("totalElements").asLong()
        );

        assertEquals(
                1,
                json.get("totalPages").asInt()
        );

        assertFalse(json.get("hasNext").asBoolean());

        assertFalse(json.get("hasPrevious").asBoolean());
    }
}
