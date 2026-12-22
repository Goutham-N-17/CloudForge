package com.cloudforge.controlplane.monitoring.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.controlplane.config.StorageProperties;
import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.workload.domain.DesiredWorkloadState;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Gauges of the state of the platform, sampled from the platform
 * database in one read-only snapshot.
 *
 * Until the first sample succeeds every gauge reports NaN, which
 * Prometheus shows as no data, not as zero. A failed sample keeps
 * the last values; the time of the last success shows their age.
 */
@Component
public class OperationalStateSampler {

    static final String NODES = "cloudforge.nodes";

    static final String COMMANDS = "cloudforge.commands";

    static final String WORKLOADS = "cloudforge.workloads";

    static final String MANAGED_DATABASES = "cloudforge.managed.databases";

    static final String STORAGE_CAPACITY = "cloudforge.storage.capacity";

    static final String STORAGE_RESERVED = "cloudforge.storage.reserved";

    static final String SAMPLED_AT = "cloudforge.state.sampled.at";

    static final String SAMPLES = "cloudforge.state.samples";

    /** Observed state of a workload that has not reported yet. */
    static final String NOT_OBSERVED = "none";

    private static final Logger LOGGER = LoggerFactory.getLogger(
            OperationalStateSampler.class
    );

    private final JdbcTemplate jdbc;

    private final TransactionTemplate snapshot;

    private final Clock clock;

    private final long capacityBytes;

    /** Values read by the gauges; the keys never change. */
    private final Map<String, Value> values = new LinkedHashMap<>();

    private final Counter succeeded;

    private final Counter failed;

    /** Whether the last sample failed, so an outage is logged once. */
    private volatile boolean failing;

    public OperationalStateSampler(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            Clock clock,
            StorageProperties storage,
            MeterRegistry registry
    ) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.capacityBytes = storage.capacityBytes();

        this.snapshot = new TransactionTemplate(transactionManager);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(
                TransactionDefinition.ISOLATION_REPEATABLE_READ
        );
        snapshot.setTimeout(10);

        for (NodeStatus status : NodeStatus.values()) {
            gauge(registry, NODES, "Nodes by status", "", status.name());
        }
        for (CommandStatus status : CommandStatus.values()) {
            gauge(registry, COMMANDS, "Commands by status", "",
                    status.name());
        }
        for (DesiredWorkloadState desired
                : DesiredWorkloadState.values()) {
            gauge(registry, WORKLOADS, "Workloads by desired and"
                    + " observed state", "", desired.name(),
                    NOT_OBSERVED);
            for (WorkloadState observed : WorkloadState.values()) {
                gauge(registry, WORKLOADS, "Workloads by desired and"
                        + " observed state", "", desired.name(),
                        observed.name());
            }
        }
        for (ManagedDatabaseStatus status
                : ManagedDatabaseStatus.values()) {
            gauge(registry, MANAGED_DATABASES, "Managed databases by"
                    + " status", "", status.name());
        }
        gauge(registry, STORAGE_CAPACITY, "Capacity that managed"
                + " databases may reserve", "bytes");
        gauge(registry, STORAGE_RESERVED, "Capacity reserved by"
                + " managed databases that are not deleted", "bytes");
        gauge(registry, SAMPLED_AT, "Time of the last successful"
                + " sample, since the epoch", "seconds");

        this.succeeded = samples(registry, "succeeded");
        this.failed = samples(registry, "failed");
    }

    /**
     * Reads the state once and updates every gauge.
     *
     * @return false if the database could not be read; the gauges
     *         keep their last values
     */
    public boolean sampleOnce() {

        Map<String, Double> sample;

        try {
            sample = snapshot.execute(status -> read());
        } catch (DataAccessException | TransactionException exception) {
            failed.increment();
            if (!failing) {
                LOGGER.warn(
                        "State of the platform cannot be sampled:"
                                + " exception={}",
                        exception.getClass().getSimpleName()
                );
            }
            failing = true;
            return false;
        }

        // Keys outside the known series, which the constraints of
        // the database exclude, are ignored.
        values.forEach((key, value) ->
                value.set(sample.getOrDefault(key, 0.0)));

        if (failing) {
            LOGGER.info("State of the platform can be sampled again");
        }
        failing = false;
        succeeded.increment();
        return true;
    }

    private Map<String, Double> read() {

        Map<String, Double> sample = new HashMap<>();

        count(sample, NODES,
                "SELECT status, NULL, COUNT(*) FROM nodes"
                        + " GROUP BY status");
        count(sample, COMMANDS,
                "SELECT status, NULL, COUNT(*) FROM commands"
                        + " GROUP BY status");
        count(sample, WORKLOADS,
                "SELECT desired_state, COALESCE(observed_state, '"
                        + NOT_OBSERVED + "'), COUNT(*) FROM workloads"
                        + " GROUP BY 1, 2");
        count(sample, MANAGED_DATABASES,
                "SELECT status, NULL, COUNT(*) FROM managed_databases"
                        + " GROUP BY status");

        Long reserved = jdbc.queryForObject(
                "SELECT COALESCE(SUM(requested_bytes), 0)"
                        + " FROM storage_allocations"
                        + " WHERE status <> 'RELEASED'",
                Long.class
        );

        sample.put(key(STORAGE_CAPACITY, null, null),
                (double) capacityBytes);
        sample.put(key(STORAGE_RESERVED, null, null),
                reserved == null ? 0.0 : reserved);
        sample.put(key(SAMPLED_AT, null, null), clock.millis() / 1000.0);

        return sample;
    }

    private void count(
            Map<String, Double> sample,
            String name,
            String sql
    ) {
        List<Map.Entry<String, Double>> rows = jdbc.query(
                sql,
                (row, index) -> Map.entry(
                        key(name, row.getString(1), row.getString(2)),
                        (double) row.getLong(3)
                )
        );
        rows.forEach(row -> sample.put(row.getKey(), row.getValue()));
    }

    private void gauge(
            MeterRegistry registry,
            String name,
            String description,
            String unit,
            String... labels
    ) {
        Value value = new Value();
        Gauge.Builder<Value> builder = Gauge
                .builder(name, value, Value::get)
                .description(description)
                .strongReference(true);

        if (!unit.isEmpty()) {
            builder.baseUnit(unit);
        }
        if (name.equals(WORKLOADS)) {
            builder.tag("desired", label(labels[0]))
                    .tag("observed", label(labels[1]));
        } else if (labels.length == 1) {
            builder.tag("status", label(labels[0]));
        }

        builder.register(registry);
        values.put(
                key(name,
                        labels.length > 0 ? labels[0] : null,
                        labels.length > 1 ? labels[1] : null),
                value
        );
    }

    private static Counter samples(MeterRegistry registry, String outcome) {
        return Counter.builder(SAMPLES)
                .description("Samples of the state of the platform")
                .tag("outcome", outcome)
                .register(registry);
    }

    private static String label(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private static String key(String name, String first, String second) {
        return name + "/" + first + "/" + second;
    }

    /** A value that one thread writes and scrapes read. */
    private static final class Value {

        private volatile double current = Double.NaN;

        double get() {
            return current;
        }

        void set(double next) {
            current = next;
        }
    }
}
