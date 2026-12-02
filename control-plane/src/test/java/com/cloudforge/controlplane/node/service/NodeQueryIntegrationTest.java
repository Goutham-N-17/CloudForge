
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.node.dto.NodeQueryResponse;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.exception.NodeQueryException;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.jdbc.core.JdbcTemplate;

import org.springframework.test.context.ActiveProfiles;

import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;


@SpringBootTest
@ActiveProfiles("test")
class NodeQueryIntegrationTest {

    private static final Instant NOW =
            Instant.parse("2026-12-01T10:00:00Z");


    @Autowired
    private NodeQueryService queryService;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;


    @BeforeEach
    void setUp() {

        cleanDatabase();
    }


    @AfterEach
    void tearDown() {

        cleanDatabase();
    }


    private void cleanDatabase() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertEquals(
                "cloudforge_test",
                database,
                "Refusing to clean a non-test database"
        );

        jdbcTemplate.update(
                "DELETE FROM node_metrics"
        );

        jdbcTemplate.update(
                "DELETE FROM node_credentials"
        );

        jdbcTemplate.update(
                "DELETE FROM enrollment_tokens"
        );

        jdbcTemplate.update(
                "DELETE FROM nodes"
        );
    }


    private UUID createNode(
            String name,
            NodeStatus status,
            Instant createdAt,
            boolean reconciliationRequired
    ) {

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
                createdAt
        );

        Node saved = nodeRepository.saveAndFlush(node);

        // Test fixture preparation only.
        // Production lifecycle transitions belong to D1.11.

        jdbcTemplate.update(
                """
                UPDATE nodes
                SET status = ?,
                    reconciliation_required = ?,
                    removed_at = CASE
                        WHEN ? = 'REMOVED'
                        THEN created_at
                        ELSE NULL
                    END
                WHERE id = ?
                """,
                status.name(),
                reconciliationRequired,
                status.name(),
                saved.getId()
        );

        return saved.getId();
    }


    private UUID createNode(
            String name,
            NodeStatus status
    ) {

        return createNode(
                name,
                status,
                NOW,
                true
        );
    }


    private void createFiveNodes() {

        for (int i = 1; i <= 5; i++) {

            createNode(
                    "worker-" + i,
                    NodeStatus.REGISTERING,
                    NOW.plusSeconds(i),
                    true
            );
        }
    }


    // Individual node retrieval

    @Test
    void shouldRetrievePersistedNode() {

        UUID nodeId = createNode(
                "worker-01",
                NodeStatus.REGISTERING
        );

        var response = queryService.getNode(nodeId);

        assertEquals(nodeId, response.nodeId());

        assertEquals("worker-01", response.nodeName());

        assertEquals("worker-01-host", response.hostname());

        assertEquals("linux", response.platform());

        assertEquals("amd64", response.architecture());

        assertEquals(4000, response.cpuCapacityMillicores());

        assertEquals(8192L, response.memoryCapacityMib());

        assertEquals(100000L, response.diskCapacityMib());

        assertEquals(NodeStatus.REGISTERING, response.status());

        assertEquals(NOW, response.createdAt());

        assertEquals(1L, response.registrationEpoch());

        assertTrue(response.reconciliationRequired());

        assertFalse(response.schedulable());
    }


    @Test
    void shouldRejectUnknownNode() {

        var exception = assertThrows(
                NodeQueryException.class,
                () -> queryService.getNode(
                        UUID.randomUUID()
                )
        );

        assertEquals(
                NodeQueryException.Reason.NODE_NOT_FOUND,
                exception.getReason()
        );
    }


    @Test
    void shouldRetrieveRemovedNodeDetails() {

        UUID nodeId = createNode(
                "removed-worker",
                NodeStatus.REMOVED
        );

        var response = queryService.getNode(nodeId);

        assertEquals(NodeStatus.REMOVED, response.status());

        assertEquals(NOW, response.removedAt());

        assertFalse(response.schedulable());
    }


    // Default visibility

    @Test
    void shouldExcludeRemovedNodesByDefault() {

        createNode(
                "active-worker",
                NodeStatus.READY
        );

        createNode(
                "removed-worker",
                NodeStatus.REMOVED
        );

        createNode(
                "disabled-worker",
                NodeStatus.DISABLED
        );

        var response = queryService.listNodes();

        assertEquals(2L, response.totalElements());

        assertEquals(2, response.nodes().size());

        assertTrue(
                response.nodes().stream()
                        .noneMatch(node ->
                                node.status() == NodeStatus.REMOVED
                        )
        );
    }


    @Test
    void shouldReturnEmptyPageWhenAllNodesAreRemoved() {

        createNode(
                "removed-worker-01",
                NodeStatus.REMOVED
        );

        createNode(
                "removed-worker-02",
                NodeStatus.REMOVED
        );

        var response = queryService.listNodes();

        assertEquals(0L, response.totalElements());

        assertTrue(response.nodes().isEmpty());

        assertEquals(0, response.totalPages());
    }


    // Lifecycle filtering

    @ParameterizedTest
    @EnumSource(NodeStatus.class)
    void shouldFilterEveryLifecycleStatus(
            NodeStatus expectedStatus
    ) {

        for (NodeStatus status : NodeStatus.values()) {

            createNode(
                    "worker-" + status.name().toLowerCase(),
                    status
            );
        }

        var response = queryService.listNodes(
                0,
                20,
                expectedStatus
        );

        assertEquals(1L, response.totalElements());

        assertEquals(1, response.nodes().size());

        assertEquals(
                expectedStatus,
                response.nodes().getFirst().status()
        );
    }


    // Pagination

    @Test
    void shouldReturnFirstPage() {

        createFiveNodes();

        var response = queryService.listNodes(
                0,
                2,
                null
        );

        assertEquals(0, response.page());

        assertEquals(2, response.size());

        assertEquals(5L, response.totalElements());

        assertEquals(3, response.totalPages());

        assertEquals(2, response.nodes().size());

        assertTrue(response.hasNext());

        assertFalse(response.hasPrevious());

        assertEquals(
                List.of("worker-5", "worker-4"),
                response.nodes().stream()
                        .map(NodeQueryResponse::nodeName)
                        .toList()
        );
    }


    @Test
    void shouldReturnMiddlePage() {

        createFiveNodes();

        var response = queryService.listNodes(
                1,
                2,
                null
        );

        assertEquals(1, response.page());

        assertEquals(5L, response.totalElements());

        assertEquals(2, response.nodes().size());

        assertTrue(response.hasNext());

        assertTrue(response.hasPrevious());

        assertEquals(
                List.of("worker-3", "worker-2"),
                response.nodes().stream()
                        .map(NodeQueryResponse::nodeName)
                        .toList()
        );
    }


    @Test
    void shouldReturnPartialLastPage() {

        createFiveNodes();

        var response = queryService.listNodes(
                2,
                2,
                null
        );

        assertEquals(5L, response.totalElements());

        assertEquals(3, response.totalPages());

        assertEquals(1, response.nodes().size());

        assertEquals(
                "worker-1",
                response.nodes().getFirst().nodeName()
        );

        assertFalse(response.hasNext());

        assertTrue(response.hasPrevious());
    }


    @Test
    void shouldReturnEmptyOutOfRangePage() {

        createFiveNodes();

        var response = queryService.listNodes(
                10,
                2,
                null
        );

        assertEquals(10, response.page());

        assertEquals(5L, response.totalElements());

        assertTrue(response.nodes().isEmpty());

        assertFalse(response.hasNext());
    }


    // Deterministic ordering

    @Test
    void shouldSortNewestNodesFirst() {

        createNode(
                "middle",
                NodeStatus.REGISTERING,
                NOW.plusSeconds(10),
                true
        );

        createNode(
                "newest",
                NodeStatus.REGISTERING,
                NOW.plusSeconds(20),
                true
        );

        createNode(
                "oldest",
                NodeStatus.REGISTERING,
                NOW,
                true
        );

        var response = queryService.listNodes();

        assertEquals(
                List.of("newest", "middle", "oldest"),
                response.nodes().stream()
                        .map(NodeQueryResponse::nodeName)
                        .toList()
        );
    }


    @Test
    void shouldUseUuidAsSecondarySortKey() {

        UUID first = createNode(
                "worker-first",
                NodeStatus.REGISTERING
        );

        UUID second = createNode(
                "worker-second",
                NodeStatus.REGISTERING
        );

        UUID third = createNode(
                "worker-third",
                NodeStatus.REGISTERING
        );

        List<UUID> expected = List.of(
                first,
                second,
                third
        ).stream()
                .sorted(
                        java.util.Comparator.comparing(
                                UUID::toString
                        )
                )
                .toList();

        var response = queryService.listNodes();

        List<UUID> actual = response.nodes().stream()
                .map(NodeQueryResponse::nodeId)
                .toList();

        assertEquals(expected, actual);

        assertEquals(
                actual,
                queryService.listNodes().nodes().stream()
                        .map(NodeQueryResponse::nodeId)
                        .toList()
        );
    }


    // Scheduling eligibility

    @Test
    void shouldReportReconciledReadyNodeAsSchedulable() {

        UUID nodeId = createNode(
                "ready-worker",
                NodeStatus.READY,
                NOW,
                false
        );

        var response = queryService.getNode(nodeId);

        assertFalse(response.reconciliationRequired());

        assertTrue(response.schedulable());
    }


    @Test
    void shouldReportUnreconciledReadyNodeAsUnschedulable() {

        UUID nodeId = createNode(
                "unreconciled-worker",
                NodeStatus.READY,
                NOW,
                true
        );

        var response = queryService.getNode(nodeId);

        assertTrue(response.reconciliationRequired());

        assertFalse(response.schedulable());
    }


    @Test
    void shouldReportUnreachableNodeAsUnschedulable() {

        UUID nodeId = createNode(
                "unreachable-worker",
                NodeStatus.UNREACHABLE,
                NOW,
                false
        );

        var response = queryService.getNode(nodeId);

        assertFalse(response.schedulable());
    }


    // Transaction configuration

    @Test
    void shouldDeclareReadOnlyTransactions() {

        Transactional annotation =
                NodeQueryService.class.getAnnotation(
                        Transactional.class
                );

        assertNotNull(annotation);

        assertTrue(annotation.readOnly());

        UUID nodeId = createNode(
                "worker-read-only",
                NodeStatus.REGISTERING
        );

        var before = jdbcTemplate.queryForMap(
                "SELECT * FROM nodes WHERE id = ?",
                nodeId
        );

        queryService.getNode(nodeId);

        queryService.listNodes();

        var after = jdbcTemplate.queryForMap(
                "SELECT * FROM nodes WHERE id = ?",
                nodeId
        );

        assertEquals(before, after);
    }
}
