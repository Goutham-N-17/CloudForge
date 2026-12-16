package com.cloudforge.gateway.health;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.backend.RouteTable;
import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HealthMonitorTest {

    private static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");
    private static final RouteKey WEB = new RouteKey("demo", "web");
    private static final HealthPolicy POLICY =
            new HealthPolicy(Duration.ofSeconds(1), Duration.ofMillis(500), 3, 2);

    private final Backend first = backend(0);
    private final Backend second = backend(1);
    private final BackendRegistry registry = new BackendRegistry();
    private final Map<Backend, Boolean> answers = new ConcurrentHashMap<>();
    private final Map<Backend, AtomicInteger> probes = new ConcurrentHashMap<>();
    private final ManualExecutor executor = new ManualExecutor();
    private final List<String> logs = Collections.synchronizedList(new ArrayList<>());
    private final HealthMonitor monitor = new HealthMonitor(registry, this::answer, POLICY, executor, logs::add);

    @AfterEach
    void close() {
        monitor.close();
    }

    @Test
    void shouldStartUnknownAndIneligible() {

        routes(T0, first);
        monitor.round();

        assertEquals(Optional.of(HealthState.UNKNOWN), monitor.state(first));
        assertFalse(monitor.isEligible(first));
        assertFalse(monitor.isEligible(second));
        assertEquals(Optional.empty(), monitor.state(second));
    }

    @Test
    void shouldBecomeHealthyAfterTheFirstSuccess() {

        routes(T0, first);
        answers.put(first, true);

        probeRound();

        assertEquals(Optional.of(HealthState.HEALTHY), monitor.state(first));
        assertTrue(monitor.isEligible(first));
        assertEquals(List.of("Backend " + first.deploymentId() + " at " + first.authority() + " is HEALTHY"), logs);
    }

    @Test
    void shouldBecomeUnhealthyOnlyAfterThreeConsecutiveFailures() {

        routes(T0, first);
        answers.put(first, true);
        probeRound();

        answers.put(first, false);
        probeRound();
        probeRound();

        assertEquals(Optional.of(HealthState.HEALTHY), monitor.state(first));

        probeRound();

        assertEquals(Optional.of(HealthState.UNHEALTHY), monitor.state(first));
        assertFalse(monitor.isEligible(first));
    }

    @Test
    void shouldResetTheFailureCountAfterASuccess() {

        routes(T0, first);
        answers.put(first, true);
        probeRound();

        answers.put(first, false);
        probeRound();
        probeRound();
        answers.put(first, true);
        probeRound();
        answers.put(first, false);
        probeRound();
        probeRound();

        assertEquals(Optional.of(HealthState.HEALTHY), monitor.state(first));
    }

    @Test
    void shouldRecoverOnlyAfterTwoConsecutiveSuccesses() {

        routes(T0, first);
        answers.put(first, false);
        probeRound();
        probeRound();
        probeRound();

        assertEquals(Optional.of(HealthState.UNHEALTHY), monitor.state(first));

        answers.put(first, true);
        probeRound();

        assertEquals(Optional.of(HealthState.UNHEALTHY), monitor.state(first));

        answers.put(first, false);
        probeRound();
        answers.put(first, true);
        probeRound();

        assertEquals(Optional.of(HealthState.UNHEALTHY), monitor.state(first));

        probeRound();

        assertEquals(Optional.of(HealthState.HEALTHY), monitor.state(first));
        assertEquals(List.of(
                "Backend " + first.deploymentId() + " at " + first.authority() + " is UNHEALTHY",
                "Backend " + first.deploymentId() + " at " + first.authority() + " is HEALTHY"
        ), logs);
    }

    @Test
    void shouldStayUnknownUntilEnoughFailuresAreSeen() {

        routes(T0, first);
        answers.put(first, false);
        probeRound();
        probeRound();

        assertEquals(Optional.of(HealthState.UNKNOWN), monitor.state(first));

        probeRound();

        assertEquals(Optional.of(HealthState.UNHEALTHY), monitor.state(first));
    }

    @Test
    void shouldForgetRemovedBackends() {

        routes(T0, first, second);
        answers.put(first, true);
        answers.put(second, true);
        probeRound();

        routes(T0.plusSeconds(1), second);
        monitor.round();

        assertEquals(Optional.empty(), monitor.state(first));
        assertFalse(monitor.isEligible(first));
        assertTrue(monitor.isEligible(second));
        assertEquals(1, monitor.trackedBackends());
    }

    @Test
    void shouldNotStartASecondProbeWhileOneIsRunning() {

        routes(T0, first);
        answers.put(first, true);

        monitor.round();
        monitor.round();
        monitor.round();

        assertEquals(1, executor.pending());

        executor.runAll();
        monitor.round();

        assertEquals(1, executor.pending());
        assertEquals(1, probes.get(first).get());
    }

    @Test
    void shouldDiscardTheResultOfAProbeForARemovedBackend() {

        routes(T0, first);
        answers.put(first, true);
        monitor.round();

        routes(T0.plusSeconds(1));
        monitor.round();
        executor.runAll();

        assertEquals(Optional.empty(), monitor.state(first));
        assertTrue(logs.isEmpty());
    }

    @Test
    void shouldDiscardALateResultWhenTheBackendWasRemovedAndAddedAgain() {

        HealthMonitor strict = new HealthMonitor(registry, this::answer,
                new HealthPolicy(Duration.ofSeconds(1), Duration.ofMillis(500), 1, 2), executor, logs::add);

        routes(T0, first);
        answers.put(first, false);
        strict.round();
        Runnable lateFailure = executor.take();

        routes(T0.plusSeconds(1));
        strict.round();
        routes(T0.plusSeconds(2), first);
        strict.round();

        lateFailure.run();

        assertEquals(Optional.of(HealthState.UNKNOWN), strict.state(first));
        assertTrue(logs.isEmpty());

        answers.put(first, true);
        executor.runAll();

        assertEquals(Optional.of(HealthState.HEALTHY), strict.state(first));
        strict.close();
    }

    @Test
    void shouldTreatAFailingProbeAsAFailure() {

        HealthMonitor throwing = new HealthMonitor(registry, backend -> {
            throw new IllegalStateException("probe broke");
        }, new HealthPolicy(Duration.ofSeconds(1), Duration.ofMillis(500), 1, 1), Runnable::run, logs::add);

        routes(T0, first);
        throwing.round();

        assertEquals(Optional.of(HealthState.UNHEALTHY), throwing.state(first));
        throwing.close();
    }

    @Test
    void shouldReleaseTheProbeWhenTheExecutorRefusesIt() {

        AtomicInteger offered = new AtomicInteger();
        Executor refusingOnce = task -> {
            if (offered.incrementAndGet() == 1) {
                throw new RejectedExecutionException();
            }
            task.run();
        };
        HealthMonitor refused = new HealthMonitor(registry, this::answer, POLICY, refusingOnce, logs::add);

        routes(T0, first);
        answers.put(first, true);
        refused.round();

        assertEquals(Optional.of(HealthState.UNKNOWN), refused.state(first));

        refused.round();

        assertTrue(refused.isEligible(first));
        refused.close();
    }

    @Test
    void shouldStopProbingWhenClosed() {

        routes(T0, first);
        answers.put(first, true);
        monitor.round();
        monitor.close();
        executor.runAll();
        monitor.round();

        assertEquals(Optional.of(HealthState.UNKNOWN), monitor.state(first));
        assertEquals(0, executor.pending());
    }

    @Test
    void shouldProbeOnItsOwnScheduleOnceStarted() throws Exception {

        CountDownLatch healthy = new CountDownLatch(1);
        HealthMonitor scheduled = new HealthMonitor(registry, backend -> true,
                new HealthPolicy(Duration.ofMillis(50), Duration.ofMillis(50), 3, 2), message -> healthy.countDown());

        routes(T0, first);

        try {
            scheduled.start();
            assertTrue(healthy.await(10, TimeUnit.SECONDS));
            assertTrue(scheduled.isEligible(first));
        } finally {
            scheduled.close();
        }
    }

    @Test
    void shouldValidateThePolicy() {

        assertThrows(IllegalArgumentException.class,
                () -> new HealthPolicy(Duration.ZERO, Duration.ofMillis(1), 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new HealthPolicy(Duration.ofSeconds(1), Duration.ofSeconds(2), 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new HealthPolicy(Duration.ofSeconds(1), Duration.ZERO, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new HealthPolicy(Duration.ofSeconds(1), Duration.ofMillis(500), 0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new HealthPolicy(Duration.ofSeconds(1), Duration.ofMillis(500), 3, 11));
    }

    private boolean answer(Backend backend) {
        probes.computeIfAbsent(backend, key -> new AtomicInteger()).incrementAndGet();
        return answers.getOrDefault(backend, false);
    }

    private void probeRound() {
        monitor.round();
        executor.runAll();
    }

    private void routes(Instant generatedAt, Backend... backends) {
        registry.replace(new RouteTable(generatedAt,
                backends.length == 0 ? Map.of() : Map.of(WEB, List.of(backends))));
    }

    private static Backend backend(int index) {
        return new Backend(UUID.randomUUID(), 18081 + index, T0.plusSeconds(index));
    }

    /** Runs submitted probes only when the test says so. */
    private static final class ManualExecutor implements Executor {

        private final Queue<Runnable> tasks = new ArrayDeque<>();

        @Override
        public synchronized void execute(Runnable task) {
            tasks.add(task);
        }

        synchronized int pending() {
            return tasks.size();
        }

        synchronized Runnable take() {
            return tasks.remove();
        }

        void runAll() {
            Runnable task;
            while ((task = poll()) != null) {
                task.run();
            }
        }

        private synchronized Runnable poll() {
            return tasks.poll();
        }
    }
}
