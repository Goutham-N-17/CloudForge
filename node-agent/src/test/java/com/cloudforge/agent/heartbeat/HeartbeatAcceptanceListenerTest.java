package com.cloudforge.agent.heartbeat;

import com.cloudforge.agent.dto.AgentHeartbeatRequest;
import com.cloudforge.agent.dto.AgentHeartbeatResponse;

import com.cloudforge.agent.identity.AgentIdentity;

import com.cloudforge.agent.resource.ResourceCollector;
import com.cloudforge.agent.resource.ResourceSnapshot;

import com.cloudforge.agent.runtime.AgentRuntimeSupervisor;

import com.cloudforge.common.enums.NodeStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;

import java.net.URI;

import java.time.Duration;
import java.time.Instant;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.Mockito.*;

class HeartbeatAcceptanceListenerTest {

    // ========================================================
    // A. Test fixture configuration
    // ========================================================

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final Instant NOW =
            Instant.parse("2026-12-12T10:00:05Z");

    private static final Duration HEARTBEAT_INTERVAL =
            Duration.ofSeconds(10);

    // ========================================================
    // B. Dependencies
    // ========================================================

    private AgentIdentity identity;

    private ResourceCollector resourceCollector;

    private ResourceSnapshot snapshot;

    private HeartbeatLoop.SequenceAllocator sequenceAllocator;

    private HeartbeatLoop.HeartbeatClient heartbeatClient;

    private HeartbeatLoop.Sleeper sleeper;

    private Consumer<AgentHeartbeatResponse> listener;

    private List<String> logs;

    // ========================================================
    // C. Test setup
    // ========================================================

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {

        identity = new AgentIdentity(

                1,

                URI.create(
                        "http://127.0.0.1:8080"
                ),

                NODE_ID,

                "test-node",

                1L,

                "A".repeat(43),

                10,

                NOW.minusSeconds(60)
        );

        resourceCollector =
                mock(ResourceCollector.class);

        snapshot =
                mock(ResourceSnapshot.class);

        when(snapshot.cpuUsagePercent())
                .thenReturn(10.0);

        when(snapshot.memoryUsedMib())
                .thenReturn(1024L);

        when(resourceCollector.collectSnapshot())
                .thenReturn(snapshot);

        sequenceAllocator =
                mock(
                        HeartbeatLoop.SequenceAllocator.class
                );

        AtomicLong sequence =
                new AtomicLong();

        when(
                sequenceAllocator.reserveNext(identity)
        ).thenAnswer(
                invocation -> sequence.incrementAndGet()
        );

        heartbeatClient =
                mock(
                        HeartbeatLoop.HeartbeatClient.class
                );

        sleeper =
                mock(HeartbeatLoop.Sleeper.class);

        listener =
                mock(Consumer.class);

        logs = new ArrayList<>();
    }

    // ========================================================
    // D. Fixture helpers
    // ========================================================

    private AgentHeartbeatResponse response(

            NodeStatus status,

            long sequence

    ) {

        return new AgentHeartbeatResponse(

                NODE_ID,

                1L,

                sequence,

                status,

                true,

                10,

                NOW
        );
    }

    private HeartbeatLoop createLoop(

            Consumer<AgentHeartbeatResponse>
                    acceptanceListener

    ) {

        return new HeartbeatLoop(

                identity,

                resourceCollector,

                sequenceAllocator,

                heartbeatClient,

                new HeartbeatRetryPolicy(),

                sleeper,

                logs::add,

                acceptanceListener
        );
    }

    private void stopOnNextSleep()
            throws InterruptedException {

        doThrow(

                new InterruptedException(
                        "Stop heartbeat test"
                )

        ).when(sleeper).sleep(any());
    }

    private void stubAcceptedHeartbeat(
            AgentHeartbeatResponse response
    ) throws Exception {

        when(
                heartbeatClient.send(

                        same(identity),

                        any(AgentHeartbeatRequest.class)
                )
        ).thenReturn(response);
    }

    // ========================================================
    // E. Listener constructor validation — 1 test
    // ========================================================

    @Test
    void shouldRejectNullAcceptanceListener() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> createLoop(null)
        );
    }

    // ========================================================
    // F. Backward compatibility — 1 test
    // ========================================================

    @Test
    void shouldPreserveOriginalConstructorBehavior()
            throws Exception {

        stubAcceptedHeartbeat(
                response(NodeStatus.READY, 1L)
        );

        stopOnNextSleep();

        HeartbeatLoop loop =
                new HeartbeatLoop(

                        identity,

                        resourceCollector,

                        sequenceAllocator,

                        heartbeatClient,

                        new HeartbeatRetryPolicy(),

                        sleeper,

                        logs::add
                );

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        verify(heartbeatClient).send(

                same(identity),

                any(AgentHeartbeatRequest.class)
        );

        verify(sleeper).sleep(
                HEARTBEAT_INTERVAL
        );
    }

    // ========================================================
    // G. Accepted heartbeat notifications — 3 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {"READY", "DRAINING"}
    )
    void shouldNotifyListenerAfterAcceptedHeartbeat(
            NodeStatus status
    ) throws Exception {

        AgentHeartbeatResponse accepted =
                response(status, 1L);

        stubAcceptedHeartbeat(accepted);

        stopOnNextSleep();

        HeartbeatLoop loop =
                createLoop(listener);

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        verify(listener).accept(
                same(accepted)
        );

        verifyNoMoreInteractions(listener);
    }

    @Test
    void shouldNotifyListenerBeforeHeartbeatSleep()
            throws Exception {

        AgentHeartbeatResponse accepted =
                response(NodeStatus.READY, 1L);

        stubAcceptedHeartbeat(accepted);

        stopOnNextSleep();

        HeartbeatLoop loop =
                createLoop(listener);

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        var order = inOrder(

                heartbeatClient,

                listener,

                sleeper
        );

        order.verify(heartbeatClient).send(

                same(identity),

                any(AgentHeartbeatRequest.class)
        );

        order.verify(listener).accept(
                same(accepted)
        );

        order.verify(sleeper).sleep(
                HEARTBEAT_INTERVAL
        );

        order.verifyNoMoreInteractions();
    }

    // ========================================================
    // H. Multiple accepted heartbeats — 1 test
    // ========================================================

    @Test
    void shouldNotifyOnceForEveryAcceptedHeartbeat()
            throws Exception {

        AgentHeartbeatResponse first =
                response(NodeStatus.READY, 1L);

        AgentHeartbeatResponse second =
                response(NodeStatus.READY, 2L);

        when(
                heartbeatClient.send(

                        same(identity),

                        any(AgentHeartbeatRequest.class)
                )
        ).thenReturn(

                first,

                second

        ).thenThrow(

                new InterruptedException(
                        "Stop heartbeat test"
                )
        );

        HeartbeatLoop loop =
                createLoop(listener);

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        var order = inOrder(listener);

        order.verify(listener).accept(
                same(first)
        );

        order.verify(listener).accept(
                same(second)
        );

        order.verifyNoMoreInteractions();

        verify(
                sleeper,
                times(2)
        ).sleep(HEARTBEAT_INTERVAL);
    }

    // ========================================================
    // I. Failed heartbeat preparation — 2 tests
    // ========================================================

    @Test
    void shouldNotNotifyAfterResourceCollectionFailure()
            throws Exception {

        when(
                resourceCollector.collectSnapshot()
        ).thenThrow(

                new IOException(
                        "Synthetic resource collection failure"
                )
        );

        stopOnNextSleep();

        HeartbeatLoop loop =
                createLoop(listener);

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        verifyNoInteractions(listener);

        verifyNoInteractions(sequenceAllocator);

        verifyNoInteractions(heartbeatClient);
    }

    @Test
    void shouldNotNotifyAfterSequencePersistenceFailure()
            throws Exception {

        IOException failure =
                new IOException(
                        "Synthetic sequence persistence failure"
                );

        when(
                sequenceAllocator.reserveNext(identity)
        ).thenThrow(failure);

        HeartbeatLoop loop =
                createLoop(listener);

        assertSame(

                failure,

                assertThrowsExactly(

                        IOException.class,

                        loop::run
                )
        );

        verifyNoInteractions(listener);

        verifyNoInteractions(heartbeatClient);

        verifyNoInteractions(sleeper);
    }

    // ========================================================
    // J. Heartbeat communication failure — 2 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(HeartbeatFailureReason.class)
    void shouldNotNotifyListenerAfterHeartbeatFailure(
            HeartbeatFailureReason reason
    ) throws Exception {

        HeartbeatException failure =
                new HeartbeatException(reason);

        when(
                heartbeatClient.send(

                        same(identity),

                        any(AgentHeartbeatRequest.class)
                )
        ).thenThrow(failure);

        stopOnNextSleep();

        HeartbeatLoop loop =
                createLoop(listener);

        if (failure.isRetryable()) {

            assertThrowsExactly(

                    InterruptedException.class,

                    loop::run
            );

            verify(sleeper).sleep(any());

        } else {

            assertSame(

                    failure,

                    assertThrowsExactly(

                            HeartbeatException.class,

                            loop::run
                    )
            );

            verifyNoInteractions(sleeper);
        }

        verifyNoInteractions(listener);

        verify(
                heartbeatClient,
                times(1)
        ).send(

                same(identity),

                any(AgentHeartbeatRequest.class)
        );
    }

    @Test
    void shouldNotNotifyAfterHeartbeatInterruption()
            throws Exception {

        when(
                heartbeatClient.send(

                        same(identity),

                        any(AgentHeartbeatRequest.class)
                )
        ).thenThrow(

                new InterruptedException(
                        "Synthetic heartbeat interruption"
                )
        );

        HeartbeatLoop loop =
                createLoop(listener);

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        verifyNoInteractions(listener);

        verifyNoInteractions(sleeper);
    }

    // ========================================================
    // K. Interruption boundaries — 3 tests
    // ========================================================

    @Test
    void shouldNotNotifyWhenInterruptedBeforeStartup()
            throws Exception {

        HeartbeatLoop loop =
                createLoop(listener);

        try {

            Thread.currentThread().interrupt();

            assertThrowsExactly(

                    InterruptedException.class,

                    loop::run
            );

            verifyNoInteractions(listener);

            verifyNoInteractions(heartbeatClient);

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldNotNotifyWhenInterruptedAfterHeartbeatResponse()
            throws Exception {

        when(
                heartbeatClient.send(

                        same(identity),

                        any(AgentHeartbeatRequest.class)
                )
        ).thenAnswer(invocation -> {

            Thread.currentThread().interrupt();

            return response(
                    NodeStatus.READY,
                    1L
            );
        });

        HeartbeatLoop loop =
                createLoop(listener);

        try {

            assertThrowsExactly(

                    InterruptedException.class,

                    loop::run
            );

            verifyNoInteractions(listener);

            verifyNoInteractions(sleeper);

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldNotSleepWhenInterruptedByListener()
            throws Exception {

        stubAcceptedHeartbeat(
                response(NodeStatus.READY, 1L)
        );

        AtomicInteger notifications =
                new AtomicInteger();

        HeartbeatLoop loop =
                createLoop(accepted -> {

                    notifications.incrementAndGet();

                    Thread.currentThread().interrupt();
                });

        try {

            assertThrowsExactly(

                    InterruptedException.class,

                    loop::run
            );

            assertEquals(
                    1,
                    notifications.get()
            );

            verifyNoInteractions(sleeper);

        } finally {

            Thread.interrupted();
        }
    }

    // ========================================================
    // L. Listener failure — 1 test
    // ========================================================

    @Test
    void shouldPropagateUnexpectedListenerFailure()
            throws Exception {

        stubAcceptedHeartbeat(
                response(NodeStatus.READY, 1L)
        );

        IllegalStateException failure =
                new IllegalStateException(
                        "Synthetic listener failure"
                );

        doThrow(failure)

                .when(listener)

                .accept(any());

        HeartbeatLoop loop =
                createLoop(listener);

        assertSame(

                failure,

                assertThrowsExactly(

                        IllegalStateException.class,

                        loop::run
                )
        );

        verifyNoInteractions(sleeper);

        assertTrue(
                logs.contains(
                        "Heartbeat loop stopped"
                )
        );
    }

    // ========================================================
    // M. Readiness gate integration — 4 tests
    // ========================================================

    private AgentRuntimeSupervisor createSupervisor() {

        return new AgentRuntimeSupervisor(

                () -> {},

                () -> {},

                logs::add
        );
    }

    private Consumer<AgentHeartbeatResponse>
            readinessListener(
                    AgentRuntimeSupervisor supervisor
            ) {

        return accepted -> {

            if (accepted.status() == NodeStatus.READY) {

                supervisor.signalReady();
            }
        };
    }

    @Test
    void shouldOpenReadinessGateAfterReadyResponse()
            throws Exception {

        AgentRuntimeSupervisor supervisor =
                createSupervisor();

        stubAcceptedHeartbeat(
                response(NodeStatus.READY, 1L)
        );

        stopOnNextSleep();

        HeartbeatLoop loop =
                createLoop(
                        readinessListener(supervisor)
                );

        assertFalse(supervisor.isReady());

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        assertTrue(supervisor.isReady());
    }

    @Test
    void shouldKeepReadinessGateClosedAfterDrainingResponse()
            throws Exception {

        AgentRuntimeSupervisor supervisor =
                createSupervisor();

        stubAcceptedHeartbeat(
                response(NodeStatus.DRAINING, 1L)
        );

        stopOnNextSleep();

        HeartbeatLoop loop =
                createLoop(
                        readinessListener(supervisor)
                );

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        assertFalse(supervisor.isReady());
    }

    @Test
    void shouldOpenReadinessGateAfterDrainingThenReady()
            throws Exception {

        AgentRuntimeSupervisor supervisor =
                createSupervisor();

        List<Boolean> readinessStates =
                new ArrayList<>();

        when(
                heartbeatClient.send(

                        same(identity),

                        any(AgentHeartbeatRequest.class)
                )
        ).thenReturn(

                response(NodeStatus.DRAINING, 1L),

                response(NodeStatus.READY, 2L)

        ).thenThrow(

                new InterruptedException(
                        "Stop heartbeat test"
                )
        );

        HeartbeatLoop loop =
                createLoop(accepted -> {

                    readinessListener(supervisor)
                            .accept(accepted);

                    readinessStates.add(
                            supervisor.isReady()
                    );
                });

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        assertEquals(

                List.of(false, true),

                readinessStates
        );
    }

    @Test
    void shouldPreserveInitialReadinessAfterReadyThenDraining()
            throws Exception {

        AgentRuntimeSupervisor supervisor =
                createSupervisor();

        List<Boolean> readinessStates =
                new ArrayList<>();

        when(
                heartbeatClient.send(

                        same(identity),

                        any(AgentHeartbeatRequest.class)
                )
        ).thenReturn(

                response(NodeStatus.READY, 1L),

                response(NodeStatus.DRAINING, 2L)

        ).thenThrow(

                new InterruptedException(
                        "Stop heartbeat test"
                )
        );

        HeartbeatLoop loop =
                createLoop(accepted -> {

                    readinessListener(supervisor)
                            .accept(accepted);

                    readinessStates.add(
                            supervisor.isReady()
                    );
                });

        assertThrowsExactly(

                InterruptedException.class,

                loop::run
        );

        assertEquals(

                List.of(true, true),

                readinessStates
        );
    }
}