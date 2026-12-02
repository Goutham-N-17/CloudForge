
package com.cloudforge.controlplane.node.entity;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.exception.NodeLifecycleException;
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

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

import java.util.Map;
import java.util.UUID;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;


@SpringBootTest
@ActiveProfiles("test")
class NodeLifecyclePersistenceTest {

    private static final Instant START_TIME =
            Instant.parse("2026-12-02T06:00:00Z");

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;


    @BeforeEach
    void setUp() {

        cleanDatabase();

        transaction = new TransactionTemplate(
                transactionManager
        );
    }


    @AfterEach
    void tearDown() {

        cleanDatabase();
    }


    private void cleanDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Refusing to clean a non-test database"
        );

        jdbcTemplate.update("DELETE FROM node_metrics");

        jdbcTemplate.update("DELETE FROM node_credentials");

        jdbcTemplate.update("DELETE FROM enrollment_tokens");

        jdbcTemplate.update("DELETE FROM nodes");
    }


    private Instant time(long seconds) {

        return START_TIME.plusSeconds(seconds);
    }


    private UUID createNode() {

        Node node = new Node(
                "lifecycle-worker",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                8192L,
                100000L,
                START_TIME
        );

        return nodeRepository.saveAndFlush(node)
                .getId();
    }


    private Node loadNode(UUID nodeId) {

        return nodeRepository.findById(nodeId)
                .orElseThrow();
    }


    private void mutate(
            UUID nodeId,
            Consumer<Node> operation
    ) {

        transaction.executeWithoutResult(tx -> {

            Node node = loadNode(nodeId);

            operation.accept(node);

            nodeRepository.flush();
        });
    }


    private void heartbeat(
            Node node,
            long sequence,
            long seconds
    ) {

        node.acceptHeartbeat(
                1L,
                sequence,
                25.5,
                2048L,
                50000L,
                0,
                time(seconds)
        );
    }


    private UUID createReadyNode() {

        UUID nodeId = createNode();

        mutate(nodeId, node -> {

            heartbeat(node, 1L, 10);

            node.markReady(time(10));
        });

        return nodeId;
    }


    private void simulateCompletedReconciliation(
            UUID nodeId
    ) {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                        UPDATE nodes
                        SET reconciliation_required = false
                        WHERE id = ?
                        AND status = 'READY'
                        """,
                        nodeId
                )
        );
    }


    private Map<String, Object> snapshot(
            UUID nodeId
    ) {

        return jdbcTemplate.queryForMap(
                """
                SELECT *
                FROM nodes
                WHERE id = ?
                """,
                nodeId
        );
    }


    private long version(UUID nodeId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT version
                FROM nodes
                WHERE id = ?
                """,
                Long.class,
                nodeId
        );
    }


    private void assertState(
            UUID nodeId,
            NodeStatus expectedStatus,
            long transitionSeconds,
            boolean reconciliationRequired
    ) {

        Node node = loadNode(nodeId);

        assertEquals(
                expectedStatus,
                node.getStatus()
        );

        assertEquals(
                time(transitionSeconds),
                node.getStatusChangedAt()
        );

        assertEquals(
                reconciliationRequired,
                node.isReconciliationRequired()
        );

        assertEquals(
                expectedStatus.name(),
                jdbcTemplate.queryForObject(
                        """
                        SELECT status
                        FROM nodes
                        WHERE id = ?
                        """,
                        String.class,
                        nodeId
                )
        );
    }


    @Test
    void shouldPersistReadyTransition() {

        UUID nodeId = createReadyNode();

        assertState(
                nodeId,
                NodeStatus.READY,
                10,
                true
        );

        Node node = loadNode(nodeId);

        assertEquals(
                time(10),
                node.getLastHeartbeatAt()
        );

        assertEquals(
                time(10),
                node.getUpdatedAt()
        );

        assertEquals(
                1L,
                node.getLastHeartbeatSequence()
        );

        assertFalse(node.isSchedulable());
    }


    @Test
    void shouldPersistSuspectWithoutHeartbeat() {

        UUID nodeId = createNode();

        mutate(
                nodeId,
                node -> node.markSuspect(time(30))
        );

        assertState(
                nodeId,
                NodeStatus.SUSPECT,
                30,
                true
        );

        Node node = loadNode(nodeId);

        assertNull(node.getLastHeartbeatAt());

        assertEquals(
                0L,
                node.getLastHeartbeatSequence()
        );
    }


    @Test
    void shouldPersistUnreachableWithoutHeartbeat() {

        UUID nodeId = createNode();

        mutate(
                nodeId,
                node -> node.markUnreachable(time(60))
        );

        assertState(
                nodeId,
                NodeStatus.UNREACHABLE,
                60,
                true
        );

        assertNull(
                loadNode(nodeId).getLastHeartbeatAt()
        );
    }


    @Test
    void shouldPersistReadyToSuspect() {

        UUID nodeId = createReadyNode();

        simulateCompletedReconciliation(nodeId);

        mutate(
                nodeId,
                node -> node.markSuspect(time(40))
        );

        assertState(
                nodeId,
                NodeStatus.SUSPECT,
                40,
                false
        );

        Node node = loadNode(nodeId);

        assertEquals(
                time(10),
                node.getLastHeartbeatAt()
        );

        assertFalse(node.isSchedulable());
    }


    @Test
    void shouldPersistDirectUnreachableTransition() {

        UUID nodeId = createReadyNode();

        simulateCompletedReconciliation(nodeId);

        mutate(
                nodeId,
                node -> node.markUnreachable(time(70))
        );

        assertState(
                nodeId,
                NodeStatus.UNREACHABLE,
                70,
                true
        );

        assertFalse(
                loadNode(nodeId).isSchedulable()
        );
    }


    @Test
    void shouldPersistSuspectToUnreachable() {

        UUID nodeId = createReadyNode();

        mutate(
                nodeId,
                node -> node.markSuspect(time(40))
        );

        mutate(
                nodeId,
                node -> node.markUnreachable(time(70))
        );

        assertState(
                nodeId,
                NodeStatus.UNREACHABLE,
                70,
                true
        );

        assertEquals(
                time(10),
                loadNode(nodeId).getLastHeartbeatAt()
        );
    }


    @Test
    void shouldPersistSuspectRecovery() {

        UUID nodeId = createReadyNode();

        simulateCompletedReconciliation(nodeId);

        mutate(
                nodeId,
                node -> node.markSuspect(time(40))
        );

        mutate(nodeId, node -> {

            heartbeat(node, 2L, 41);

            node.markReady(time(41));
        });

        assertState(
                nodeId,
                NodeStatus.READY,
                41,
                false
        );

        assertTrue(
                loadNode(nodeId).isSchedulable()
        );
    }


    @Test
    void shouldPersistUnreachableRecoveryRequirement() {

        UUID nodeId = createReadyNode();

        simulateCompletedReconciliation(nodeId);

        mutate(
                nodeId,
                node -> node.markUnreachable(time(70))
        );

        mutate(nodeId, node -> {

            heartbeat(node, 2L, 80);

            node.markReady(time(80));
        });

        assertState(
                nodeId,
                NodeStatus.READY,
                80,
                true
        );

        Node node = loadNode(nodeId);

        assertFalse(node.isSchedulable());

        assertEquals(
                2L,
                node.getLastHeartbeatSequence()
        );

        assertEquals(
                time(80),
                node.getLastHeartbeatAt()
        );
    }


    @Test
    void shouldNotUpdateDatabaseForRepeatedTransition() {

        UUID nodeId = createNode();

        mutate(
                nodeId,
                node -> node.markSuspect(time(30))
        );

        var before = snapshot(nodeId);

        mutate(nodeId, node -> {

            assertFalse(
                    node.markSuspect(time(35))
            );
        });

        assertEquals(
                before,
                snapshot(nodeId)
        );
    }


    @Test
    void shouldIncrementVersionOnLifecycleTransition() {

        UUID nodeId = createReadyNode();

        long previousVersion = version(nodeId);

        mutate(
                nodeId,
                node -> node.markSuspect(time(40))
        );

        assertEquals(
                previousVersion + 1,
                version(nodeId)
        );
    }


    @Test
    void shouldRollbackFlushedLifecycleTransition() {

        UUID nodeId = createReadyNode();

        simulateCompletedReconciliation(nodeId);

        var before = snapshot(nodeId);

        transaction.executeWithoutResult(tx -> {

            Node node = loadNode(nodeId);

            assertTrue(
                    node.markUnreachable(time(70))
            );

            nodeRepository.flush();

            assertEquals(
                    "UNREACHABLE",
                    jdbcTemplate.queryForObject(
                            """
                            SELECT status
                            FROM nodes
                            WHERE id = ?
                            """,
                            String.class,
                            nodeId
                    )
            );

            tx.setRollbackOnly();
        });

        assertEquals(
                before,
                snapshot(nodeId)
        );

        assertTrue(
                loadNode(nodeId).isSchedulable()
        );
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "DRAINING",
                    "DISABLED",
                    "REMOVED"
            }
    )
    void shouldPreserveAdministrativeState(
            NodeStatus status
    ) {

        UUID nodeId = createNode();

        jdbcTemplate.update(
                """
                UPDATE nodes
                SET status = ?,
                    removed_at = CASE
                        WHEN ? = 'REMOVED'
                        THEN created_at
                        ELSE NULL
                    END
                WHERE id = ?
                """,
                status.name(),
                status.name(),
                nodeId
        );

        var before = snapshot(nodeId);

        NodeLifecycleException exception =
                assertThrows(
                        NodeLifecycleException.class,
                        () -> mutate(
                                nodeId,
                                node -> node.markUnreachable(
                                        time(60)
                                )
                        )
                );

        assertEquals(
                NodeLifecycleException.Reason.INVALID_TRANSITION,
                exception.getReason()
        );

        assertEquals(
                before,
                snapshot(nodeId)
        );
    }
}
