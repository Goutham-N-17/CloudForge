package com.cloudforge.controlplane.node.repository;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.entity.NodeMetric;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class NodeMetricRepositoryTest {

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeMetricRepository metricRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ========================================================
    // A. Deterministic test configuration
    // ========================================================

    private static final Instant TEST_TIME =
            Instant.parse("2026-11-28T10:00:00Z");

    private Node node;

    @BeforeEach
    void setUp() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertThat(database)
                .isEqualTo("cloudforge_test");

        node = createNode();
    }

    // ========================================================
    // B. Test data helpers
    // ========================================================

    private Node createNode() {

        return nodeRepository.saveAndFlush(
                new Node(
                        "metric-node-" + UUID.randomUUID(),
                        "test-host",
                        "linux",
                        "amd64",
                        "Ubuntu 24.04",
                        "0.1.0",
                        4000,
                        8192L,
                        102400L,
                        TEST_TIME
                )
        );
    }

    private NodeMetric createMetric(
            long sequence,
            Instant sampledAt
    ) {

        return new NodeMetric(
                node,
                1L,
                sequence,
                42.5,
                4096L,
                8192L,
                25600L,
                102400L,
                3,
                4000,
                sampledAt,
                sampledAt.plusSeconds(1)
        );
    }

    private NodeMetric saveMetric(
            long sequence,
            Instant sampledAt
    ) {

        return metricRepository.saveAndFlush(
                createMetric(sequence, sampledAt)
        );
    }

    private NodeMetric persistAndReload(
            NodeMetric metric
    ) {

        NodeMetric saved =
                metricRepository.saveAndFlush(metric);

        Long metricId = saved.getId();

        entityManager.clear();

        return metricRepository
                .findById(metricId)
                .orElseThrow();
    }

    // ========================================================
    // C. Entity persistence tests
    // ========================================================

    @Test
    void shouldGenerateMetricIdentity() {

        NodeMetric metric = createMetric(
                1L,
                TEST_TIME
        );

        assertThat(metric.getId()).isNull();

        NodeMetric saved = persistAndReload(metric);

        assertThat(saved.getId())
                .isNotNull()
                .isPositive();
    }

    @Test
    void shouldPersistNodeRelationship() {

        UUID nodeId = node.getId();

        NodeMetric saved = persistAndReload(
                createMetric(1L, TEST_TIME)
        );

        assertThat(saved.getNode().getId())
                .isEqualTo(nodeId);

        assertThat(saved.getNode().getNodeName())
                .isEqualTo(node.getNodeName());
    }

    @Test
    void shouldPersistHeartbeatIdentity() {

        NodeMetric saved = persistAndReload(
                createMetric(25L, TEST_TIME)
        );

        assertThat(saved.getRegistrationEpoch())
                .isEqualTo(1L);

        assertThat(saved.getHeartbeatSequence())
                .isEqualTo(25L);
    }

    @Test
    void shouldPersistResourceMeasurements() {

        NodeMetric saved = persistAndReload(
                createMetric(1L, TEST_TIME)
        );

        assertThat(saved.getCpuUsagePercent())
                .isEqualTo(42.5);

        assertThat(saved.getMemoryUsedMib())
                .isEqualTo(4096L);

        assertThat(saved.getMemoryCapacityMib())
                .isEqualTo(8192L);

        assertThat(saved.getDiskFreeMib())
                .isEqualTo(25600L);

        assertThat(saved.getDiskCapacityMib())
                .isEqualTo(102400L);

        assertThat(saved.getRunningWorkloads())
                .isEqualTo(3);

        assertThat(saved.getCpuCapacityMillicores())
                .isEqualTo(4000);
    }

    @Test
    void shouldPreserveUnknownDiskMeasurements() {

        NodeMetric metric = new NodeMetric(
                node,
                1L,
                1L,
                10.0,
                1024L,
                8192L,
                null,
                null,
                0,
                4000,
                TEST_TIME,
                TEST_TIME.plusSeconds(1)
        );

        NodeMetric saved = persistAndReload(metric);

        assertThat(saved.getDiskFreeMib())
                .isNull();

        assertThat(saved.getDiskCapacityMib())
                .isNull();

        assertThat(saved.getDiskUsagePercent())
                .isNull();
    }

    @Test
    void shouldPersistMetricTimestamps() {

        NodeMetric saved = persistAndReload(
                createMetric(1L, TEST_TIME)
        );

        assertThat(saved.getSampledAt())
                .isEqualTo(TEST_TIME);

        assertThat(saved.getCreatedAt())
                .isEqualTo(TEST_TIME.plusSeconds(1));
    }

    // ========================================================
    // D. Resource utilization calculations
    // ========================================================

    @Test
    void shouldCalculateMemoryUsagePercentage() {

        NodeMetric metric = createMetric(
                1L,
                TEST_TIME
        );

        assertThat(metric.getMemoryUsagePercent())
                .isEqualTo(50.0);
    }

    @Test
    void shouldCalculateDiskUsagePercentage() {

        NodeMetric metric = createMetric(
                1L,
                TEST_TIME
        );

        assertThat(metric.getDiskUsagePercent())
                .isEqualTo(75.0);
    }

    // ========================================================
    // E. Historical metric queries
    // ========================================================

    @Test
    void shouldRetrieveLatestMetricSample() {

        saveMetric(1L, TEST_TIME);

        saveMetric(
                2L,
                TEST_TIME.plusSeconds(60)
        );

        NodeMetric latest = saveMetric(
                3L,
                TEST_TIME.plusSeconds(120)
        );

        entityManager.clear();

        NodeMetric found = metricRepository
                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                        node.getId()
                )
                .orElseThrow();

        assertThat(found.getId())
                .isEqualTo(latest.getId());

        assertThat(found.getHeartbeatSequence())
                .isEqualTo(3L);
    }

    @Test
    void shouldRetrievePaginatedMetricHistory() {

        saveMetric(1L, TEST_TIME);

        saveMetric(
                2L,
                TEST_TIME.plusSeconds(60)
        );

        saveMetric(
                3L,
                TEST_TIME.plusSeconds(120)
        );

        Slice<NodeMetric> firstSlice =
                metricRepository
                        .findByNode_IdOrderBySampledAtDescIdDesc(
                                node.getId(),
                                PageRequest.of(0, 2)
                        );

        assertThat(firstSlice.getContent())
                .hasSize(2);

        assertThat(firstSlice.getContent())
                .extracting(NodeMetric::getHeartbeatSequence)
                .containsExactly(3L, 2L);

        assertThat(firstSlice.hasNext())
                .isTrue();

        Slice<NodeMetric> secondSlice =
                metricRepository
                        .findByNode_IdOrderBySampledAtDescIdDesc(
                                node.getId(),
                                firstSlice.nextPageable()
                        );

        assertThat(secondSlice.getContent())
                .extracting(NodeMetric::getHeartbeatSequence)
                .containsExactly(1L);

        assertThat(secondSlice.hasNext())
                .isFalse();
    }

    @Test
    void shouldRetrieveMetricsWithinHalfOpenTimeRange() {

        saveMetric(1L, TEST_TIME);

        saveMetric(
                2L,
                TEST_TIME.plusSeconds(60)
        );

        saveMetric(
                3L,
                TEST_TIME.plusSeconds(120)
        );

        Slice<NodeMetric> result =
                metricRepository.findMetricsInTimeRange(
                        node.getId(),
                        TEST_TIME,
                        TEST_TIME.plusSeconds(120),
                        PageRequest.of(0, 10)
                );

        assertThat(result.getContent())
                .extracting(NodeMetric::getHeartbeatSequence)
                .containsExactly(1L, 2L);

        assertThat(result.hasNext())
                .isFalse();
    }

    // ========================================================
    // F. Heartbeat sample lookup
    // ========================================================

    @Test
    void shouldIdentifyMetricByHeartbeatIdentity() {

        NodeMetric saved = saveMetric(
                100L,
                TEST_TIME
        );

        UUID nodeId = node.getId();

        assertThat(
                metricRepository
                        .existsByNode_IdAndRegistrationEpochAndHeartbeatSequence(
                                nodeId,
                                1L,
                                100L
                        )
        ).isTrue();

        assertThat(
                metricRepository
                        .existsByNode_IdAndRegistrationEpochAndHeartbeatSequence(
                                nodeId,
                                1L,
                                101L
                        )
        ).isFalse();

        NodeMetric found = metricRepository
                .findByNode_IdAndRegistrationEpochAndHeartbeatSequence(
                        nodeId,
                        1L,
                        100L
                )
                .orElseThrow();

        assertThat(found.getId())
                .isEqualTo(saved.getId());

        assertThat(
                metricRepository
                        .findByNode_IdAndRegistrationEpochAndHeartbeatSequence(
                                nodeId,
                                2L,
                                100L
                        )
        ).isEmpty();
    }

    // ========================================================
    // G. Metric counting queries
    // ========================================================

    @Test
    void shouldCountMetricsForSpecificNode() {

        saveMetric(1L, TEST_TIME);

        saveMetric(
                2L,
                TEST_TIME.plusSeconds(60)
        );

        Node otherNode = createNode();

        assertThat(
                metricRepository.countByNode_Id(
                        node.getId()
                )
        ).isEqualTo(2L);

        assertThat(
                metricRepository.countByNode_Id(
                        otherNode.getId()
                )
        ).isZero();
    }

    @Test
    void shouldCountExpiredMetrics() {

        long initialCount =
                metricRepository.countBySampledAtBefore(
                        TEST_TIME
                );

        saveMetric(
                1L,
                TEST_TIME.minusSeconds(120)
        );

        saveMetric(
                2L,
                TEST_TIME.minusSeconds(60)
        );

        saveMetric(3L, TEST_TIME);

        assertThat(
                metricRepository.countBySampledAtBefore(
                        TEST_TIME
                )
        ).isEqualTo(initialCount + 2);
    }

    // ========================================================
    // H. Batched retention cleanup
    // ========================================================

    @Test
    void shouldDeleteExpiredMetricsInBoundedBatches() {

        assertThat(metricRepository.count())
                .as("Retention test requires an empty metrics table")
                .isZero();

        NodeMetric oldest = saveMetric(
                1L,
                TEST_TIME.minusSeconds(180)
        );

        NodeMetric secondOldest = saveMetric(
                2L,
                TEST_TIME.minusSeconds(120)
        );

        NodeMetric thirdOldest = saveMetric(
                3L,
                TEST_TIME.minusSeconds(60)
        );

        NodeMetric retained = saveMetric(
                4L,
                TEST_TIME
        );

        Long oldestId = oldest.getId();
        Long secondOldestId = secondOldest.getId();
        Long thirdOldestId = thirdOldest.getId();
        Long retainedId = retained.getId();

        int firstBatch =
                metricRepository.deleteExpiredMetricsBatch(
                        TEST_TIME,
                        2
                );

        entityManager.clear();

        assertThat(firstBatch)
                .isEqualTo(2);

        assertThat(metricRepository.findById(oldestId))
                .isEmpty();

        assertThat(metricRepository.findById(secondOldestId))
                .isEmpty();

        assertThat(metricRepository.findById(thirdOldestId))
                .isPresent();

        assertThat(metricRepository.findById(retainedId))
                .isPresent();

        int secondBatch =
                metricRepository.deleteExpiredMetricsBatch(
                        TEST_TIME,
                        2
                );

        entityManager.clear();

        assertThat(secondBatch)
                .isEqualTo(1);

        assertThat(metricRepository.findById(thirdOldestId))
                .isEmpty();

        assertThat(metricRepository.findById(retainedId))
                .isPresent();

        int finalBatch =
                metricRepository.deleteExpiredMetricsBatch(
                        TEST_TIME,
                        2
                );

        assertThat(finalBatch)
                .isZero();
    }
}