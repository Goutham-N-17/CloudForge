
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.exception.NodeQueryException;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NodeQueryServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-01T10:00:00Z");

    private static final Sort EXPECTED_SORT =
            Sort.by(
                    Sort.Order.desc("createdAt"),
                    Sort.Order.asc("id")
            );

    private NodeRepository nodeRepository;

    private NodeQueryService queryService;


    @BeforeEach
    void setUp() {

        nodeRepository = mock(NodeRepository.class);

        queryService = new NodeQueryService(nodeRepository);
    }


    private Node createNode(String name) {

        Node node = new Node(
                name,
                name + "-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                8192L,
                100000L,
                NOW
        );

        ReflectionTestUtils.setField(
                node,
                "id",
                UUID.randomUUID()
        );

        return node;
    }


    private PageRequest pageable(int page, int size) {

        return PageRequest.of(
                page,
                size,
                EXPECTED_SORT
        );
    }


    // Individual node retrieval

    @Test
    void shouldReturnExistingNode() {

        Node node = createNode("worker-01");

        when(nodeRepository.findById(node.getId()))
                .thenReturn(Optional.of(node));

        var response = queryService.getNode(node.getId());

        assertEquals(node.getId(), response.nodeId());

        assertEquals("worker-01", response.nodeName());

        assertEquals("worker-01-host", response.hostname());

        assertEquals(NodeStatus.REGISTERING, response.status());

        assertEquals(4000, response.cpuCapacityMillicores());

        assertEquals(8192L, response.memoryCapacityMib());

        assertEquals(1L, response.registrationEpoch());

        assertTrue(response.reconciliationRequired());

        assertFalse(response.schedulable());

        verify(nodeRepository).findById(node.getId());

        verifyNoMoreInteractions(nodeRepository);
    }


    @Test
    void shouldRejectUnknownNode() {

        UUID nodeId = UUID.randomUUID();

        when(nodeRepository.findById(nodeId))
                .thenReturn(Optional.empty());

        var exception = assertThrows(
                NodeQueryException.class,
                () -> queryService.getNode(nodeId)
        );

        assertEquals(
                NodeQueryException.Reason.NODE_NOT_FOUND,
                exception.getReason()
        );

        verify(nodeRepository).findById(nodeId);
    }


    @Test
    void shouldRejectNullNodeId() {

        var exception = assertThrows(
                NodeQueryException.class,
                () -> queryService.getNode(null)
        );

        assertEquals(
                NodeQueryException.Reason.INVALID_NODE_ID,
                exception.getReason()
        );

        verifyNoInteractions(nodeRepository);
    }


    // Pagination

    @Test
    void shouldUseDefaultPagination() {

        var request = pageable(0, 20);

        when(nodeRepository.findByStatusNot(
                NodeStatus.REMOVED,
                request
        )).thenReturn(Page.empty(request));

        var response = queryService.listNodes();

        assertEquals(0, response.page());

        assertEquals(20, response.size());

        assertTrue(response.nodes().isEmpty());

        verify(nodeRepository).findByStatusNot(
                NodeStatus.REMOVED,
                request
        );

        verifyNoMoreInteractions(nodeRepository);
    }


    @Test
    void shouldMapPaginatedNodeResults() {

        Node first = createNode("worker-01");

        Node second = createNode("worker-02");

        var request = pageable(1, 2);

        var result = new PageImpl<>(
                List.of(first, second),
                request,
                5
        );

        when(nodeRepository.findByStatusNot(
                NodeStatus.REMOVED,
                request
        )).thenReturn(result);

        var response = queryService.listNodes(
                1,
                2,
                null
        );

        assertEquals(1, response.page());

        assertEquals(2, response.size());

        assertEquals(5L, response.totalElements());

        assertEquals(3, response.totalPages());

        assertTrue(response.hasNext());

        assertTrue(response.hasPrevious());

        assertEquals(2, response.nodes().size());

        assertEquals(
                first.getId(),
                response.nodes().get(0).nodeId()
        );

        assertEquals(
                second.getId(),
                response.nodes().get(1).nodeId()
        );

        verify(nodeRepository).findByStatusNot(
                NodeStatus.REMOVED,
                request
        );
    }


    @Test
    void shouldReturnEmptyPage() {

        var request = pageable(0, 10);

        when(nodeRepository.findByStatusNot(
                NodeStatus.REMOVED,
                request
        )).thenReturn(Page.empty(request));

        var response = queryService.listNodes(
                0,
                10,
                null
        );

        assertTrue(response.nodes().isEmpty());

        assertEquals(0L, response.totalElements());

        assertEquals(0, response.totalPages());

        assertFalse(response.hasNext());

        assertFalse(response.hasPrevious());
    }


    @Test
    void shouldAllowMaximumPageSize() {

        var request = pageable(0, 100);

        when(nodeRepository.findByStatusNot(
                NodeStatus.REMOVED,
                request
        )).thenReturn(Page.empty(request));

        var response = queryService.listNodes(
                0,
                100,
                null
        );

        assertEquals(100, response.size());

        verify(nodeRepository).findByStatusNot(
                NodeStatus.REMOVED,
                request
        );
    }


    // Removed node visibility

    @Test
    void shouldAllowExplicitRemovedNodeLookup() {

        Node node = createNode("removed-worker");

        ReflectionTestUtils.setField(
                node,
                "status",
                NodeStatus.REMOVED
        );

        ReflectionTestUtils.setField(
                node,
                "removedAt",
                NOW
        );

        when(nodeRepository.findById(node.getId()))
                .thenReturn(Optional.of(node));

        var response = queryService.getNode(node.getId());

        assertEquals(NodeStatus.REMOVED, response.status());

        assertEquals(NOW, response.removedAt());

        assertFalse(response.schedulable());
    }


    // All seven lifecycle status filters

    @ParameterizedTest
    @EnumSource(NodeStatus.class)
    void shouldFilterByExplicitStatus(NodeStatus status) {

        var request = pageable(0, 20);

        when(nodeRepository.findByStatus(
                status,
                request
        )).thenReturn(Page.empty(request));

        var response = queryService.listNodes(
                0,
                20,
                status
        );

        assertTrue(response.nodes().isEmpty());

        verify(nodeRepository).findByStatus(
                status,
                request
        );

        verifyNoMoreInteractions(nodeRepository);
    }


    // Invalid pagination

    @ParameterizedTest
    @CsvSource({
            "-1, 20",
            "0, 0",
            "0, -1",
            "0, 101",
            "2147483647, 2",
            "2147483647, 100",
            "-2147483648, 1"
    })
    void shouldRejectInvalidPagination(
            int page,
            int size
    ) {

        var exception = assertThrows(
                NodeQueryException.class,
                () -> queryService.listNodes(
                        page,
                        size,
                        null
                )
        );

        assertEquals(
                NodeQueryException.Reason.INVALID_PAGINATION,
                exception.getReason()
        );

        verifyNoInteractions(nodeRepository);
    }
}
