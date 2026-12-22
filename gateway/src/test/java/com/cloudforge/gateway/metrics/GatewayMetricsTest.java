package com.cloudforge.gateway.metrics;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.RouteTable;
import com.cloudforge.gateway.health.HealthState;
import com.cloudforge.gateway.http.GatewayError;
import com.cloudforge.gateway.proxy.ForwardOutcome;
import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GatewayMetricsTest {

    private static final Instant CREATED = Instant.parse("2026-12-15T10:00:00Z");

    private final GatewayMetrics metrics = new GatewayMetrics();

    private String render() {
        return metrics.render(() -> RouteTable.EMPTY, backend -> Optional.empty(), () -> 0);
    }

    private static double value(String text, String series) {
        Matcher matcher = Pattern.compile("^" + Pattern.quote(series) + " (\\S+)$", Pattern.MULTILINE)
                .matcher(text);
        assertTrue(matcher.find(), series);
        return Double.parseDouble(matcher.group(1));
    }

    @Test
    void shouldReportEverySeriesAtZeroFromTheStart() {

        String text = render();

        for (GatewayError error : GatewayError.values()) {
            assertEquals(0.0, value(text, "cloudforge_gateway_errors_total{error=\""
                    + error.name().toLowerCase() + "\"}"));
        }
        for (ForwardOutcome outcome : ForwardOutcome.values()) {
            assertEquals(0.0, value(text, "cloudforge_gateway_forwarded_total{outcome=\""
                    + outcome.name().toLowerCase() + "\"}"));
        }
        for (HealthState state : HealthState.values()) {
            assertEquals(0.0, value(text, "cloudforge_gateway_backends{state=\""
                    + state.name().toLowerCase() + "\"}"));
        }
        assertEquals(0.0, value(text, "cloudforge_gateway_forward_duration_seconds_count"));
        assertEquals(0.0, value(text, "cloudforge_gateway_forward_duration_seconds_sum"));
        assertEquals(0.0, value(text, "cloudforge_gateway_routes"));
        assertEquals(0.0, value(text, "cloudforge_gateway_requests_in_flight"));

        assertTrue(text.contains("# TYPE cloudforge_gateway_errors_total counter\n"));
        assertTrue(text.contains("# TYPE cloudforge_gateway_forward_duration_seconds summary\n"));
        assertTrue(text.contains("# TYPE cloudforge_gateway_backends gauge\n"));
    }

    @Test
    void shouldCountErrorsAndForwardedRequests() {

        metrics.error(GatewayError.RATE_LIMITED);
        metrics.error(GatewayError.RATE_LIMITED);
        metrics.error(GatewayError.NO_HEALTHY_BACKEND);
        metrics.forwarded(ForwardOutcome.COMPLETED, Duration.ofMillis(250));
        metrics.forwarded(ForwardOutcome.BACKEND_TIMEOUT, Duration.ofMillis(750));
        metrics.forwarded(ForwardOutcome.COMPLETED, Duration.ofMillis(-3));

        String text = render();

        assertEquals(2.0, value(text, "cloudforge_gateway_errors_total{error=\"rate_limited\"}"));
        assertEquals(1.0, value(text, "cloudforge_gateway_errors_total{error=\"no_healthy_backend\"}"));
        assertEquals(0.0, value(text, "cloudforge_gateway_errors_total{error=\"route_not_found\"}"));
        assertEquals(2.0, value(text, "cloudforge_gateway_forwarded_total{outcome=\"completed\"}"));
        assertEquals(1.0, value(text, "cloudforge_gateway_forwarded_total{outcome=\"backend_timeout\"}"));
        assertEquals(3.0, value(text, "cloudforge_gateway_forward_duration_seconds_count"));
        assertEquals(1.0, value(text, "cloudforge_gateway_forward_duration_seconds_sum"), 1e-9);
    }

    @Test
    void shouldReportBackendsByHealthAndRequestsInFlight() {

        Backend healthy = new Backend(UUID.randomUUID(), 18081, CREATED);
        Backend unhealthy = new Backend(UUID.randomUUID(), 18082, CREATED.plusSeconds(1));
        Backend unseen = new Backend(UUID.randomUUID(), 18083, CREATED.plusSeconds(2));
        RouteTable table = new RouteTable(CREATED, Map.of(
                new RouteKey("shop", "web"), List.of(healthy, unhealthy),
                new RouteKey("shop", "api"), List.of(unseen)
        ));

        String text = metrics.render(
                () -> table,
                backend -> backend.equals(healthy) ? Optional.of(HealthState.HEALTHY)
                        : backend.equals(unhealthy) ? Optional.of(HealthState.UNHEALTHY)
                        : Optional.empty(),
                () -> 3
        );

        assertEquals(2.0, value(text, "cloudforge_gateway_routes"));
        assertEquals(1.0, value(text, "cloudforge_gateway_backends{state=\"healthy\"}"));
        assertEquals(1.0, value(text, "cloudforge_gateway_backends{state=\"unhealthy\"}"));
        assertEquals(1.0, value(text, "cloudforge_gateway_backends{state=\"unknown\"}"));
        assertEquals(3.0, value(text, "cloudforge_gateway_requests_in_flight"));

        // No route, deployment or port becomes part of a series.
        assertFalse(text.contains("shop"));
        assertFalse(text.contains(healthy.deploymentId().toString()));
        assertFalse(text.contains("18081"));
        for (String line : text.split("\n")) {
            if (!line.startsWith("#")) {
                assertTrue(line.matches("cloudforge_gateway_[a-z_]+(\\{[a-z]+=\"[a-z_]+\"})? \\S+"), line);
            }
        }
    }

    @Test
    void shouldRefuseMissingValues() {
        assertThrows(NullPointerException.class, () -> metrics.error(null));
        assertThrows(NullPointerException.class, () -> metrics.forwarded(null, Duration.ZERO));
    }
}
