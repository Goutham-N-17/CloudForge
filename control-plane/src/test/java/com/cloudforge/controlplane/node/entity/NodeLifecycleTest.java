
package com.cloudforge.controlplane.node.entity;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.exception.NodeLifecycleException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;


class NodeLifecycleTest {

    private static final Instant START_TIME =
            Instant.parse("2026-12-02T06:00:00Z");

    private Node node;


    @BeforeEach
    void setUp() {

        node = new Node(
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
    }


    private Instant time(long seconds) {

        return START_TIME.plusSeconds(seconds);
    }


    private void heartbeat(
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


    private void makeReady() {

        heartbeat(1L, 10);

        node.markReady(time(10));
    }


    private void setReconciliationRequired(
            boolean required
    ) {

        ReflectionTestUtils.setField(
                node,
                "reconciliationRequired",
                required
        );
    }


    private void assertReason(
            NodeLifecycleException.Reason reason,
            org.junit.jupiter.api.function.Executable action
    ) {

        NodeLifecycleException exception =
                assertThrows(
                        NodeLifecycleException.class,
                        action
                );

        assertEquals(
                reason,
                exception.getReason()
        );
    }


    private record Snapshot(
            NodeStatus status,
            Instant statusChangedAt,
            Instant updatedAt,
            Instant lastHeartbeatAt,
            long sequence,
            boolean reconciliationRequired
    ) {
    }


    private Snapshot snapshot() {

        return new Snapshot(
                node.getStatus(),
                node.getStatusChangedAt(),
                node.getUpdatedAt(),
                node.getLastHeartbeatAt(),
                node.getLastHeartbeatSequence(),
                node.isReconciliationRequired()
        );
    }


    // Registration and activation

    @Test
    void shouldStartInRegisteringState() {

        assertEquals(
                NodeStatus.REGISTERING,
                node.getStatus()
        );

        assertTrue(
                node.isReconciliationRequired()
        );

        assertFalse(node.isSchedulable());

        assertEquals(
                START_TIME,
                node.getStatusChangedAt()
        );
    }


    @Test
    void shouldRejectReadyWithoutHeartbeat() {

        var before = snapshot();

        assertReason(
                NodeLifecycleException.Reason.HEARTBEAT_REQUIRED,
                () -> node.markReady(time(10))
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldBecomeReadyAfterAcceptedHeartbeat() {

        heartbeat(1L, 10);

        assertTrue(
                node.markReady(time(10))
        );

        assertEquals(
                NodeStatus.READY,
                node.getStatus()
        );

        assertEquals(
                time(10),
                node.getStatusChangedAt()
        );

        assertTrue(
                node.isReconciliationRequired()
        );

        assertFalse(node.isSchedulable());
    }


    // SUSPECT transitions

    @Test
    void shouldMarkRegisteringNodeSuspect() {

        assertTrue(
                node.markSuspect(time(30))
        );

        assertEquals(
                NodeStatus.SUSPECT,
                node.getStatus()
        );

        assertNull(node.getLastHeartbeatAt());

        assertEquals(
                time(30),
                node.getStatusChangedAt()
        );
    }


    @Test
    void shouldMarkReadyNodeSuspect() {

        makeReady();

        setReconciliationRequired(false);

        assertTrue(node.isSchedulable());

        assertTrue(
                node.markSuspect(time(40))
        );

        assertEquals(
                NodeStatus.SUSPECT,
                node.getStatus()
        );

        assertFalse(
                node.isReconciliationRequired()
        );

        assertFalse(node.isSchedulable());

        assertEquals(
                time(10),
                node.getLastHeartbeatAt()
        );

        assertEquals(
                time(40),
                node.getUpdatedAt()
        );
    }


    @Test
    void shouldRejectUnreachableToSuspect() {

        node.markUnreachable(time(60));

        var before = snapshot();

        assertReason(
                NodeLifecycleException.Reason.INVALID_TRANSITION,
                () -> node.markSuspect(time(70))
        );

        assertEquals(before, snapshot());
    }


    // UNREACHABLE transitions

    @Test
    void shouldMarkRegisteringNodeUnreachable() {

        assertTrue(
                node.markUnreachable(time(60))
        );

        assertEquals(
                NodeStatus.UNREACHABLE,
                node.getStatus()
        );

        assertTrue(
                node.isReconciliationRequired()
        );

        assertNull(node.getLastHeartbeatAt());

        assertFalse(node.isSchedulable());
    }


    @Test
    void shouldMarkReadyNodeDirectlyUnreachable() {

        makeReady();

        setReconciliationRequired(false);

        assertTrue(
                node.markUnreachable(time(70))
        );

        assertEquals(
                NodeStatus.UNREACHABLE,
                node.getStatus()
        );

        assertTrue(
                node.isReconciliationRequired()
        );

        assertFalse(node.isSchedulable());
    }


    @Test
    void shouldMarkSuspectNodeUnreachable() {

        makeReady();

        node.markSuspect(time(40));

        assertTrue(
                node.markUnreachable(time(70))
        );

        assertEquals(
                NodeStatus.UNREACHABLE,
                node.getStatus()
        );

        assertEquals(
                time(70),
                node.getStatusChangedAt()
        );
    }


    @Test
    void shouldPreserveHeartbeatDuringTimeoutTransition() {

        makeReady();

        node.markUnreachable(time(70));

        assertEquals(
                time(10),
                node.getLastHeartbeatAt()
        );

        assertEquals(
                1L,
                node.getLastHeartbeatSequence()
        );

        assertEquals(
                time(70),
                node.getUpdatedAt()
        );
    }


    // Recovery

    @Test
    void shouldRecoverSuspectNodeWithoutReconciliation() {

        makeReady();

        setReconciliationRequired(false);

        node.markSuspect(time(40));

        heartbeat(2L, 41);

        assertTrue(
                node.markReady(time(41))
        );

        assertEquals(
                NodeStatus.READY,
                node.getStatus()
        );

        assertFalse(
                node.isReconciliationRequired()
        );

        assertTrue(node.isSchedulable());
    }


    @Test
    void shouldRequireReconciliationAfterUnreachableRecovery() {

        makeReady();

        setReconciliationRequired(false);

        node.markUnreachable(time(70));

        heartbeat(2L, 80);

        assertTrue(
                node.markReady(time(80))
        );

        assertEquals(
                NodeStatus.READY,
                node.getStatus()
        );

        assertTrue(
                node.isReconciliationRequired()
        );

        assertFalse(node.isSchedulable());
    }


    @Test
    void shouldRecoverNodeThatNeverPreviouslySentHeartbeat() {

        node.markUnreachable(time(60));

        heartbeat(1L, 80);

        assertTrue(
                node.markReady(time(80))
        );

        assertEquals(
                NodeStatus.READY,
                node.getStatus()
        );

        assertTrue(
                node.isReconciliationRequired()
        );
    }


    // Administrative state protection

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "DRAINING",
                    "DISABLED",
                    "REMOVED"
            }
    )
    void shouldRejectReadyForAdministrativeStates(
            NodeStatus status
    ) {

        ReflectionTestUtils.setField(
                node,
                "status",
                status
        );

        var before = snapshot();

        assertReason(
                NodeLifecycleException.Reason.INVALID_TRANSITION,
                () -> node.markReady(time(10))
        );

        assertEquals(before, snapshot());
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
    void shouldRejectSuspectForAdministrativeStates(
            NodeStatus status
    ) {

        ReflectionTestUtils.setField(
                node,
                "status",
                status
        );

        var before = snapshot();

        assertReason(
                NodeLifecycleException.Reason.INVALID_TRANSITION,
                () -> node.markSuspect(time(30))
        );

        assertEquals(before, snapshot());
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
    void shouldRejectUnreachableForAdministrativeStates(
            NodeStatus status
    ) {

        ReflectionTestUtils.setField(
                node,
                "status",
                status
        );

        var before = snapshot();

        assertReason(
                NodeLifecycleException.Reason.INVALID_TRANSITION,
                () -> node.markUnreachable(time(60))
        );

        assertEquals(before, snapshot());
    }


    // Timestamp validation

    @Test
    void shouldRejectNullLifecycleTimestamp() {

        var before = snapshot();

        assertReason(
                NodeLifecycleException.Reason.INVALID_TIMESTAMP,
                () -> node.markSuspect(null)
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldRejectTimestampBeforeRegistration() {

        var before = snapshot();

        assertReason(
                NodeLifecycleException.Reason.INVALID_TIMESTAMP,
                () -> node.markUnreachable(
                        START_TIME.minusSeconds(1)
                )
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldRejectTimestampBeforeLatestHeartbeat() {

        heartbeat(1L, 10);

        var before = snapshot();

        assertReason(
                NodeLifecycleException.Reason.INVALID_TIMESTAMP,
                () -> node.markReady(time(9))
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldRejectTimestampBeforePreviousTransition() {

        node.markSuspect(time(30));

        var before = snapshot();

        assertReason(
                NodeLifecycleException.Reason.INVALID_TIMESTAMP,
                () -> node.markUnreachable(time(29))
        );

        assertEquals(before, snapshot());
    }


    // Idempotency

    @Test
    void shouldTreatRepeatedReadyAsNoOp() {

        makeReady();

        var before = snapshot();

        assertFalse(
                node.markReady(time(20))
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldTreatRepeatedSuspectAsNoOp() {

        node.markSuspect(time(30));

        var before = snapshot();

        assertFalse(
                node.markSuspect(time(35))
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldTreatRepeatedUnreachableAsNoOp() {

        node.markUnreachable(time(60));

        var before = snapshot();

        assertFalse(
                node.markUnreachable(time(90))
        );

        assertEquals(before, snapshot());
    }


    // Automatic health management classification

    @ParameterizedTest
    @CsvSource({
            "REGISTERING,true",
            "READY,true",
            "SUSPECT,true",
            "UNREACHABLE,true",
            "DRAINING,false",
            "DISABLED,false",
            "REMOVED,false"
    })
    void shouldClassifyAutomaticHealthManagement(
            NodeStatus status,
            boolean expected
    ) {

        ReflectionTestUtils.setField(
                node,
                "status",
                status
        );

        assertEquals(
                expected,
                node.isAutomaticallyHealthManaged()
        );
    }
}
