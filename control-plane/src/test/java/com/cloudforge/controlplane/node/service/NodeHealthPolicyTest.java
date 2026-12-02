
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.config.NodeProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.exception.NodeLifecycleException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class NodeHealthPolicyTest {

    private static final Instant START_TIME = Instant.parse("2026-12-02T06:00:00Z");

    private NodeHealthPolicy policy;

    private Node node;

    @BeforeEach
    void setUp() {

        policy = new NodeHealthPolicy(
                new NodeProperties(
                        10,
                        30,
                        60,
                        60));

        node = new Node(
                "health-worker",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                8192L,
                100000L,
                START_TIME);
    }

    private Instant time(long seconds) {

        return START_TIME.plusSeconds(seconds);
    }

    private void heartbeat(
            long sequence,
            long seconds) {

        node.acceptHeartbeat(
                1L,
                sequence,
                25.5,
                2048L,
                50000L,
                0,
                time(seconds));
    }

    private void makeReady() {

        heartbeat(1L, 10);

        node.markReady(time(10));
    }

    private void setStatus(NodeStatus status) {

        ReflectionTestUtils.setField(
                node,
                "status",
                status);
    }

    // Exact timeout boundaries

    @ParameterizedTest
    @CsvSource({
            "0,REGISTERING",
            "29999999,REGISTERING",
            "30000000,SUSPECT",
            "30000001,SUSPECT",
            "59999999,SUSPECT",
            "60000000,UNREACHABLE"
    })
    void shouldEvaluateRegisteringNode(
            long elapsedMicros,
            NodeStatus expected) {

        Instant now = START_TIME.plusNanos(
                elapsedMicros * 1000);

        assertEquals(
                expected,
                policy.evaluateTimeout(node, now));
    }

    @ParameterizedTest
    @CsvSource({
            "0,READY",
            "29999999,READY",
            "30000000,SUSPECT",
            "30000001,SUSPECT",
            "59999999,SUSPECT",
            "60000000,UNREACHABLE"
    })
    void shouldEvaluateReadyNode(
            long elapsedMicros,
            NodeStatus expected) {

        makeReady();

        Instant now = time(10).plusNanos(
                elapsedMicros * 1000);

        assertEquals(
                expected,
                policy.evaluateTimeout(node, now));
    }

    @ParameterizedTest
    @CsvSource({
            "30,SUSPECT",
            "31,SUSPECT",
            "59,SUSPECT",
            "60,UNREACHABLE",
            "61,UNREACHABLE",
            "120,UNREACHABLE"
    })
    void shouldEvaluateSuspectNode(
            long elapsedSeconds,
            NodeStatus expected) {

        makeReady();

        node.markSuspect(time(40));

        assertEquals(
                expected,
                policy.evaluateTimeout(
                        node,
                        time(10 + elapsedSeconds)));
    }

    // Administrative state protection

    @ParameterizedTest
    @CsvSource({
            "DRAINING,10",
            "DRAINING,30",
            "DRAINING,120",
            "DISABLED,10",
            "DISABLED,30",
            "DISABLED,120",
            "REMOVED,10",
            "REMOVED,30",
            "REMOVED,120"
    })
    void shouldPreserveAdministrativeState(
            NodeStatus status,
            long seconds) {

        setStatus(status);

        assertEquals(
                status,
                policy.evaluateTimeout(
                        node,
                        time(seconds)));

        assertFalse(
                policy.requiresUnreachableTransition(
                        node,
                        time(seconds)));
    }

    // Unreachable state preservation

    @ParameterizedTest
    @CsvSource({
            "60",
            "120",
            "3600"
    })
    void shouldPreserveUnreachableState(
            long seconds) {

        node.markUnreachable(time(60));

        assertEquals(
                NodeStatus.UNREACHABLE,
                policy.evaluateTimeout(
                        node,
                        time(seconds)));

        assertFalse(
                policy.requiresUnreachableTransition(
                        node,
                        time(seconds)));
    }

    // Heartbeat age calculation

    @Test
    void shouldCalculateAgeFromRegistration() {

        assertEquals(
                Duration.ofSeconds(25),
                policy.heartbeatAge(
                        node,
                        time(25)));
    }

    @Test
    void shouldCalculateAgeFromLatestHeartbeat() {

        heartbeat(1L, 10);

        heartbeat(2L, 20);

        assertEquals(
                Duration.ofSeconds(15),
                policy.heartbeatAge(
                        node,
                        time(35)));
    }

    // Delayed-monitor recovery protection

    @ParameterizedTest
    @CsvSource({
            "REGISTERING,59,false",
            "REGISTERING,60,true",
            "READY,59,false",
            "READY,60,true",
            "SUSPECT,59,false",
            "SUSPECT,60,true"
    })
    void shouldDetectRequiredUnreachableTransition(
            NodeStatus status,
            long elapsedSeconds,
            boolean expected) {

        Instant referenceTime;

        switch (status) {

            case REGISTERING -> {

                referenceTime = START_TIME;
            }

            case READY -> {

                makeReady();

                referenceTime = time(10);
            }

            case SUSPECT -> {

                makeReady();

                node.markSuspect(time(40));

                referenceTime = time(10);
            }

            default -> throw new IllegalArgumentException(
                    "Unsupported test state");
        }

        assertEquals(
                expected,
                policy.requiresUnreachableTransition(
                        node,
                        referenceTime.plusSeconds(
                                elapsedSeconds)));
    }

    // Timestamp validation

    private void assertInvalidTimestamp(
            org.junit.jupiter.api.function.Executable action) {

        NodeLifecycleException exception = assertThrows(
                NodeLifecycleException.class,
                action);

        assertEquals(
                NodeLifecycleException.Reason.INVALID_TIMESTAMP,
                exception.getReason());
    }

    @Test
    void shouldRejectNullEvaluationTimestamp() {

        assertInvalidTimestamp(
                () -> policy.evaluateTimeout(
                        node,
                        null));
    }

    @Test
    void shouldRejectTimeBeforeRegistration() {

        assertInvalidTimestamp(
                () -> policy.evaluateTimeout(
                        node,
                        START_TIME.minusNanos(1000)));
    }

    @Test
    void shouldRejectTimeBeforeLatestHeartbeat() {

        makeReady();

        assertInvalidTimestamp(
                () -> policy.heartbeatAge(
                        node,
                        time(9)));
    }

    @Test
    void shouldRejectTimeBeforeLifecycleTransition() {

        makeReady();

        node.markSuspect(time(40));

        assertInvalidTimestamp(
                () -> policy.evaluateTimeout(
                        node,
                        time(39)));
    }

    // Policy must not mutate the entity

    @Test
    void shouldEvaluateWithoutChangingNodeState() {

        makeReady();

        ReflectionTestUtils.setField(
                node,
                "reconciliationRequired",
                false);

        Instant previousStatusChangedAt = node.getStatusChangedAt();

        Instant previousUpdatedAt = node.getUpdatedAt();

        Instant previousHeartbeatAt = node.getLastHeartbeatAt();

        long previousSequence = node.getLastHeartbeatSequence();

        assertEquals(
                NodeStatus.UNREACHABLE,
                policy.evaluateTimeout(
                        node,
                        time(70)));

        assertEquals(
                NodeStatus.READY,
                node.getStatus());

        assertEquals(
                previousStatusChangedAt,
                node.getStatusChangedAt());

        assertEquals(
                previousUpdatedAt,
                node.getUpdatedAt());

        assertEquals(
                previousHeartbeatAt,
                node.getLastHeartbeatAt());

        assertEquals(
                previousSequence,
                node.getLastHeartbeatSequence());

        assertFalse(
                node.isReconciliationRequired());
    }

    // Configurable thresholds

    @Test
    void shouldRespectCustomTimeoutConfiguration() {

        NodeHealthPolicy customPolicy = new NodeHealthPolicy(
                new NodeProperties(
                        5,
                        15,
                        45,
                        60));

        assertEquals(
                NodeStatus.REGISTERING,
                customPolicy.evaluateTimeout(
                        node,
                        time(14)));

        assertEquals(
                NodeStatus.SUSPECT,
                customPolicy.evaluateTimeout(
                        node,
                        time(15)));

        assertEquals(
                NodeStatus.SUSPECT,
                customPolicy.evaluateTimeout(
                        node,
                        time(44)));

        assertEquals(
                NodeStatus.UNREACHABLE,
                customPolicy.evaluateTimeout(
                        node,
                        time(45)));
    }

    @Test
    void shouldRejectNullConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> new NodeHealthPolicy(null));
    }

    @ParameterizedTest
    @CsvSource({
            "REGISTERING,false,false",
            "READY,false,true",
            "READY,true,false",
            "SUSPECT,false,false",
            "UNREACHABLE,true,false",
            "DRAINING,false,false",
            "DISABLED,false,false",
            "REMOVED,false,false"
    })
    void shouldEnforceSchedulingStateRequirements(
            NodeStatus status,
            boolean reconciliationRequired,
            boolean expected) {

        makeReady();

        setStatus(status);

        ReflectionTestUtils.setField(
                node,
                "reconciliationRequired",
                reconciliationRequired);

        assertEquals(
                expected,
                policy.isSchedulingEligible(
                        node,
                        time(15)));
    }

    @ParameterizedTest
    @CsvSource({
            "0,true",
            "29,true",
            "30,false",
            "59,false",
            "60,false",
            "120,false"
    })
    void shouldEnforceSchedulingHeartbeatFreshness(
            long heartbeatAge,
            boolean expected) {

        makeReady();

        ReflectionTestUtils.setField(
                node,
                "reconciliationRequired",
                false);

        assertEquals(
                expected,
                policy.isSchedulingEligible(
                        node,
                        time(10 + heartbeatAge)));
    }

    @Test
    void shouldRejectSchedulingWithoutAcceptedHeartbeat() {

        setStatus(NodeStatus.READY);

        ReflectionTestUtils.setField(
                node,
                "reconciliationRequired",
                false);

        assertFalse(
                policy.isSchedulingEligible(
                        node,
                        time(10)));
    }

    @Test
    void shouldRejectSchedulingWithBackwardClock() {

        makeReady();

        ReflectionTestUtils.setField(
                node,
                "reconciliationRequired",
                false);

        assertFalse(
                policy.isSchedulingEligible(
                        node,
                        time(9)));
    }

    @Test
    void shouldRejectSchedulingWithNullTimestamp() {

        makeReady();

        ReflectionTestUtils.setField(
                node,
                "reconciliationRequired",
                false);

        assertFalse(
                policy.isSchedulingEligible(
                        node,
                        null));
    }

    @Test
    void shouldNotMutateNodeDuringEligibilityCheck() {

        makeReady();

        ReflectionTestUtils.setField(
                node,
                "reconciliationRequired",
                false);

        Instant previousUpdatedAt = node.getUpdatedAt();

        Instant previousStatusChangedAt = node.getStatusChangedAt();

        assertFalse(
                policy.isSchedulingEligible(
                        node,
                        time(70)));

        assertEquals(
                NodeStatus.READY,
                node.getStatus());

        assertEquals(
                previousUpdatedAt,
                node.getUpdatedAt());

        assertEquals(
                previousStatusChangedAt,
                node.getStatusChangedAt());

        assertFalse(
                node.isReconciliationRequired());
    }

}
