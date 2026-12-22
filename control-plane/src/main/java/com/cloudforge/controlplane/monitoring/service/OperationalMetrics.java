package com.cloudforge.controlplane.monitoring.service;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Counters and timers of operations that finished.
 *
 * Every series is registered at startup, so a zero is reported
 * instead of no data. Labels take only the values of enums: no
 * identifier, name, token or path ever becomes a label.
 */
@Component
public class OperationalMetrics {

    static final String COMMAND_RESULTS = "cloudforge.command.results";

    static final String COMMAND_DURATION = "cloudforge.command.duration";

    static final String PROVISIONING_ATTEMPTS =
            "cloudforge.provisioning.attempts";

    static final String PROVISIONING_DURATION =
            "cloudforge.provisioning.attempt.duration";

    /** Buckets of the command duration, from creation to result. */
    static final Duration[] COMMAND_BUCKETS = {
            Duration.ofSeconds(1),
            Duration.ofSeconds(5),
            Duration.ofSeconds(15),
            Duration.ofSeconds(30),
            Duration.ofMinutes(1),
            Duration.ofMinutes(2),
            Duration.ofMinutes(5)
    };

    /** Buckets of one attempt on the managed server. */
    static final Duration[] PROVISIONING_BUCKETS = {
            Duration.ofMillis(100),
            Duration.ofMillis(500),
            Duration.ofSeconds(1),
            Duration.ofSeconds(5),
            Duration.ofSeconds(15),
            Duration.ofSeconds(60)
    };

    private static final CommandAttemptStatus[] RESULTS = {
            CommandAttemptStatus.SUCCEEDED,
            CommandAttemptStatus.FAILED
    };

    private static final String SUCCEEDED = "succeeded";

    private static final String FAILED = "failed";

    private static final String NO_REASON = "none";

    private final Map<String, Counter> counters = new HashMap<>();

    private final Map<String, Timer> timers = new HashMap<>();

    public OperationalMetrics(MeterRegistry registry) {

        for (CommandType type : CommandType.values()) {
            for (CommandAttemptStatus result : RESULTS) {
                String key = key(type.name(), result.name());
                counters.put(key, Counter.builder(COMMAND_RESULTS)
                        .description("Command results reported by"
                                + " the Node Agents")
                        .tag("type", label(type.name()))
                        .tag("outcome", label(result.name()))
                        .register(registry));
                timers.put(key, Timer.builder(COMMAND_DURATION)
                        .description("Time from the creation of a"
                                + " command to its reported result")
                        .tag("type", label(type.name()))
                        .tag("outcome", label(result.name()))
                        .serviceLevelObjectives(COMMAND_BUCKETS)
                        .register(registry));
            }
        }

        for (String operation : new String[] {"provision", "delete"}) {
            counters.put(
                    key(operation, SUCCEEDED, NO_REASON),
                    attempts(registry, operation, SUCCEEDED, NO_REASON)
            );
            for (ManagedServerException.Reason reason
                    : ManagedServerException.Reason.values()) {
                counters.put(
                        key(operation, FAILED, reason.name()),
                        attempts(
                                registry,
                                operation,
                                FAILED,
                                label(reason.name())
                        )
                );
            }
            for (String outcome : new String[] {SUCCEEDED, FAILED}) {
                timers.put(
                        key(operation, outcome),
                        Timer.builder(PROVISIONING_DURATION)
                                .description("Time of one attempt on"
                                        + " the managed server")
                                .tag("operation", operation)
                                .tag("outcome", outcome)
                                .serviceLevelObjectives(
                                        PROVISIONING_BUCKETS
                                )
                                .register(registry)
                );
            }
        }
    }

    /**
     * Records a result that a Node Agent reported for the first
     * time. Results other than succeeded and failed are ignored.
     *
     * @param sinceCreation time from the creation of the command to
     *                      its result; negative counts as zero
     */
    public void commandCompleted(
            CommandType type,
            CommandAttemptStatus result,
            Duration sinceCreation
    ) {
        String key = key(type.name(), result.name());
        Counter counter = counters.get(key);

        if (counter == null) {
            return;
        }

        counter.increment();
        timers.get(key).record(atLeastZero(sinceCreation));
    }

    /**
     * Records an attempt whose result was saved.
     *
     * @param failure the reason of a failed attempt, or null if it
     *                succeeded
     */
    public void provisioningAttempt(
            boolean deletion,
            ManagedServerException.Reason failure,
            Duration duration
    ) {
        String operation = deletion ? "delete" : "provision";
        String outcome = failure == null ? SUCCEEDED : FAILED;

        counters.get(key(
                operation,
                outcome,
                failure == null ? NO_REASON : failure.name()
        )).increment();
        timers.get(key(operation, outcome))
                .record(atLeastZero(duration));
    }

    private static Counter attempts(
            MeterRegistry registry,
            String operation,
            String outcome,
            String reason
    ) {
        return Counter.builder(PROVISIONING_ATTEMPTS)
                .description("Attempts on the managed server whose"
                        + " result was saved")
                .tag("operation", operation)
                .tag("outcome", outcome)
                .tag("reason", reason)
                .register(registry);
    }

    private static Duration atLeastZero(Duration duration) {
        return duration.isNegative() ? Duration.ZERO : duration;
    }

    private static String label(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static String key(String... parts) {
        return String.join("/", parts);
    }
}
