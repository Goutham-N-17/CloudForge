package com.cloudforge.broker.metrics;

import com.cloudforge.broker.http.BrokerError;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.LongAdder;

/**
 * Counters and gauges of the broker in the Prometheus text format.
 *
 * <p>Every series exists from the start, so a zero is reported instead
 * of no data. Labels take only fixed values: no topic, group, client,
 * offset or path ever becomes a label. Counters start at zero when the
 * process starts.
 */
public final class BrokerMetrics {

    private final Map<BrokerError, LongAdder> errors = new EnumMap<>(BrokerError.class);

    private final LongAdder succeeded = new LongAdder();

    private final LongAdder failed = new LongAdder();

    private final LongAdder requestNanos = new LongAdder();

    public BrokerMetrics() {
        for (BrokerError error : BrokerError.values()) {
            errors.put(error, new LongAdder());
        }
    }

    /** Counts an error that the broker answered. */
    public void error(BrokerError error) {
        errors.get(Objects.requireNonNull(error, "Error is required")).increment();
    }

    /**
     * Counts a request below /api/v1 that held a permit.
     *
     * @param status the status of the answer, or -1 if none was sent
     * @param time   negative counts as zero
     */
    public void request(int status, Duration time) {
        if (status >= 200 && status < 400) {
            succeeded.increment();
        } else {
            failed.increment();
        }
        requestNanos.add(Math.max(0, time.toNanos()));
    }

    /** Renders every series for the given state of the broker. */
    public String render(int topics, int partitions, long unavailablePartitions, int requestsInFlight) {

        StringBuilder text = new StringBuilder(4096);

        header(text, "cloudforge_broker_errors_total", "counter", "Errors that the broker answered");
        errors.forEach((error, count) -> text.append("cloudforge_broker_errors_total{error=\"")
                .append(error.name().toLowerCase(Locale.ROOT)).append("\"} ")
                .append(count.sum()).append('\n'));

        header(text, "cloudforge_broker_requests_total", "counter",
                "Authenticated API requests by outcome; failed includes every error status");
        text.append("cloudforge_broker_requests_total{outcome=\"succeeded\"} ").append(succeeded.sum()).append('\n');
        text.append("cloudforge_broker_requests_total{outcome=\"failed\"} ").append(failed.sum()).append('\n');

        header(text, "cloudforge_broker_request_duration_seconds", "summary",
                "Time of the API requests that held a permit");
        text.append("cloudforge_broker_request_duration_seconds_count ")
                .append(succeeded.sum() + failed.sum()).append('\n');
        text.append("cloudforge_broker_request_duration_seconds_sum ")
                .append(requestNanos.sum() / 1e9).append('\n');

        header(text, "cloudforge_broker_topics", "gauge", "Topics of the broker");
        text.append("cloudforge_broker_topics ").append(topics).append('\n');

        header(text, "cloudforge_broker_partitions", "gauge", "Partitions of all topics");
        text.append("cloudforge_broker_partitions ").append(partitions).append('\n');

        header(text, "cloudforge_broker_partitions_unavailable", "gauge",
                "Partitions whose log cannot be used");
        text.append("cloudforge_broker_partitions_unavailable ").append(unavailablePartitions).append('\n');

        header(text, "cloudforge_broker_requests_in_flight", "gauge", "API requests that hold a permit");
        text.append("cloudforge_broker_requests_in_flight ").append(requestsInFlight).append('\n');

        return text.toString();
    }

    private static void header(StringBuilder text, String name, String type, String help) {
        text.append("# HELP ").append(name).append(' ').append(help).append('\n');
        text.append("# TYPE ").append(name).append(' ').append(type).append('\n');
    }
}
