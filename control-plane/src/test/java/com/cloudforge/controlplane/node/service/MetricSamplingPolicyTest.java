
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.config.NodeProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.entity.NodeMetric;
import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class MetricSamplingPolicyTest {

    private static final Instant SAMPLE_TIME =
            Instant.parse("2026-12-01T10:00:00Z");

    private MetricSamplingPolicy policy;

    @BeforeEach
    void setUp() {
        policy = new MetricSamplingPolicy(
                new NodeProperties(10, 30, 60, 60)
        );
    }

    private NodeMetric createMetric(long epoch) {

        Node node = new Node(
                "worker-01",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                8192L,
                100000L,
                SAMPLE_TIME.minusSeconds(10)
        );

        return new NodeMetric(
                node,
                epoch,
                1L,
                25.0,
                2048L,
                8192L,
                50000L,
                100000L,
                3,
                4000,
                SAMPLE_TIME,
                SAMPLE_TIME
        );
    }

    @Test
    void shouldSampleFirstHeartbeat() {

        assertTrue(
                policy.shouldSample(
                        1L,
                        SAMPLE_TIME,
                        Optional.empty()
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 10, 30, 59})
    void shouldSkipSampleBeforeInterval(long elapsed) {

        assertFalse(
                policy.shouldSample(
                        1L,
                        SAMPLE_TIME.plusSeconds(elapsed),
                        Optional.of(createMetric(1L))
                )
        );
    }

    @Test
    void shouldSkipSampleJustBeforeBoundary() {

        assertFalse(
                policy.shouldSample(
                        1L,
                        SAMPLE_TIME.plusSeconds(60).minusNanos(1000),
                        Optional.of(createMetric(1L))
                )
        );
    }

    @Test
    void shouldSampleExactlyAtBoundary() {

        assertTrue(
                policy.shouldSample(
                        1L,
                        SAMPLE_TIME.plusSeconds(60),
                        Optional.of(createMetric(1L))
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {61, 120, 3600})
    void shouldSampleAfterInterval(long elapsed) {

        assertTrue(
                policy.shouldSample(
                        1L,
                        SAMPLE_TIME.plusSeconds(elapsed),
                        Optional.of(createMetric(1L))
                )
        );
    }

    @Test
    void shouldSampleImmediatelyForNewEpoch() {

        assertTrue(
                policy.shouldSample(
                        2L,
                        SAMPLE_TIME.plusSeconds(1),
                        Optional.of(createMetric(1L))
                )
        );
    }

    @Test
    void shouldSampleNewEpochAtEqualTimestamp() {

        assertTrue(
                policy.shouldSample(
                        2L,
                        SAMPLE_TIME,
                        Optional.of(createMetric(1L))
                )
        );
    }

    @Test
    void shouldRejectFutureStoredEpoch() {

        assertThrows(
                IllegalStateException.class,
                () -> policy.shouldSample(
                        1L,
                        SAMPLE_TIME.plusSeconds(60),
                        Optional.of(createMetric(2L))
                )
        );
    }

    @Test
    void shouldRejectTimestampBeforePreviousSample() {

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> policy.shouldSample(
                        1L,
                        SAMPLE_TIME.minusSeconds(1),
                        Optional.of(createMetric(1L))
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason.INVALID_TIMESTAMP,
                exception.getReason()
        );
    }

    @Test
    void shouldRejectBackwardTimestampEvenForNewEpoch() {

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> policy.shouldSample(
                        2L,
                        SAMPLE_TIME.minusSeconds(1),
                        Optional.of(createMetric(1L))
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason.INVALID_TIMESTAMP,
                exception.getReason()
        );
    }

    @Test
    void shouldRejectMissingTimestamp() {

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> policy.shouldSample(
                        1L,
                        null,
                        Optional.empty()
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason.INVALID_TIMESTAMP,
                exception.getReason()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void shouldRejectInvalidEpoch(long epoch) {

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> policy.shouldSample(
                        epoch,
                        SAMPLE_TIME,
                        Optional.empty()
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason.INVALID_REQUEST,
                exception.getReason()
        );
    }

    @Test
    void shouldRejectNullOptional() {

        assertThrows(
                NullPointerException.class,
                () -> policy.shouldSample(
                        1L,
                        SAMPLE_TIME,
                        null
                )
        );
    }

    @Test
    void shouldRespectCustomSamplingInterval() {

        MetricSamplingPolicy customPolicy =
                new MetricSamplingPolicy(
                        new NodeProperties(10, 30, 60, 120)
                );

        Optional<NodeMetric> previous =
                Optional.of(createMetric(1L));

        assertFalse(
                customPolicy.shouldSample(
                        1L,
                        SAMPLE_TIME.plusSeconds(60),
                        previous
                )
        );

        assertTrue(
                customPolicy.shouldSample(
                        1L,
                        SAMPLE_TIME.plusSeconds(120),
                        previous
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void shouldRejectInvalidSamplingInterval(int interval) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MetricSamplingPolicy(
                        new NodeProperties(10, 30, 60, interval)
                )
        );
    }

    @Test
    void shouldRejectMissingConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> new MetricSamplingPolicy(null)
        );
    }
}
