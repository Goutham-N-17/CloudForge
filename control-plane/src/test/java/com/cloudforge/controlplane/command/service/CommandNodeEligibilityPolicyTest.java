package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.command.exception.CommandCreationException;
import com.cloudforge.controlplane.config.NodeProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.service.NodeHealthPolicy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandNodeEligibilityPolicyTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T09:00:00Z");

    private NodeProperties properties;

    private Node node;

    private CommandNodeEligibilityPolicy policy;

    // ========================================================
    // A. Test initialization
    // ========================================================

    @BeforeEach
    void setUp() {

        properties = mock(NodeProperties.class);

        node = mock(Node.class);

        when(properties.suspectTimeout())
                .thenReturn(Duration.ofSeconds(30));

        when(properties.unreachableTimeout())
                .thenReturn(Duration.ofSeconds(60));

        policy = new CommandNodeEligibilityPolicy(
                new NodeHealthPolicy(properties)
        );

        when(node.getStatus())
                .thenReturn(NodeStatus.READY);

        when(node.isAutomaticallyHealthManaged())
                .thenReturn(true);

        when(node.getCreatedAt())
                .thenReturn(NOW.minusSeconds(300));

        when(node.getUpdatedAt())
                .thenReturn(NOW.minusSeconds(10));

        when(node.getStatusChangedAt())
                .thenReturn(NOW.minusSeconds(300));

        when(node.getLastHeartbeatAt())
                .thenReturn(NOW.minusSeconds(10));
    }

    private void validate() {

        policy.validate(
                node,
                CommandType.NO_OP,
                NOW
        );
    }

    private void assertRejected(
            CommandCreationException.Reason reason
    ) {

        CommandCreationException exception =
                assertThrows(
                        CommandCreationException.class,
                        this::validate
                );

        assertEquals(
                reason,
                exception.getReason()
        );
    }

    private void setHeartbeatAge(Duration age) {

        Instant heartbeatAt = NOW.minus(age);

        when(node.getLastHeartbeatAt())
                .thenReturn(heartbeatAt);

        when(node.getUpdatedAt())
                .thenReturn(heartbeatAt);
    }

    // ========================================================
    // B. Eligible nodes
    // ========================================================

    @Test
    void shouldAcceptFreshReadyNode() {

        assertDoesNotThrow(this::validate);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 10, 20, 29})
    void shouldAcceptHeartbeatBeforeSuspectThreshold(
            long seconds
    ) {

        setHeartbeatAge(
                Duration.ofSeconds(seconds)
        );

        assertDoesNotThrow(this::validate);
    }

    @Test
    void shouldAcceptHeartbeatOneMicrosecondBeforeThreshold() {

        setHeartbeatAge(
                Duration.ofSeconds(30)
                        .minusNanos(1000)
        );

        assertDoesNotThrow(this::validate);
    }

    @Test
    void shouldNotRequireWorkloadSchedulingEligibility() {

        when(node.isSchedulable())
                .thenReturn(false);

        assertDoesNotThrow(this::validate);

        verify(node, never())
                .isSchedulable();
    }

    // ========================================================
    // C. Ineligible node states
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = "READY",
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectEveryNonReadyStatus(
            NodeStatus status
    ) {

        when(node.getStatus())
                .thenReturn(status);

        assertRejected(
                CommandCreationException.Reason
                        .NODE_NOT_ELIGIBLE
        );
    }

    @Test
    void shouldRejectReadyNodeWithoutHeartbeat() {

        when(node.getLastHeartbeatAt())
                .thenReturn(null);

        assertRejected(
                CommandCreationException.Reason
                        .NODE_HEARTBEAT_MISSING
        );
    }

    // ========================================================
    // D. Stale heartbeat boundaries
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            30, 31, 45, 59, 60, 61, 120
    })
    void shouldRejectStaleHeartbeat(long seconds) {

        setHeartbeatAge(
                Duration.ofSeconds(seconds)
        );

        assertRejected(
                CommandCreationException.Reason
                        .NODE_HEARTBEAT_STALE
        );
    }

    @Test
    void shouldRejectHeartbeatOneMicrosecondAfterThreshold() {

        setHeartbeatAge(
                Duration.ofSeconds(30)
                        .plusNanos(1000)
        );

        assertRejected(
                CommandCreationException.Reason
                        .NODE_HEARTBEAT_STALE
        );
    }

    // ========================================================
    // E. Configurable heartbeat timeout
    // ========================================================

    @Test
    void shouldRespectCustomSuspectTimeout() {

        when(properties.suspectTimeout())
                .thenReturn(Duration.ofSeconds(45));

        when(properties.unreachableTimeout())
                .thenReturn(Duration.ofSeconds(90));

        setHeartbeatAge(
                Duration.ofSeconds(35)
        );

        assertDoesNotThrow(this::validate);
    }

    @Test
    void shouldRejectHeartbeatAtCustomSuspectTimeout() {

        when(properties.suspectTimeout())
                .thenReturn(Duration.ofSeconds(45));

        when(properties.unreachableTimeout())
                .thenReturn(Duration.ofSeconds(90));

        setHeartbeatAge(
                Duration.ofSeconds(45)
        );

        assertRejected(
                CommandCreationException.Reason
                        .NODE_HEARTBEAT_STALE
        );
    }

    // ========================================================
    // F. Invalid server timestamp handling
    // ========================================================

    @Test
    void shouldRejectFutureHeartbeatTimestamp() {

        when(node.getLastHeartbeatAt())
                .thenReturn(NOW.plusSeconds(1));

        assertRejected(
                CommandCreationException.Reason
                        .INVALID_SERVER_TIMESTAMP
        );
    }

    @Test
    void shouldRejectServerTimeBeforeNodeCreation() {

        when(node.getCreatedAt())
                .thenReturn(NOW.plusSeconds(1));

        assertRejected(
                CommandCreationException.Reason
                        .INVALID_SERVER_TIMESTAMP
        );
    }

    @Test
    void shouldRejectServerTimeBeforeNodeUpdate() {

        when(node.getUpdatedAt())
                .thenReturn(NOW.plusSeconds(1));

        assertRejected(
                CommandCreationException.Reason
                        .INVALID_SERVER_TIMESTAMP
        );
    }

    @Test
    void shouldRejectServerTimeBeforeStatusChange() {

        when(node.getStatusChangedAt())
                .thenReturn(NOW.plusSeconds(1));

        assertRejected(
                CommandCreationException.Reason
                        .INVALID_SERVER_TIMESTAMP
        );
    }

    @Test
    void shouldRejectNullServerTimestamp() {

        CommandCreationException exception =
                assertThrows(
                        CommandCreationException.class,
                        () -> policy.validate(
                                node,
                                CommandType.NO_OP,
                                null
                        )
                );

        assertEquals(
                CommandCreationException.Reason
                        .INVALID_SERVER_TIMESTAMP,
                exception.getReason()
        );
    }

    // ========================================================
    // G. Required dependencies and arguments
    // ========================================================

    @Test
    void shouldRejectNullHealthPolicy() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandNodeEligibilityPolicy(null)
        );
    }

    @Test
    void shouldRejectNullNode() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validate(
                        null,
                        CommandType.NO_OP,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectNullCommandType() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validate(
                        node,
                        null,
                        NOW
                )
        );
    }

    // ========================================================
    // H. Read-only policy behavior
    // ========================================================

    @Test
    void shouldNotModifyNodeLifecycleState() {

        validate();

        verify(node, never())
                .markReady(any(Instant.class));

        verify(node, never())
                .markSuspect(any(Instant.class));

        verify(node, never())
                .markUnreachable(any(Instant.class));
    }

    // ========================================================
    // Workload commands
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandType.class)
    void shouldStartContainersOnlyOnReconciledNode(CommandType type) {

        assertDoesNotThrow(() -> policy.validate(node, type, NOW));

        when(node.isReconciliationRequired()).thenReturn(true);

        if (type == CommandType.WORKLOAD_START
                || type == CommandType.WORKLOAD_RESTART) {

            assertEquals(
                    CommandCreationException.Reason.NODE_NOT_ELIGIBLE,
                    assertThrows(
                            CommandCreationException.class,
                            () -> policy.validate(node, type, NOW)
                    ).getReason()
            );

        } else {

            assertDoesNotThrow(
                    () -> policy.validate(node, type, NOW)
            );
        }
    }

    @ParameterizedTest
    @EnumSource(CommandType.class)
    void shouldRequireFreshHeartbeatForEveryType(CommandType type) {

        setHeartbeatAge(Duration.ofSeconds(30));

        assertThrows(
                CommandCreationException.class,
                () -> policy.validate(node, type, NOW)
        );
    }
}
