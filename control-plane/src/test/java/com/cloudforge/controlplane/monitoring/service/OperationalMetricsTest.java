package com.cloudforge.controlplane.monitoring.service;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class OperationalMetricsTest {

    private static final Set<String> NAMES = Set.of(
            OperationalMetrics.COMMAND_RESULTS,
            OperationalMetrics.COMMAND_DURATION,
            OperationalMetrics.PROVISIONING_ATTEMPTS,
            OperationalMetrics.PROVISIONING_DURATION
    );

    private SimpleMeterRegistry registry;

    private OperationalMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new OperationalMetrics(registry);
    }

    @Test
    void shouldRegisterEverySeriesAtZeroWithBoundedLabels() {

        int types = CommandType.values().length;
        int reasons = ManagedServerException.Reason.values().length;

        assertThat(meters(OperationalMetrics.COMMAND_RESULTS))
                .isEqualTo(types * 2);
        assertThat(meters(OperationalMetrics.COMMAND_DURATION))
                .isEqualTo(types * 2);
        assertThat(meters(OperationalMetrics.PROVISIONING_ATTEMPTS))
                .isEqualTo(2 * (1 + reasons));
        assertThat(meters(OperationalMetrics.PROVISIONING_DURATION))
                .isEqualTo(4);

        for (Meter meter : registry.getMeters()) {
            if (!NAMES.contains(meter.getId().getName())) {
                // Buckets that the registry derives from the timers.
                continue;
            }
            for (Tag tag : meter.getId().getTags()) {
                assertThat(tag.getValue()).matches("[a-z_]+");
            }
        }

        assertThat(registry.get(OperationalMetrics.COMMAND_RESULTS)
                .counters())
                .allSatisfy(counter ->
                        assertThat(counter.count()).isZero());
    }

    @Test
    void shouldRecordCommandResultAndDuration() {

        metrics.commandCompleted(
                CommandType.WORKLOAD_STOP,
                CommandAttemptStatus.FAILED,
                Duration.ofMillis(2500)
        );

        assertThat(registry.get(OperationalMetrics.COMMAND_RESULTS)
                .tag("type", "workload_stop")
                .tag("outcome", "failed")
                .counter()
                .count()).isEqualTo(1.0);
        assertThat(registry.get(OperationalMetrics.COMMAND_DURATION)
                .tag("type", "workload_stop")
                .tag("outcome", "failed")
                .timer()
                .totalTime(TimeUnit.MILLISECONDS)).isEqualTo(2500.0);
        assertThat(registry.get(OperationalMetrics.COMMAND_RESULTS)
                .tag("type", "workload_stop")
                .tag("outcome", "succeeded")
                .counter()
                .count()).isZero();
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {"CLAIMED", "LEASE_EXPIRED", "CANCELLED"}
    )
    void shouldIgnoreStatusesThatNoResultCarries(
            CommandAttemptStatus status
    ) {

        metrics.commandCompleted(
                CommandType.NO_OP,
                status,
                Duration.ofSeconds(1)
        );

        assertThat(registry.get(OperationalMetrics.COMMAND_RESULTS)
                .counters())
                .allSatisfy(counter ->
                        assertThat(counter.count()).isZero());
        assertThat(meters(OperationalMetrics.COMMAND_RESULTS))
                .isEqualTo(CommandType.values().length * 2);
    }

    @Test
    void shouldRecordSucceededAndFailedProvisioningAttempts() {

        metrics.provisioningAttempt(false, null, Duration.ofMillis(300));
        metrics.provisioningAttempt(
                true,
                ManagedServerException.Reason.SERVER_UNAVAILABLE,
                Duration.ofMillis(40)
        );
        metrics.provisioningAttempt(
                true,
                ManagedServerException.Reason.SERVER_UNAVAILABLE,
                Duration.ofMillis(-5)
        );

        assertThat(attempts("provision", "succeeded", "none"))
                .isEqualTo(1.0);
        assertThat(attempts("delete", "failed", "server_unavailable"))
                .isEqualTo(2.0);
        assertThat(attempts("delete", "succeeded", "none")).isZero();
        assertThat(registry.get(OperationalMetrics.PROVISIONING_DURATION)
                .tag("operation", "delete")
                .tag("outcome", "failed")
                .timer()
                .totalTime(TimeUnit.MILLISECONDS)).isEqualTo(40.0);
        assertThat(meters(OperationalMetrics.PROVISIONING_ATTEMPTS))
                .isEqualTo(2 * (1
                        + ManagedServerException.Reason.values().length));
    }

    private double attempts(String operation, String outcome, String reason) {
        return registry.get(OperationalMetrics.PROVISIONING_ATTEMPTS)
                .tag("operation", operation)
                .tag("outcome", outcome)
                .tag("reason", reason)
                .counter()
                .count();
    }

    private long meters(String name) {
        return registry.getMeters().stream()
                .filter(meter -> meter.getId().getName().equals(name))
                .count();
    }
}
