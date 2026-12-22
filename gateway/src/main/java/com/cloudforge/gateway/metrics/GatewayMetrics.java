package com.cloudforge.gateway.metrics;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.RouteTable;
import com.cloudforge.gateway.health.HealthState;
import com.cloudforge.gateway.http.GatewayError;
import com.cloudforge.gateway.proxy.ForwardOutcome;

import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Counters and gauges of the gateway in the Prometheus text format.
 *
 * <p>Every series exists from the start, so a zero is reported instead
 * of no data. Labels take only the names of enums: no route, path,
 * client address or deployment ever becomes a label. Counters start at
 * zero when the process starts.
 */
public final class GatewayMetrics {

    private final Map<GatewayError, LongAdder> errors = new EnumMap<>(GatewayError.class);

    private final Map<ForwardOutcome, LongAdder> forwarded = new EnumMap<>(ForwardOutcome.class);

    private final LongAdder forwardNanos = new LongAdder();

    public GatewayMetrics() {
        for (GatewayError error : GatewayError.values()) {
            errors.put(error, new LongAdder());
        }
        for (ForwardOutcome outcome : ForwardOutcome.values()) {
            forwarded.put(outcome, new LongAdder());
        }
    }

    /** Counts an error that the gateway answered itself. */
    public void error(GatewayError error) {
        errors.get(Objects.requireNonNull(error, "Error is required")).increment();
    }

    /** Counts a forwarded request; a negative time counts as zero. */
    public void forwarded(ForwardOutcome outcome, Duration time) {
        forwarded.get(Objects.requireNonNull(outcome, "Outcome is required")).increment();
        forwardNanos.add(Math.max(0, time.toNanos()));
    }

    /**
     * Renders every series.
     *
     * @param routes            the current route table
     * @param health            what the gateway has seen of a backend;
     *                          empty for a backend without a record
     * @param requestsInFlight  routed requests that hold a permit
     */
    public String render(
            Supplier<RouteTable> routes,
            Function<Backend, Optional<HealthState>> health,
            IntSupplier requestsInFlight
    ) {
        RouteTable table = routes.get();
        Map<HealthState, Integer> backends = new EnumMap<>(HealthState.class);

        for (HealthState state : HealthState.values()) {
            backends.put(state, 0);
        }
        for (List<Backend> route : table.routes().values()) {
            for (Backend backend : route) {
                backends.merge(health.apply(backend).orElse(HealthState.UNKNOWN), 1, Integer::sum);
            }
        }

        StringBuilder text = new StringBuilder(4096);

        header(text, "cloudforge_gateway_errors_total", "counter",
                "Errors that the gateway answered itself");
        errors.forEach((error, count) -> sample(text, "cloudforge_gateway_errors_total",
                "error", error.name(), count.sum()));

        header(text, "cloudforge_gateway_forwarded_total", "counter",
                "Requests forwarded to a backend, by outcome");
        forwarded.forEach((outcome, count) -> sample(text, "cloudforge_gateway_forwarded_total",
                "outcome", outcome.name(), count.sum()));

        long count = forwarded.values().stream().mapToLong(LongAdder::sum).sum();
        header(text, "cloudforge_gateway_forward_duration_seconds", "summary",
                "Time of the requests forwarded to a backend");
        text.append("cloudforge_gateway_forward_duration_seconds_count ").append(count).append('\n');
        text.append("cloudforge_gateway_forward_duration_seconds_sum ")
                .append(forwardNanos.sum() / 1e9).append('\n');

        header(text, "cloudforge_gateway_routes", "gauge", "Routes in the current route table");
        text.append("cloudforge_gateway_routes ").append(table.routes().size()).append('\n');

        header(text, "cloudforge_gateway_backends", "gauge",
                "Backends of the current routes by what the gateway has seen of them");
        backends.forEach((state, number) -> sample(text, "cloudforge_gateway_backends",
                "state", state.name(), number));

        header(text, "cloudforge_gateway_requests_in_flight", "gauge",
                "Routed requests that the gateway is handling");
        text.append("cloudforge_gateway_requests_in_flight ")
                .append(requestsInFlight.getAsInt()).append('\n');

        return text.toString();
    }

    private static void header(StringBuilder text, String name, String type, String help) {
        text.append("# HELP ").append(name).append(' ').append(help).append('\n');
        text.append("# TYPE ").append(name).append(' ').append(type).append('\n');
    }

    private static void sample(StringBuilder text, String name, String label, String value, long number) {
        text.append(name).append('{').append(label).append("=\"")
                .append(value.toLowerCase(Locale.ROOT)).append("\"} ")
                .append(number).append('\n');
    }
}
