package com.cloudforge.gateway.backend;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Reads the routes at a fixed delay and installs every valid answer.
 *
 * <p>Polls run one at a time on one thread. A failed poll keeps the
 * routes in use. The first failure of a series and the recovery are
 * logged, not every failed poll.
 */
public final class RoutePoller implements AutoCloseable {

    private final RouteSource source;
    private final BackendRegistry registry;
    private final Consumer<String> log;
    private final ScheduledExecutorService scheduler;

    private volatile boolean failing;

    public RoutePoller(RouteSource source, BackendRegistry registry, Consumer<String> log) {
        this.source = Objects.requireNonNull(source, "Route source is required");
        this.registry = Objects.requireNonNull(registry, "Backend registry is required");
        this.log = Objects.requireNonNull(log, "Log is required");
        this.scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "cloudforge-gateway-routes");
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Polls at once and then with the given delay between polls. */
    public void start(Duration interval) {

        Objects.requireNonNull(interval, "Interval is required");

        if (interval.isNegative() || interval.isZero()) {
            throw new IllegalArgumentException("Interval must be positive");
        }

        scheduler.scheduleWithFixedDelay(this::pollQuietly, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Reads and installs the routes once.
     *
     * @return whether a new table was installed
     */
    public boolean poll() throws InterruptedException {

        RouteTable table;

        try {
            table = source.fetch();
        } catch (RouteFetchException exception) {
            if (!failing) {
                failing = true;
                log.accept("Route update failed, keeping the current routes: " + exception.getMessage());
            }
            return false;
        }

        if (failing) {
            failing = false;
            log.accept("Route updates recovered");
        }

        RouteTable previous = registry.current();

        if (!registry.replace(table)) {
            log.accept("Route answer ignored: older than the routes in use");
            return false;
        }

        if (!previous.sameRoutes(table)) {
            log.accept("Routes updated: " + table.routes().size() + " routes, "
                    + table.backendCount() + " backends");
        }

        return true;
    }

    @Override
    public void close() {

        scheduler.shutdownNow();

        if (source instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception exception) {
                log.accept("Route source could not be closed: " + exception.getClass().getSimpleName());
            }
        }
    }

    private void pollQuietly() {
        try {
            poll();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException exception) {
            // A scheduled task that throws is never run again.
            log.accept("Route update failed: " + exception.getClass().getSimpleName());
        }
    }
}
