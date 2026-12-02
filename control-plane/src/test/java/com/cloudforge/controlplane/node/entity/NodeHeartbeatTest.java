
package com.cloudforge.controlplane.node.entity;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class NodeHeartbeatTest {

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-01T10:00:00Z");

    private static final Instant HEARTBEAT_AT =
            CREATED_AT.plusSeconds(10);

    private Node node;

    @BeforeEach
    void setUp() {

        node = createNode(100000L);
    }

    private Node createNode(Long diskCapacity) {

        return new Node(
                "worker-01",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                8192L,
                diskCapacity,
                CREATED_AT
        );
    }

    private void accept(long sequence, Instant timestamp) {

        node.acceptHeartbeat(
                1L,
                sequence,
                25.5,
                2048L,
                50000L,
                3,
                timestamp
        );
    }

    // Successful heartbeat operations

    @Test
    void shouldAcceptFirstHeartbeat() {

        accept(1L, HEARTBEAT_AT);

        assertEquals(1L, node.getLastHeartbeatSequence());
        assertEquals(HEARTBEAT_AT, node.getLastHeartbeatAt());
        assertEquals(HEARTBEAT_AT, node.getUpdatedAt());

        assertEquals(25.5, node.getCpuUsagePercent());
        assertEquals(2048L, node.getMemoryUsedMib());
        assertEquals(50000L, node.getDiskFreeMib());
        assertEquals(3, node.getRunningWorkloads());
    }

    @Test
    void shouldUpdateLatestResourceUtilization() {

        accept(1L, HEARTBEAT_AT);

        node.acceptHeartbeat(
                1L, 2L, 75.0, 4096L,
                40000L, 5,
                HEARTBEAT_AT.plusSeconds(10)
        );

        assertEquals(75.0, node.getCpuUsagePercent());
        assertEquals(4096L, node.getMemoryUsedMib());
        assertEquals(40000L, node.getDiskFreeMib());
        assertEquals(5, node.getRunningWorkloads());
        assertEquals(2L, node.getLastHeartbeatSequence());
        assertEquals(
                HEARTBEAT_AT.plusSeconds(10),
                node.getLastHeartbeatAt()
        );
    }

    @Test
    void shouldAcceptSequenceGaps() {

        accept(1L, HEARTBEAT_AT);

        accept(100L, HEARTBEAT_AT.plusSeconds(10));

        assertEquals(100L, node.getLastHeartbeatSequence());
    }

    @Test
    void shouldAcceptEqualTimestamps() {

        accept(1L, HEARTBEAT_AT);

        accept(2L, HEARTBEAT_AT);

        assertEquals(2L, node.getLastHeartbeatSequence());
        assertEquals(HEARTBEAT_AT, node.getLastHeartbeatAt());
    }

    @Test
    void shouldPreserveRegistrationMetadata() {

        accept(1L, HEARTBEAT_AT);

        assertAll(
                () -> assertEquals(
                        "worker-01", node.getNodeName()
                ),
                () -> assertEquals(
                        "worker-host", node.getHostname()
                ),
                () -> assertEquals(
                        4000, node.getCpuCapacityMillicores()
                ),
                () -> assertEquals(
                        8192L, node.getMemoryCapacityMib()
                ),
                () -> assertEquals(
                        100000L, node.getDiskCapacityMib()
                ),
                () -> assertEquals(
                        1L, node.getRegistrationEpoch()
                ),
                () -> assertEquals(
                        CREATED_AT, node.getCreatedAt()
                )
        );
    }

    @Test
    void shouldPreserveLifecycleAndReconciliationState() {

        accept(1L, HEARTBEAT_AT);

        assertEquals(NodeStatus.REGISTERING, node.getStatus());
        assertTrue(node.isReconciliationRequired());
        assertFalse(node.isSchedulable());

        assertEquals(CREATED_AT, node.getStatusChangedAt());
        assertNull(node.getLastInventoryAt());
        assertNull(node.getRemovedAt());
    }

    @Test
    void shouldPreserveCompletedReconciliation() {

        ReflectionTestUtils.setField(
                node, "status", NodeStatus.READY
        );

        ReflectionTestUtils.setField(
                node, "reconciliationRequired", false
        );

        ReflectionTestUtils.setField(
                node, "lastInventoryAt", CREATED_AT
        );

        accept(1L, HEARTBEAT_AT);

        assertEquals(NodeStatus.READY, node.getStatus());
        assertFalse(node.isReconciliationRequired());
        assertTrue(node.isSchedulable());

        assertEquals(CREATED_AT, node.getLastInventoryAt());
    }

    // Registration epoch and sequence validation

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
    void shouldRejectNonPositiveEpoch(long epoch) {

        assertFailure(
                NodeHeartbeatException.Reason.INVALID_REQUEST,
                epoch, 1L, 25.0, 1024L,
                50000L, 1, HEARTBEAT_AT
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {2L, 100L, Long.MAX_VALUE})
    void shouldRejectMismatchedEpoch(long epoch) {

        assertFailure(
                NodeHeartbeatException.Reason
                        .REGISTRATION_EPOCH_MISMATCH,
                epoch, 1L, 25.0, 1024L,
                50000L, 1, HEARTBEAT_AT
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
    void shouldRejectNonPositiveSequence(long sequence) {

        assertFailure(
                NodeHeartbeatException.Reason.INVALID_REQUEST,
                1L, sequence, 25.0, 1024L,
                50000L, 1, HEARTBEAT_AT
        );
    }

    @Test
    void shouldRejectDuplicateSequence() {

        accept(5L, HEARTBEAT_AT);

        assertFailure(
                NodeHeartbeatException.Reason.STALE_HEARTBEAT,
                1L, 5L, 80.0, 4096L,
                30000L, 5,
                HEARTBEAT_AT.plusSeconds(10)
        );
    }

    @Test
    void shouldRejectOlderSequence() {

        accept(5L, HEARTBEAT_AT);

        assertFailure(
                NodeHeartbeatException.Reason.STALE_HEARTBEAT,
                1L, 4L, 80.0, 4096L,
                30000L, 5,
                HEARTBEAT_AT.plusSeconds(10)
        );
    }

    @Test
    void shouldAcceptMaximumSequence() {

        accept(Long.MAX_VALUE, HEARTBEAT_AT);

        assertEquals(
                Long.MAX_VALUE,
                node.getLastHeartbeatSequence()
        );
    }

    // CPU utilization validation

    @ParameterizedTest
    @ValueSource(doubles = {
            -0.01,
            100.01,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY
    })
    void shouldRejectInvalidCpuUsage(double cpuUsage) {

        assertFailure(
                NodeHeartbeatException.Reason
                        .INVALID_RESOURCE_USAGE,
                1L, 1L, cpuUsage, 1024L,
                50000L, 1, HEARTBEAT_AT
        );
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, 50.5, 100.0})
    void shouldAcceptValidCpuUsage(double cpuUsage) {

        node.acceptHeartbeat(
                1L, 1L, cpuUsage, 1024L,
                50000L, 1, HEARTBEAT_AT
        );

        assertEquals(cpuUsage, node.getCpuUsagePercent());
    }

    // Memory utilization validation

    @ParameterizedTest
    @ValueSource(longs = {
            -1L, 8193L, Long.MAX_VALUE
    })
    void shouldRejectInvalidMemoryUsage(long memoryUsed) {

        assertFailure(
                NodeHeartbeatException.Reason
                        .INVALID_RESOURCE_USAGE,
                1L, 1L, 25.0, memoryUsed,
                50000L, 1, HEARTBEAT_AT
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, 4096L, 8192L})
    void shouldAcceptValidMemoryUsage(long memoryUsed) {

        node.acceptHeartbeat(
                1L, 1L, 25.0, memoryUsed,
                50000L, 1, HEARTBEAT_AT
        );

        assertEquals(memoryUsed, node.getMemoryUsedMib());
    }

    // Disk utilization validation

    @ParameterizedTest
    @ValueSource(longs = {
            -1L, 100001L, Long.MAX_VALUE
    })
    void shouldRejectInvalidDiskUsage(long diskFree) {

        assertFailure(
                NodeHeartbeatException.Reason
                        .INVALID_RESOURCE_USAGE,
                1L, 1L, 25.0, 1024L,
                diskFree, 1, HEARTBEAT_AT
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, 50000L, 100000L})
    void shouldAcceptValidDiskUsage(long diskFree) {

        node.acceptHeartbeat(
                1L, 1L, 25.0, 1024L,
                diskFree, 1, HEARTBEAT_AT
        );

        assertEquals(diskFree, node.getDiskFreeMib());
    }

    @Test
    void shouldAcceptMissingDiskMeasurement() {

        node.acceptHeartbeat(
                1L, 1L, 25.0, 1024L,
                null, 1, HEARTBEAT_AT
        );

        assertNull(node.getDiskFreeMib());
    }

    @Test
    void shouldClearPreviousDiskMeasurementWhenMissing() {

        accept(1L, HEARTBEAT_AT);

        node.acceptHeartbeat(
                1L, 2L, 25.0, 1024L,
                null, 1,
                HEARTBEAT_AT.plusSeconds(10)
        );

        assertNull(node.getDiskFreeMib());
    }

    @Test
    void shouldAcceptDiskMeasurementWhenCapacityUnknown() {

        node = createNode(null);

        node.acceptHeartbeat(
                1L, 1L, 25.0, 1024L,
                500000L, 1, HEARTBEAT_AT
        );

        assertNull(node.getDiskCapacityMib());
        assertEquals(500000L, node.getDiskFreeMib());
    }

    @Test
    void shouldRejectNegativeDiskWhenCapacityUnknown() {

        node = createNode(null);

        assertFailure(
                NodeHeartbeatException.Reason
                        .INVALID_RESOURCE_USAGE,
                1L, 1L, 25.0, 1024L,
                -1L, 1, HEARTBEAT_AT
        );
    }

    // Workload count validation

    @ParameterizedTest
    @ValueSource(ints = {-1, Integer.MIN_VALUE})
    void shouldRejectNegativeWorkloadCount(int workloads) {

        assertFailure(
                NodeHeartbeatException.Reason
                        .INVALID_RESOURCE_USAGE,
                1L, 1L, 25.0, 1024L,
                50000L, workloads, HEARTBEAT_AT
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 10, Integer.MAX_VALUE})
    void shouldAcceptNonNegativeWorkloadCount(int workloads) {

        node.acceptHeartbeat(
                1L, 1L, 25.0, 1024L,
                50000L, workloads, HEARTBEAT_AT
        );

        assertEquals(workloads, node.getRunningWorkloads());
    }

    // Timestamp validation

    @Test
    void shouldRejectMissingTimestamp() {

        assertFailure(
                NodeHeartbeatException.Reason.INVALID_TIMESTAMP,
                1L, 1L, 25.0, 1024L,
                50000L, 1, null
        );
    }

    @Test
    void shouldRejectTimestampBeforeRegistration() {

        assertFailure(
                NodeHeartbeatException.Reason.INVALID_TIMESTAMP,
                1L, 1L, 25.0, 1024L,
                50000L, 1,
                CREATED_AT.minusSeconds(1)
        );
    }

    @Test
    void shouldRejectTimestampBeforePreviousHeartbeat() {

        accept(1L, HEARTBEAT_AT);

        assertFailure(
                NodeHeartbeatException.Reason.INVALID_TIMESTAMP,
                1L, 2L, 25.0, 1024L,
                50000L, 1,
                HEARTBEAT_AT.minusSeconds(1)
        );
    }

    @Test
    void shouldRejectTimestampBeforeLatestUpdate() {

        ReflectionTestUtils.setField(
                node,
                "updatedAt",
                HEARTBEAT_AT.plusSeconds(10)
        );

        assertFailure(
                NodeHeartbeatException.Reason.INVALID_TIMESTAMP,
                1L, 1L, 25.0, 1024L,
                50000L, 1, HEARTBEAT_AT
        );
    }

    @Test
    void shouldAcceptTimestampEqualToRegistration() {

        accept(1L, CREATED_AT);

        assertEquals(CREATED_AT, node.getLastHeartbeatAt());
    }

    // Node lifecycle eligibility

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {"DISABLED", "REMOVED"}
    )
    void shouldRejectIneligibleNode(NodeStatus status) {

        ReflectionTestUtils.setField(node, "status", status);

        assertFailure(
                NodeHeartbeatException.Reason.NODE_NOT_ELIGIBLE,
                1L, 1L, 25.0, 1024L,
                50000L, 1, HEARTBEAT_AT
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "REGISTERING",
                    "READY",
                    "SUSPECT",
                    "UNREACHABLE",
                    "DRAINING"
            }
    )
    void shouldAcceptHeartbeatWithoutChangingStatus(
            NodeStatus status
    ) {

        ReflectionTestUtils.setField(node, "status", status);

        accept(1L, HEARTBEAT_AT);

        assertEquals(status, node.getStatus());
        assertTrue(node.isReconciliationRequired());
    }

    // Scheduling eligibility

    @ParameterizedTest
    @EnumSource(NodeStatus.class)
    void shouldNotScheduleNodeRequiringReconciliation(
            NodeStatus status
    ) {

        ReflectionTestUtils.setField(node, "status", status);

        ReflectionTestUtils.setField(
                node, "reconciliationRequired", true
        );

        assertFalse(node.isSchedulable());
    }

    @ParameterizedTest
    @EnumSource(NodeStatus.class)
    void shouldScheduleOnlyReadyAndReconciledNode(
            NodeStatus status
    ) {

        ReflectionTestUtils.setField(node, "status", status);

        ReflectionTestUtils.setField(
                node, "reconciliationRequired", false
        );

        assertEquals(
                status == NodeStatus.READY,
                node.isSchedulable()
        );
    }

    // Validation-before-mutation verification

    private record NodeSnapshot(
            Double cpuUsage,
            Long memoryUsed,
            Long diskFree,
            Integer runningWorkloads,
            long sequence,
            Instant heartbeatAt,
            Instant updatedAt,
            NodeStatus status,
            Instant statusChangedAt,
            boolean reconciliationRequired,
            long registrationEpoch,
            Instant lastInventoryAt,
            Instant createdAt,
            Instant removedAt,
            int cpuCapacity,
            long memoryCapacity,
            Long diskCapacity,
            Long version
    ) {

        static NodeSnapshot from(Node node) {

            return new NodeSnapshot(
                    node.getCpuUsagePercent(),
                    node.getMemoryUsedMib(),
                    node.getDiskFreeMib(),
                    node.getRunningWorkloads(),
                    node.getLastHeartbeatSequence(),
                    node.getLastHeartbeatAt(),
                    node.getUpdatedAt(),
                    node.getStatus(),
                    node.getStatusChangedAt(),
                    node.isReconciliationRequired(),
                    node.getRegistrationEpoch(),
                    node.getLastInventoryAt(),
                    node.getCreatedAt(),
                    node.getRemovedAt(),
                    node.getCpuCapacityMillicores(),
                    node.getMemoryCapacityMib(),
                    node.getDiskCapacityMib(),
                    node.getVersion()
            );
        }
    }

    private void assertFailure(
            NodeHeartbeatException.Reason expectedReason,
            long epoch,
            long sequence,
            double cpuUsage,
            long memoryUsed,
            Long diskFree,
            int workloads,
            Instant timestamp
    ) {

        NodeSnapshot before = NodeSnapshot.from(node);

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> node.acceptHeartbeat(
                        epoch,
                        sequence,
                        cpuUsage,
                        memoryUsed,
                        diskFree,
                        workloads,
                        timestamp
                )
        );

        assertEquals(expectedReason, exception.getReason());

        assertEquals(
                expectedReason.getSafeMessage(),
                exception.getMessage()
        );

        assertEquals(
                before,
                NodeSnapshot.from(node),
                "Rejected heartbeat must not mutate node state"
        );
    }

    @Test
    void shouldPreservePreviousHeartbeatAfterInvalidResources() {

        accept(1L, HEARTBEAT_AT);

        assertFailure(
                NodeHeartbeatException.Reason
                        .INVALID_RESOURCE_USAGE,
                1L, 2L, 90.0, 9000L,
                20000L, 9,
                HEARTBEAT_AT.plusSeconds(10)
        );
    }

    @Test
    void shouldAllowRetryAfterRejectedHeartbeat() {

        assertFailure(
                NodeHeartbeatException.Reason
                        .INVALID_RESOURCE_USAGE,
                1L, 1L, 150.0, 1024L,
                50000L, 1, HEARTBEAT_AT
        );

        accept(1L, HEARTBEAT_AT);

        assertEquals(1L, node.getLastHeartbeatSequence());
        assertEquals(25.5, node.getCpuUsagePercent());
    }
}
