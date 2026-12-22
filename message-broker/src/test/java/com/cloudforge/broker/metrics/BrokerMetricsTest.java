package com.cloudforge.broker.metrics;

import com.cloudforge.broker.http.BrokerError;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrokerMetricsTest {

    private final BrokerMetrics metrics = new BrokerMetrics();

    private static double value(String text, String series) {
        Matcher matcher = Pattern.compile("^" + Pattern.quote(series) + " (\\S+)$", Pattern.MULTILINE)
                .matcher(text);
        assertTrue(matcher.find(), series);
        return Double.parseDouble(matcher.group(1));
    }

    @Test
    void shouldReportEverySeriesAtZeroFromTheStart() {

        String text = metrics.render(0, 0, 0, 0);

        for (BrokerError error : BrokerError.values()) {
            assertEquals(0.0, value(text, "cloudforge_broker_errors_total{error=\""
                    + error.name().toLowerCase() + "\"}"));
        }
        assertEquals(0.0, value(text, "cloudforge_broker_requests_total{outcome=\"succeeded\"}"));
        assertEquals(0.0, value(text, "cloudforge_broker_requests_total{outcome=\"failed\"}"));
        assertEquals(0.0, value(text, "cloudforge_broker_request_duration_seconds_count"));
        assertEquals(0.0, value(text, "cloudforge_broker_request_duration_seconds_sum"));
        assertTrue(text.contains("# TYPE cloudforge_broker_errors_total counter\n"));
        assertTrue(text.contains("# TYPE cloudforge_broker_request_duration_seconds summary\n"));
        assertTrue(text.contains("# TYPE cloudforge_broker_topics gauge\n"));
    }

    @Test
    void shouldCountErrorsAndRequestsByOutcome() {

        metrics.error(BrokerError.TOPIC_NOT_FOUND);
        metrics.error(BrokerError.TOPIC_NOT_FOUND);
        metrics.request(200, Duration.ofMillis(100));
        metrics.request(201, Duration.ofMillis(200));
        metrics.request(404, Duration.ofMillis(300));
        metrics.request(-1, Duration.ofMillis(-50));

        String text = metrics.render(3, 12, 1, 2);

        assertEquals(2.0, value(text, "cloudforge_broker_errors_total{error=\"topic_not_found\"}"));
        assertEquals(0.0, value(text, "cloudforge_broker_errors_total{error=\"unauthorized\"}"));
        assertEquals(2.0, value(text, "cloudforge_broker_requests_total{outcome=\"succeeded\"}"));
        assertEquals(2.0, value(text, "cloudforge_broker_requests_total{outcome=\"failed\"}"));
        assertEquals(4.0, value(text, "cloudforge_broker_request_duration_seconds_count"));
        assertEquals(0.6, value(text, "cloudforge_broker_request_duration_seconds_sum"), 1e-9);
        assertEquals(3.0, value(text, "cloudforge_broker_topics"));
        assertEquals(12.0, value(text, "cloudforge_broker_partitions"));
        assertEquals(1.0, value(text, "cloudforge_broker_partitions_unavailable"));
        assertEquals(2.0, value(text, "cloudforge_broker_requests_in_flight"));

        for (String line : text.split("\n")) {
            if (!line.startsWith("#")) {
                assertTrue(line.matches("cloudforge_broker_[a-z_]+(\\{[a-z]+=\"[a-z_]+\"})? \\S+"), line);
            }
        }
    }

    @Test
    void shouldRefuseAMissingError() {
        assertThrows(NullPointerException.class, () -> metrics.error(null));
    }
}
