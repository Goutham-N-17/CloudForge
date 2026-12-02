
package com.cloudforge.controlplane.node.scheduler;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.config.HealthMonitorProperties;
import com.cloudforge.controlplane.config.NodeProperties;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.service.NodeHealthService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;

import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import java.util.List;
import java.util.UUID;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "cloudforge.node.health-monitor.enabled=false"
})
@ActiveProfiles("test")
@Import(NodeHealthMonitorIntegrationTest.ClockConfiguration.class)
class NodeHealthMonitorIntegrationTest {

    private static final Instant START_TIME = Instant.parse("2026-12-02T07:00:00Z");

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeHealthService healthService;

    @Autowired
    private NodeProperties nodeProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private MutableClock clock;

    private NodeHealthMonitor monitor;

    private TransactionTemplate transaction;

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        @Primary
        MutableClock monitoringTestClock() {

            return new MutableClock(
                    new AtomicReference<>(START_TIME),
                    ZoneOffset.UTC);
        }
    }

    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> current;

        private final ZoneId zone;

        MutableClock(
                AtomicReference<Instant> current,
                ZoneId zone) {

            this.current = current;

            this.zone = zone;
        }

        @Override
        public ZoneId getZone() {

            return zone;
        }

        @Override
        public Clock withZone(ZoneId newZone) {

            return new MutableClock(
                    current,
                    newZone);
        }

        @Override
        public Instant instant() {

            return current.get();
        }

        void reset() {

            current.set(START_TIME);
        }

        void advanceSeconds(long seconds) {

            current.updateAndGet(
                    value -> value.plusSeconds(seconds));
        }
    }

    @BeforeEach
    void setUp() {

        verifyTestDatabase();

        cleanDatabase();

        clock.reset();

        transaction = new TransactionTemplate(
                transactionManager);

        monitor = createMonitor(100, 10);
    }

    @AfterEach
    void tearDown() {

        verifyTestDatabase();

        cleanDatabase();
    }

    private void verifyTestDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class));
    }

    private void cleanDatabase() {

        jdbcTemplate.update("DELETE FROM node_metrics");

        jdbcTemplate.update("DELETE FROM node_credentials");

        jdbcTemplate.update("DELETE FROM enrollment_tokens");

        jdbcTemplate.update("DELETE FROM nodes");
    }

    private NodeHealthMonitor createMonitor(
            int batchSize,
            int maxBatches) {

        return new NodeHealthMonitor(
                nodeRepository,
                healthService,
                nodeProperties,
                new HealthMonitorProperties(
                        true,
                        5000,
                        batchSize,
                        maxBatches,
                        5000),
                clock);
    }

    private UUID createNode() {

        return nodeRepository.saveAndFlush(
                new Node(
                        "worker-" + UUID.randomUUID(),
                        "worker-host",
                        "linux",
                        "amd64",
                        null,
                        "0.1.0",
                        4000,
                        8192L,
                        100000L,
                        clock.instant()))
                .getId();
    }

    private Node loadNode(UUID nodeId) {

        return nodeRepository.findById(nodeId)
                .orElseThrow();
    }

    private void acceptHeartbeat(
            UUID nodeId,
            long sequence) {

        transaction.executeWithoutResult(tx -> {

            Node node = loadNode(nodeId);

            node.acceptHeartbeat(
                    1L,
                    sequence,
                    25.5,
                    2048L,
                    50000L,
                    0,
                    clock.instant());

            node.markReady(clock.instant());

            nodeRepository.flush();
        });
    }

    private UUID createReadyNode() {

        UUID nodeId = createNode();

        acceptHeartbeat(nodeId, 1L);

        return nodeId;
    }

    private void simulateReconciliation(UUID nodeId) {

        assertEquals(
                1,
                jdbcTemplate.update(
                        """
                                UPDATE nodes
                                SET reconciliation_required = false
                                WHERE id = ?
                                AND status = 'READY'
                                """,
                        nodeId));
    }

    @Test
    void shouldMarkSuspectAtExactThreshold() {

        UUID nodeId = createNode();

        clock.advanceSeconds(29);

        assertEquals(
                0,
                monitor.runOnce().candidates());

        clock.advanceSeconds(1);

        var result = monitor.runOnce();

        assertEquals(1, result.markedSuspect());

        Node node = loadNode(nodeId);

        assertEquals(
                NodeStatus.SUSPECT,
                node.getStatus());

        assertEquals(
                clock.instant(),
                node.getStatusChangedAt());

        assertNull(node.getLastHeartbeatAt());
    }

    @Test
    void shouldEscalateAtExactUnreachableThreshold() {

        UUID nodeId = createNode();

        clock.advanceSeconds(30);

        monitor.runOnce();

        clock.advanceSeconds(29);

        assertEquals(
                0,
                monitor.runOnce().candidates());

        clock.advanceSeconds(1);

        var result = monitor.runOnce();

        assertEquals(
                1,
                result.markedUnreachable());

        assertEquals(
                NodeStatus.UNREACHABLE,
                loadNode(nodeId).getStatus());
    }

    @Test
    void shouldMarkNodeDirectlyUnreachable() {

        UUID nodeId = createNode();

        clock.advanceSeconds(60);

        var result = monitor.runOnce();

        assertEquals(
                1,
                result.markedUnreachable());

        assertEquals(
                0,
                result.markedSuspect());

        assertEquals(
                NodeStatus.UNREACHABLE,
                loadNode(nodeId).getStatus());
    }

    @Test
    void shouldPreserveRecentlyCommunicatingNode() {

        UUID nodeId = createReadyNode();

        clock.advanceSeconds(25);

        acceptHeartbeat(nodeId, 2L);

        clock.advanceSeconds(10);

        var result = monitor.runOnce();

        assertEquals(0, result.candidates());

        assertEquals(
                NodeStatus.READY,
                loadNode(nodeId).getStatus());
    }

    @Test
    void shouldRequireReconciliationWhenNodeBecomesUnreachable() {

        UUID nodeId = createReadyNode();

        simulateReconciliation(nodeId);

        assertTrue(
                loadNode(nodeId).isSchedulable());

        clock.advanceSeconds(30);

        monitor.runOnce();

        Node suspect = loadNode(nodeId);

        assertEquals(
                NodeStatus.SUSPECT,
                suspect.getStatus());

        assertFalse(
                suspect.isReconciliationRequired());

        assertFalse(suspect.isSchedulable());

        clock.advanceSeconds(30);

        monitor.runOnce();

        Node unreachable = loadNode(nodeId);

        assertEquals(
                NodeStatus.UNREACHABLE,
                unreachable.getStatus());

        assertTrue(
                unreachable.isReconciliationRequired());

        assertFalse(
                unreachable.isSchedulable());

        assertEquals(
                START_TIME,
                unreachable.getLastHeartbeatAt());
    }

    @Test
    void shouldExcludeAdministrativeStates() {

        for (String status : List.of(
                "DRAINING",
                "DISABLED",
                "REMOVED")) {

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
                    status,
                    status,
                    nodeId);
        }

        clock.advanceSeconds(120);

        assertEquals(
                0,
                monitor.runOnce().candidates());

        assertEquals(
                3L,
                nodeRepository.count());
    }

    @Test
    void shouldNotModifyAlreadyUnreachableNode() {

        UUID nodeId = createNode();

        clock.advanceSeconds(60);

        monitor.runOnce();

        var before = jdbcTemplate.queryForMap(
                "SELECT * FROM nodes WHERE id = ?",
                nodeId);

        clock.advanceSeconds(60);

        assertEquals(
                0,
                monitor.runOnce().candidates());

        var after = jdbcTemplate.queryForMap(
                "SELECT * FROM nodes WHERE id = ?",
                nodeId);

        assertEquals(before, after);
    }

    @Test
    void shouldResumeProcessingAcrossMonitoringCycles() {

        monitor = createMonitor(2, 2);

        for (int i = 0; i < 7; i++) {

            createNode();
        }

        clock.advanceSeconds(60);

        var first = monitor.runOnce();

        assertEquals(4, first.candidates());

        assertEquals(
                4,
                first.markedUnreachable());

        assertTrue(first.batchLimitReached());

        var second = monitor.runOnce();

        assertEquals(3, second.candidates());

        assertEquals(
                3,
                second.markedUnreachable());

        assertFalse(second.batchLimitReached());

        assertEquals(
                7L,
                nodeRepository.countByStatus(
                        NodeStatus.UNREACHABLE));

        assertEquals(
                0,
                monitor.runOnce().candidates());
    }

    @Test
    void shouldIsolateFailedNodeTransaction() {

        UUID failedNodeId = createNode();

        UUID healthyCandidateId = createNode();

        clock.advanceSeconds(60);

        // Simulate a database state containing a timestamp
        // ahead of the current application clock.

        jdbcTemplate.update(
                """
                        UPDATE nodes
                        SET updated_at = ?
                        WHERE id = ?
                        """,
                java.sql.Timestamp.from(
                        clock.instant().plusSeconds(10)),
                failedNodeId);

        var before = jdbcTemplate.queryForMap(
                "SELECT * FROM nodes WHERE id = ?",
                failedNodeId);

        var result = monitor.runOnce();

        assertEquals(2, result.candidates());

        assertEquals(1, result.failures());

        assertEquals(
                1,
                result.markedUnreachable());

        assertEquals(
                NodeStatus.REGISTERING,
                loadNode(failedNodeId).getStatus());

        assertEquals(
                NodeStatus.UNREACHABLE,
                loadNode(healthyCandidateId).getStatus());

        assertEquals(
                before,
                jdbcTemplate.queryForMap(
                        "SELECT * FROM nodes WHERE id = ?",
                        failedNodeId));
    }

    @Test
    void shouldReevaluateOutdatedCandidateSelection() {

        UUID nodeId = createReadyNode();

        clock.advanceSeconds(35);

        var candidates = nodeRepository.findHealthCheckCandidateIds(
                clock.instant().minusSeconds(30),
                clock.instant().minusSeconds(60),
                null,
                PageRequest.of(0, 100));

        assertTrue(candidates.contains(nodeId));

        // A fresh heartbeat commits after candidate discovery.

        acceptHeartbeat(nodeId, 2L);

        assertEquals(
                NodeHealthService.EvaluationResult.UNCHANGED,
                healthService.evaluateNode(nodeId));

        Node node = loadNode(nodeId);

        assertEquals(
                NodeStatus.READY,
                node.getStatus());

        assertEquals(
                2L,
                node.getLastHeartbeatSequence());
    }

    @Test
    void shouldDisableAutomaticMonitorInOrdinaryTests() {

        assertTrue(
                applicationContext
                        .getBeansOfType(NodeHealthMonitor.class)
                        .isEmpty());
    }

    @Test
    void shouldRollbackFlushedLifecycleTransition() {

        UUID nodeId = createReadyNode();

        simulateReconciliation(nodeId);

        clock.advanceSeconds(60);

        var before = jdbcTemplate.queryForMap(
                "SELECT * FROM nodes WHERE id = ?",
                nodeId);

        assertThrows(
                IllegalStateException.class,
                () -> transaction.executeWithoutResult(tx -> {

                    Node node = loadNode(nodeId);

                    node.markUnreachable(clock.instant());

                    nodeRepository.flush();

                    assertEquals(
                            NodeStatus.UNREACHABLE,
                            node.getStatus());

                    assertTrue(
                            node.isReconciliationRequired());

                    assertEquals(
                            "UNREACHABLE",
                            jdbcTemplate.queryForObject(
                                    "SELECT status FROM nodes WHERE id = ?",
                                    String.class,
                                    nodeId));

                    throw new IllegalStateException(
                            "Simulated failure after lifecycle flush");
                }));

        var after = jdbcTemplate.queryForMap(
                "SELECT * FROM nodes WHERE id = ?",
                nodeId);

        assertEquals(before, after);

        Node recovered = loadNode(nodeId);

        assertEquals(
                NodeStatus.READY,
                recovered.getStatus());

        assertFalse(
                recovered.isReconciliationRequired());

        var result = monitor.runOnce();

        assertEquals(
                1,
                result.markedUnreachable());

        assertEquals(
                NodeStatus.UNREACHABLE,
                loadNode(nodeId).getStatus());
    }

}
