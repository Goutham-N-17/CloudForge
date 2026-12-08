package com.cloudforge.agent.heartbeat;

import com.cloudforge.agent.dto.AgentHeartbeatRequest;
import com.cloudforge.agent.dto.AgentHeartbeatResponse;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.resource.ResourceCapacity;
import com.cloudforge.agent.resource.ResourceCollector;
import com.cloudforge.agent.resource.ResourceSnapshot;
import com.cloudforge.common.enums.NodeStatus;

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

import static org.junit.jupiter.api.Assertions.*;

class HeartbeatLoopTest {

    private static final Instant NOW =
            Instant.parse("2026-12-08T04:00:00Z");

    private static final AgentIdentity IDENTITY =
            new AgentIdentity(
                    1,
                    URI.create("http://127.0.0.1:8080"),
                    UUID.fromString(
                            "550e8400-e29b-41d4-a716-446655440000"
                    ),
                    "test-node",
                    1,
                    "A".repeat(43),
                    10,
                    NOW
            );

    private static final ResourceCapacity CAPACITY =
            new ResourceCapacity(
                    12000,
                    8192,
                    100000L
            );

    private static final ResourceSnapshot SNAPSHOT =
            new ResourceSnapshot(
                    CAPACITY,
                    25.5,
                    1024,
                    50000L,
                    NOW
            );

    private final AtomicLong sequence =
            new AtomicLong();

    private final List<AgentHeartbeatRequest> requests =
            new ArrayList<>();

    private final List<Duration> delays =
            new ArrayList<>();

    private final List<String> logs =
            new ArrayList<>();

    private final List<String> events =
            new ArrayList<>();

    private ResourceCollector collector =
            new ResourceCollector() {

                @Override
                public ResourceCapacity collectCapacity() {

                    return CAPACITY;
                }

                @Override
                public ResourceSnapshot collectSnapshot() {

                    events.add("collect");

                    return SNAPSHOT;
                }
            };

    private HeartbeatLoop.SequenceAllocator allocator =
            identity -> {

                events.add("reserve");

                return sequence.incrementAndGet();
            };

    private HeartbeatLoop.HeartbeatClient client =
            (identity, request) -> {

                events.add("send");

                requests.add(request);

                return accepted(request, 10);
            };

    private AgentHeartbeatResponse accepted(
            AgentHeartbeatRequest request,
            int interval
    ) {

        return new AgentHeartbeatResponse(
                IDENTITY.nodeId(),
                IDENTITY.registrationEpoch(),
                request.sequence(),
                NodeStatus.READY,
                true,
                interval,
                NOW
        );
    }

    private HeartbeatLoop createLoop(
            int stopAfterSleeps
    ) {

        return new HeartbeatLoop(

                IDENTITY,

                collector,

                allocator,

                client,

                new HeartbeatRetryPolicy(),

                duration -> {

                    delays.add(duration);

                    if (delays.size() >= stopAfterSleeps) {

                        throw new InterruptedException(
                                "Test completed"
                        );
                    }
                },

                logs::add
        );
    }

    @Test
    void shouldSendValidHeartbeat()
            throws Exception {

        assertThrows(
                InterruptedException.class,
                () -> createLoop(1).run()
        );

        assertEquals(1, requests.size());

        var request = requests.getFirst();

        assertEquals(1, request.registrationEpoch());
        assertEquals(1, request.sequence());
        assertEquals(25.5, request.cpuUsagePercent());
        assertEquals(1024, request.memoryUsedMib());
        assertNull(request.diskFreeMib());
        assertEquals(0, request.runningWorkloads());

        assertEquals(
                List.of(Duration.ofSeconds(10)),
                delays
        );
    }

    @Test
    void shouldReserveBeforeTransmission() {

        assertThrows(
                InterruptedException.class,
                () -> createLoop(1).run()
        );

        assertEquals(
                List.of("collect", "reserve", "send"),
                events
        );
    }

    @Test
    void shouldSendIncreasingSequences() {

        assertThrows(
                InterruptedException.class,
                () -> createLoop(3).run()
        );

        assertEquals(
                List.of(1L, 2L, 3L),

                requests.stream()
                        .map(AgentHeartbeatRequest::sequence)
                        .toList()
        );
    }

    @Test
    void shouldRespectServerProvidedInterval() {

        client = (identity, request) -> {

            requests.add(request);

            return accepted(request, 15);
        };

        assertThrows(
                InterruptedException.class,
                () -> createLoop(2).run()
        );

        assertEquals(
                List.of(
                        Duration.ofSeconds(15),
                        Duration.ofSeconds(15)
                ),
                delays
        );
    }

    @Test
    void shouldApplyBoundedRetryDelays() {

        client = (identity, request) -> {

            requests.add(request);

            throw new HeartbeatException(
                    HeartbeatFailureReason.TRANSPORT_FAILURE
            );
        };

        assertThrows(
                InterruptedException.class,
                () -> createLoop(7).run()
        );

        assertEquals(
                List.of(2L, 4L, 8L, 16L, 30L, 30L, 30L),

                delays.stream()
                        .map(Duration::toSeconds)
                        .toList()
        );

        assertEquals(7, sequence.get());

        assertEquals(
                List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L),

                requests.stream()
                        .map(AgentHeartbeatRequest::sequence)
                        .toList()
        );
    }

    @Test
    void shouldResetBackoffAfterSuccess() {

        AtomicInteger attempts = new AtomicInteger();

        client = (identity, request) -> {

            requests.add(request);

            int attempt = attempts.incrementAndGet();

            if (attempt != 3) {

                throw new HeartbeatException(
                        HeartbeatFailureReason.SERVER_ERROR
                );
            }

            return accepted(request, 10);
        };

        assertThrows(
                InterruptedException.class,
                () -> createLoop(4).run()
        );

        assertEquals(
                List.of(2L, 4L, 10L, 2L),

                delays.stream()
                        .map(Duration::toSeconds)
                        .toList()
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = HeartbeatFailureReason.class,
            names = {
                    "TRANSPORT_FAILURE",
                    "REQUEST_TIMEOUT",
                    "RATE_LIMITED",
                    "SERVER_ERROR"
            }
    )
    void shouldRetryTransientFailures(
            HeartbeatFailureReason reason
    ) {

        client = (identity, request) -> {

            requests.add(request);

            throw new HeartbeatException(reason);
        };

        assertThrows(
                InterruptedException.class,
                () -> createLoop(2).run()
        );

        assertEquals(2, requests.size());
        assertEquals(2, sequence.get());

        assertEquals(
                List.of(
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(4)
                ),
                delays
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = HeartbeatFailureReason.class,
            names = {
                    "TRANSPORT_FAILURE",
                    "REQUEST_TIMEOUT",
                    "RATE_LIMITED",
                    "SERVER_ERROR"
            },
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldTerminateOnNonRetryableFailure(
            HeartbeatFailureReason reason
    ) {

        client = (identity, request) -> {

            requests.add(request);

            throw new HeartbeatException(reason);
        };

        HeartbeatException exception = assertThrows(
                HeartbeatException.class,
                () -> createLoop(5).run()
        );

        assertEquals(reason, exception.reason());
        assertEquals(1, requests.size());
        assertEquals(1, sequence.get());
        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldStopWhenSequencePersistenceFails() {

        allocator = identity -> {

            throw new IOException(
                    "Sequence persistence failed"
            );
        };

        assertThrows(
                IOException.class,
                () -> createLoop(5).run()
        );

        assertTrue(requests.isEmpty());
        assertTrue(delays.isEmpty());
        assertEquals(0, sequence.get());
    }

    @Test
    void shouldRetryResourceCollectionFailure() {

        collector = new ResourceCollector() {

            @Override
            public ResourceCapacity collectCapacity() {

                return CAPACITY;
            }

            @Override
            public ResourceSnapshot collectSnapshot()
                    throws IOException {

                throw new IOException(
                        "Resource collection failed"
                );
            }
        };

        assertThrows(
                InterruptedException.class,
                () -> createLoop(3).run()
        );

        assertEquals(
                List.of(2L, 4L, 8L),

                delays.stream()
                        .map(Duration::toSeconds)
                        .toList()
        );

        assertEquals(0, sequence.get());
        assertTrue(requests.isEmpty());
    }

    @Test
    void shouldRecoverFromResourceCollectionFailure() {

        AtomicInteger samples = new AtomicInteger();

        collector = new ResourceCollector() {

            @Override
            public ResourceCapacity collectCapacity() {

                return CAPACITY;
            }

            @Override
            public ResourceSnapshot collectSnapshot()
                    throws IOException {

                if (samples.incrementAndGet() == 1) {

                    throw new IOException(
                            "Temporary collection failure"
                    );
                }

                return SNAPSHOT;
            }
        };

        assertThrows(
                InterruptedException.class,
                () -> createLoop(2).run()
        );

        assertEquals(1, sequence.get());
        assertEquals(1, requests.size());

        assertEquals(
                List.of(
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(10)
                ),
                delays
        );
    }

    @Test
    void shouldStopWhenInterruptedBeforeExecution() {

        Thread.currentThread().interrupt();

        try {

            assertThrows(
                    InterruptedException.class,
                    () -> createLoop(1).run()
            );

            assertEquals(0, sequence.get());
            assertTrue(requests.isEmpty());
            assertTrue(delays.isEmpty());

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldStopWhenTransportIsInterrupted() {

        client = (identity, request) -> {

            throw new InterruptedException(
                    "Interrupted transport"
            );
        };

        assertThrows(
                InterruptedException.class,
                () -> createLoop(5).run()
        );

        assertEquals(1, sequence.get());
        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldLogLifecycleWithoutCredential() {

        assertThrows(
                InterruptedException.class,
                () -> createLoop(1).run()
        );

        String output = String.join("\n", logs);

        assertTrue(output.contains("Heartbeat loop started"));
        assertTrue(output.contains("Heartbeat accepted"));
        assertTrue(output.contains("Heartbeat loop stopped"));
        assertTrue(output.contains("sequence=1"));
        assertTrue(output.contains("reconciliationRequired=true"));

        assertFalse(output.contains(IDENTITY.credential()));
    }
}