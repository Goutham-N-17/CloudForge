
package com.cloudforge.controlplane.node.scheduler;

import com.cloudforge.controlplane.config.MetricRetentionProperties;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.entity.NodeMetric;

import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.repository.NodeMetricRepository;

import com.cloudforge.controlplane.node.service.MetricRetentionService;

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

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.dao.DataAccessException;

import java.time.Clock;
import java.util.List;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "cloudforge.node.health-monitor.enabled=false",
        "cloudforge.node.metric-retention.enabled=false",
        "cloudforge.node.metric-retention.retention-days=7",
        "cloudforge.node.metric-retention.batch-size=3",
        "cloudforge.node.metric-retention.max-batches-per-run=2"
})
@ActiveProfiles("test")
@Import(MetricRetentionIntegrationTest.ClockConfiguration.class)
class MetricRetentionIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-02T07:00:00Z");

    private static final Instant CUTOFF = NOW.minus(7, ChronoUnit.DAYS);

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeMetricRepository metricRepository;

    @Autowired
    private MetricRetentionService retentionService;

    @Autowired
    private MetricRetentionProperties properties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationContext applicationContext;

    private MetricRetentionScheduler scheduler;

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        @Primary
        Clock retentionTestClock() {

            return Clock.fixed(
                    NOW,
                    ZoneOffset.UTC);
        }
    }

    @BeforeEach
    void setUp() {

        verifyTestDatabase();

        cleanDatabase();

        scheduler = new MetricRetentionScheduler(
                retentionService,
                properties);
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

        jdbcTemplate.update(
                "DELETE FROM node_metrics");

        jdbcTemplate.update(
                "DELETE FROM node_credentials");

        jdbcTemplate.update(
                "DELETE FROM enrollment_tokens");

        jdbcTemplate.update(
                "DELETE FROM nodes");
    }

    private Node createNode() {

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
                        NOW.minus(30, ChronoUnit.DAYS)));
    }

    private Long createMetric(
            Node node,
            long sequence,
            Instant sampledAt) {

        return metricRepository.saveAndFlush(
                new NodeMetric(
                        node,
                        1L,
                        sequence,
                        25.5,
                        2048L,
                        8192L,
                        50000L,
                        100000L,
                        0,
                        4000,
                        sampledAt,
                        sampledAt))
                .getId();
    }

    @Test
    void shouldDeleteOnlyMetricsStrictlyBeforeCutoff() {

        Node node = createNode();

        Long expired = createMetric(
                node,
                1L,
                CUTOFF.minus(
                        1,
                        ChronoUnit.MICROS));

        Long boundary = createMetric(
                node,
                2L,
                CUTOFF);

        Long recent = createMetric(
                node,
                3L,
                CUTOFF.plus(
                        1,
                        ChronoUnit.MICROS));

        var result = scheduler.runOnce();

        assertEquals(CUTOFF, result.cutoff());

        assertEquals(1L, result.deletedRows());

        assertFalse(result.failed());

        assertFalse(
                metricRepository.existsById(expired));

        assertTrue(
                metricRepository.existsById(boundary));

        assertTrue(
                metricRepository.existsById(recent));

        assertEquals(
                2L,
                metricRepository.count());
    }

    @Test
    void shouldDeleteExpiredMetricsAcrossMultipleNodes() {

        Node first = createNode();

        Node second = createNode();

        createMetric(
                first,
                1L,
                CUTOFF.minusSeconds(60));

        createMetric(
                second,
                1L,
                CUTOFF.minusSeconds(120));

        Long firstRecent = createMetric(
                first,
                2L,
                NOW.minusSeconds(60));

        Long secondRecent = createMetric(
                second,
                2L,
                NOW.minusSeconds(120));

        var result = scheduler.runOnce();

        assertEquals(2L, result.deletedRows());

        assertFalse(result.failed());

        assertEquals(
                2L,
                metricRepository.count());

        assertTrue(
                metricRepository.existsById(
                        firstRecent));

        assertTrue(
                metricRepository.existsById(
                        secondRecent));

        assertEquals(
                2L,
                nodeRepository.count());
    }

    @Test
    void shouldDeleteOldestMetricsFirst() {

        Node node = createNode();

        Long newestExpired = createMetric(
                node,
                4L,
                CUTOFF.minusSeconds(10));

        Long oldest = createMetric(
                node,
                1L,
                CUTOFF.minusSeconds(40));

        Long secondOldest = createMetric(
                node,
                2L,
                CUTOFF.minusSeconds(30));

        Long thirdOldest = createMetric(
                node,
                3L,
                CUTOFF.minusSeconds(20));

        int deleted = retentionService.deleteExpiredBatch(
                CUTOFF);

        assertEquals(3, deleted);

        assertFalse(
                metricRepository.existsById(oldest));

        assertFalse(
                metricRepository.existsById(
                        secondOldest));

        assertFalse(
                metricRepository.existsById(
                        thirdOldest));

        assertTrue(
                metricRepository.existsById(
                        newestExpired));
    }

    @Test
    void shouldRespectBatchLimitAndContinueNextCycle() {

        Node node = createNode();

        for (long sequence = 1; sequence <= 8; sequence++) {

            createMetric(
                    node,
                    sequence,
                    CUTOFF.minusSeconds(
                            100 - sequence));
        }

        Long recent = createMetric(
                node,
                9L,
                NOW.minusSeconds(60));

        var first = scheduler.runOnce();

        assertEquals(2, first.batches());

        assertEquals(6L, first.deletedRows());

        assertTrue(first.batchLimitReached());

        assertFalse(first.failed());

        assertEquals(
                3L,
                metricRepository.count());

        var second = scheduler.runOnce();

        assertEquals(1, second.batches());

        assertEquals(2L, second.deletedRows());

        assertFalse(second.batchLimitReached());

        assertFalse(second.failed());

        assertEquals(
                1L,
                metricRepository.count());

        assertTrue(
                metricRepository.existsById(recent));
    }

    @Test
    void shouldPreserveCurrentNodeTelemetry() {

        Node node = createNode();

        node.acceptHeartbeat(
                1L,
                10L,
                42.5,
                4096L,
                65000L,
                2,
                NOW.minusSeconds(10));

        node.markReady(
                NOW.minusSeconds(10));

        node = nodeRepository.saveAndFlush(node);

        createMetric(
                node,
                1L,
                CUTOFF.minusSeconds(60));

        UUID nodeId = node.getId();

        var before = jdbcTemplate.queryForMap(
                "SELECT * FROM nodes WHERE id = ?",
                nodeId);

        var result = scheduler.runOnce();

        assertEquals(1L, result.deletedRows());

        var after = jdbcTemplate.queryForMap(
                "SELECT * FROM nodes WHERE id = ?",
                nodeId);

        assertEquals(before, after);

        assertEquals(
                0L,
                metricRepository.count());
    }

    @Test
    void shouldRejectUnsafeCutoffWithoutDeletingMetrics() {

        Node node = createNode();

        createMetric(
                node,
                1L,
                CUTOFF.minusSeconds(60));

        createMetric(
                node,
                2L,
                CUTOFF.plusSeconds(60));

        assertThrows(
                IllegalArgumentException.class,

                () -> retentionService.deleteExpiredBatch(
                        NOW));

        assertEquals(
                2L,
                metricRepository.count());
    }

    @Test
    void shouldBeIdempotentAfterCleanupCompletes() {

        Node node = createNode();

        createMetric(
                node,
                1L,
                CUTOFF.minusSeconds(60));

        Long recent = createMetric(
                node,
                2L,
                NOW.minusSeconds(60));

        var first = scheduler.runOnce();

        assertEquals(1L, first.deletedRows());

        var second = scheduler.runOnce();

        assertEquals(0L, second.deletedRows());

        assertFalse(second.failed());

        assertEquals(
                1L,
                metricRepository.count());

        assertTrue(
                metricRepository.existsById(recent));
    }

    @Test
    void shouldDisableAutomaticRetentionInTests() {

        assertTrue(
                applicationContext
                        .getBeansOfType(
                                MetricRetentionScheduler.class)
                        .isEmpty());

        assertFalse(properties.enabled());
    }

    @Test
    void shouldPreserveCommittedBatchesWhenLaterBatchFails() {

        Node node = createNode();

        for (long sequence = 1; sequence <= 7; sequence++) {

            createMetric(
                    node,
                    sequence,
                    CUTOFF.minusSeconds(100 - sequence));
        }

        Long recentMetricId = createMetric(
                node,
                8L,
                NOW.minusSeconds(60));

        assertEquals(8L, metricRepository.count());

        try {

            jdbcTemplate.execute("""
                    CREATE FUNCTION test_retention_batch_failure()
                    RETURNS trigger
                    LANGUAGE plpgsql
                    AS $$
                    BEGIN
                        IF OLD.heartbeat_sequence = 5 THEN
                            RAISE EXCEPTION
                                'Simulated metric retention failure';
                        END IF;

                        RETURN OLD;
                    END;
                    $$
                    """);

            jdbcTemplate.execute("""
                    CREATE TRIGGER test_retention_batch_failure_trigger
                    BEFORE DELETE ON node_metrics
                    FOR EACH ROW
                    EXECUTE FUNCTION test_retention_batch_failure()
                    """);

            var result = scheduler.runOnce();

            assertTrue(result.failed());

            assertEquals(1, result.batches());

            assertEquals(3L, result.deletedRows());

            assertEquals(5L, metricRepository.count());

            List<Long> remainingSequences = jdbcTemplate.queryForList(
                    """
                            SELECT heartbeat_sequence
                            FROM node_metrics
                            ORDER BY heartbeat_sequence
                            """,
                    Long.class);

            assertEquals(
                    List.of(4L, 5L, 6L, 7L, 8L),
                    remainingSequences);

            assertTrue(
                    metricRepository.existsById(recentMetricId));

        } finally {

            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    test_retention_batch_failure_trigger
                    ON node_metrics
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS
                    test_retention_batch_failure()
                    """);
        }

        var retry = scheduler.runOnce();

        assertFalse(retry.failed());

        assertEquals(4L, retry.deletedRows());

        assertEquals(1L, metricRepository.count());

        assertTrue(
                metricRepository.existsById(recentMetricId));
    }

}
