package com.cloudforge.gateway.health;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.balance.BackendEligibility;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Probes the backends of the route table and decides which of them
 * may receive requests.
 *
 * <p>Every round first aligns the tracked backends with the current
 * route table: a new backend starts {@link HealthState#UNKNOWN}, a
 * removed backend is forgotten. Then each tracked backend without a
 * probe in progress is probed once on the probe threads, apart from
 * the threads that serve requests. A backend never has two probes at
 * once, so the probe work is bounded by the number of backends.
 *
 * <p>A backend becomes healthy after its first successful probe, and
 * unhealthy after {@code failureThreshold} consecutive failures. An
 * unhealthy backend becomes healthy again after
 * {@code recoveryThreshold} consecutive successes. Only healthy
 * backends are eligible.
 *
 * <p>The result of a probe applies only to the record it was started
 * for. If the backend was removed, or removed and added again, while
 * the probe ran, the result is discarded.
 */
public final class HealthMonitor implements BackendEligibility, AutoCloseable {

    private static final int PROBE_THREADS = 4;

    private final BackendRegistry registry;
    private final HealthProbe probe;
    private final HealthPolicy policy;
    private final Executor probeExecutor;
    private final Consumer<String> log;
    private final Map<Backend, Record> records = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler;
    private final ExecutorService ownedProbeExecutor;
    private volatile boolean closed;

    public HealthMonitor(
            BackendRegistry registry,
            HealthProbe probe,
            HealthPolicy policy,
            Consumer<String> log
    ) {
        this(registry, probe, policy, probeThreads(), log, true);
    }

    HealthMonitor(
            BackendRegistry registry,
            HealthProbe probe,
            HealthPolicy policy,
            Executor probeExecutor,
            Consumer<String> log
    ) {
        this(registry, probe, policy, probeExecutor, log, false);
    }

    private HealthMonitor(
            BackendRegistry registry,
            HealthProbe probe,
            HealthPolicy policy,
            Executor probeExecutor,
            Consumer<String> log,
            boolean owned
    ) {
        this.registry = Objects.requireNonNull(registry, "Backend registry is required");
        this.probe = Objects.requireNonNull(probe, "Health probe is required");
        this.policy = Objects.requireNonNull(policy, "Health policy is required");
        this.probeExecutor = Objects.requireNonNull(probeExecutor, "Probe executor is required");
        this.log = Objects.requireNonNull(log, "Log is required");
        this.ownedProbeExecutor = owned ? (ExecutorService) probeExecutor : null;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "cloudforge-gateway-health");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Starts probe rounds at the interval of the policy. */
    public void start() {

        long interval = policy.interval().toMillis();

        scheduler.scheduleWithFixedDelay(this::safeRound, 0, interval, TimeUnit.MILLISECONDS);
    }

    @Override
    public boolean isEligible(Backend backend) {
        return state(backend).filter(HealthState.HEALTHY::equals).isPresent();
    }

    /** The state of a tracked backend, empty for a backend that is not tracked. */
    public Optional<HealthState> state(Backend backend) {

        Record record = records.get(backend);

        return record == null ? Optional.empty() : Optional.of(record.state());
    }

    int trackedBackends() {
        return records.size();
    }

    /** Aligns the tracked backends with the route table and starts due probes. */
    void round() {

        if (closed) {
            return;
        }

        Set<Backend> current = new HashSet<>();
        registry.current().routes().values().forEach(current::addAll);

        records.keySet().removeIf(backend -> !current.contains(backend));

        for (Backend backend : current) {
            Record record = records.computeIfAbsent(backend, Record::new);
            if (record.claimProbe()) {
                dispatch(record);
            }
        }
    }

    private void safeRound() {
        try {
            round();
        } catch (RuntimeException exception) {
            log.accept("Health round failed: " + exception.getClass().getSimpleName());
        }
    }

    private void dispatch(Record record) {
        try {
            probeExecutor.execute(() -> {
                boolean healthy;
                try {
                    healthy = probe.check(record.backend);
                } catch (RuntimeException exception) {
                    healthy = false;
                }
                complete(record, healthy);
            });
        } catch (RejectedExecutionException exception) {
            record.releaseProbe();
        }
    }

    private void complete(Record record, boolean healthy) {

        Optional<HealthState> changed = Optional.empty();

        if (!closed && records.get(record.backend) == record) {
            changed = record.apply(healthy, policy);
        }

        record.releaseProbe();

        changed.ifPresent(state -> log.accept("Backend " + record.backend.deploymentId()
                + " at " + record.backend.authority() + " is " + state));
    }

    @Override
    public void close() {

        closed = true;
        scheduler.shutdownNow();

        if (ownedProbeExecutor != null) {
            ownedProbeExecutor.shutdownNow();
        }

        if (probe instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception exception) {
                log.accept("Health probe could not be closed: " + exception.getClass().getSimpleName());
            }
        }
    }

    private static ExecutorService probeThreads() {

        AtomicInteger counter = new AtomicInteger();

        return Executors.newFixedThreadPool(PROBE_THREADS, runnable -> {
            Thread thread = new Thread(runnable, "cloudforge-gateway-probe-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    /** The health of one backend as long as it stays in the route table. */
    private static final class Record {

        private final Backend backend;
        private HealthState state = HealthState.UNKNOWN;
        private int failures;
        private int successes;
        private boolean probing;

        private Record(Backend backend) {
            this.backend = backend;
        }

        synchronized HealthState state() {
            return state;
        }

        synchronized boolean claimProbe() {
            if (probing) {
                return false;
            }
            probing = true;
            return true;
        }

        synchronized void releaseProbe() {
            probing = false;
        }

        /** Applies a result and returns the new state if it changed. */
        synchronized Optional<HealthState> apply(boolean healthy, HealthPolicy policy) {

            HealthState before = state;

            if (healthy) {
                failures = 0;
                successes = Math.min(successes + 1, HealthPolicy.MAX_THRESHOLD);
                if (state == HealthState.UNKNOWN
                        || (state == HealthState.UNHEALTHY && successes >= policy.recoveryThreshold())) {
                    state = HealthState.HEALTHY;
                }
            } else {
                successes = 0;
                failures = Math.min(failures + 1, HealthPolicy.MAX_THRESHOLD);
                if (state != HealthState.UNHEALTHY && failures >= policy.failureThreshold()) {
                    state = HealthState.UNHEALTHY;
                }
            }

            return state == before ? Optional.empty() : Optional.of(state);
        }
    }
}
