
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.config.NodeProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class NodeHealthServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-02T07:00:00Z");

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private NodeRepository repository;

    private EntityManager entityManager;

    private NodeHealthService service;


    @BeforeEach
    void setUp() {

        repository = mock(NodeRepository.class);

        entityManager = mock(EntityManager.class);

        NodeHealthPolicy policy =
                new NodeHealthPolicy(
                        new NodeProperties(
                                10,
                                30,
                                60,
                                60
                        )
                );

        service = new NodeHealthService(
                repository,
                policy,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        ReflectionTestUtils.setField(
                service,
                "entityManager",
                entityManager
        );
    }


    private Node createNode(long ageSeconds) {

        Node node = new Node(
                "health-worker",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                8192L,
                100000L,
                NOW.minusSeconds(ageSeconds)
        );

        when(repository.findById(NODE_ID))
                .thenReturn(Optional.of(node));

        return node;
    }


    @Test
    void shouldReturnNotFoundForMissingNode() {

        when(repository.findById(NODE_ID))
                .thenReturn(Optional.empty());

        assertEquals(
                NodeHealthService.EvaluationResult.NODE_NOT_FOUND,
                service.evaluateNode(NODE_ID)
        );

        verifyNoInteractions(entityManager);
    }


    @Test
    void shouldPreserveRecentlyRegisteredNode() {

        Node node = createNode(29);

        assertEquals(
                NodeHealthService.EvaluationResult.UNCHANGED,
                service.evaluateNode(NODE_ID)
        );

        assertEquals(
                NodeStatus.REGISTERING,
                node.getStatus()
        );

        verify(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        verify(entityManager, never()).flush();
    }


    @Test
    void shouldMarkNodeSuspectAtExactTimeout() {

        Node node = createNode(30);

        assertEquals(
                NodeHealthService.EvaluationResult.MARKED_SUSPECT,
                service.evaluateNode(NODE_ID)
        );

        assertEquals(
                NodeStatus.SUSPECT,
                node.getStatus()
        );

        assertEquals(
                NOW,
                node.getStatusChangedAt()
        );

        assertNull(node.getLastHeartbeatAt());

        var order = inOrder(entityManager);

        order.verify(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        order.verify(entityManager).flush();
    }


    @Test
    void shouldMarkNodeDirectlyUnreachable() {

        Node node = createNode(60);

        assertEquals(
                NodeHealthService.EvaluationResult.MARKED_UNREACHABLE,
                service.evaluateNode(NODE_ID)
        );

        assertEquals(
                NodeStatus.UNREACHABLE,
                node.getStatus()
        );

        assertTrue(
                node.isReconciliationRequired()
        );

        assertFalse(node.isSchedulable());

        verify(entityManager).flush();
    }


    @Test
    void shouldEscalateSuspectNode() {

        Node node = createNode(60);

        node.markSuspect(
                NOW.minusSeconds(30)
        );

        assertEquals(
                NodeHealthService.EvaluationResult.MARKED_UNREACHABLE,
                service.evaluateNode(NODE_ID)
        );

        assertEquals(
                NodeStatus.UNREACHABLE,
                node.getStatus()
        );
    }


    @Test
    void shouldPreserveAdministrativeState() {

        Node node = createNode(120);

        ReflectionTestUtils.setField(
                node,
                "status",
                NodeStatus.DRAINING
        );

        assertEquals(
                NodeHealthService.EvaluationResult.UNCHANGED,
                service.evaluateNode(NODE_ID)
        );

        assertEquals(
                NodeStatus.DRAINING,
                node.getStatus()
        );

        verify(entityManager, never()).flush();
    }


    @Test
    void shouldPreserveAlreadyUnreachableNode() {

        Node node = createNode(120);

        Instant transitionTime =
                NOW.minusSeconds(60);

        node.markUnreachable(transitionTime);

        assertEquals(
                NodeHealthService.EvaluationResult.UNCHANGED,
                service.evaluateNode(NODE_ID)
        );

        assertEquals(
                transitionTime,
                node.getStatusChangedAt()
        );

        verify(entityManager, never()).flush();
    }


    @Test
    void shouldReevaluateStateAfterAcquiringLock() {

        Node node = createNode(120);

        // Simulate a heartbeat committed by another
        // transaction before the refresh completes.

        doAnswer(invocation -> {

            node.acceptHeartbeat(
                    1L,
                    1L,
                    25.5,
                    2048L,
                    50000L,
                    0,
                    NOW.minusSeconds(5)
            );

            node.markReady(
                    NOW.minusSeconds(5)
            );

            return null;

        }).when(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        assertEquals(
                NodeHealthService.EvaluationResult.UNCHANGED,
                service.evaluateNode(NODE_ID)
        );

        assertEquals(
                NodeStatus.READY,
                node.getStatus()
        );

        verify(entityManager, never()).flush();
    }


    @Test
    void shouldPropagatePersistenceFailure() {

        createNode(60);

        doThrow(new IllegalStateException(
                "Simulated database failure"
        )).when(entityManager).flush();

        assertThrows(
                IllegalStateException.class,
                () -> service.evaluateNode(NODE_ID)
        );
    }


    @Test
    void shouldRejectNullNodeId() {

        assertThrows(
                NullPointerException.class,
                () -> service.evaluateNode(null)
        );

        verifyNoInteractions(
                repository,
                entityManager
        );
    }
}
