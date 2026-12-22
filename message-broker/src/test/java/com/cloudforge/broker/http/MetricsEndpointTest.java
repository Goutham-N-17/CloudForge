package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.metrics.BrokerMetrics;
import com.cloudforge.broker.model.ResourceName;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class MetricsEndpointTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC);

    private static final String ADMIN_TOKEN = "admin-token-for-metrics-tests";

    private static final String CLIENT_TOKEN = "client-token-for-metrics-tests";

    private static final String MONITORING_TOKEN = "Kq3_monitoring-token.for~tests";

    private static final BrokerAuthenticator AUTHENTICATOR = new BrokerAuthenticator(
            Optional.of(TokenHash.of(ADMIN_TOKEN)),
            Map.of(new ResourceName("billing"), TokenHash.of(CLIENT_TOKEN)));

    /** Answers GET /api/v1/ping with 200 and knows nothing else. */
    private static final ApiDispatcher PING = (exchange, principal, segments) -> {
        if (!segments.equals(List.of("ping"))) {
            return false;
        }
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
        return true;
    };

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final List<String> logs = new CopyOnWriteArrayList<>();

    private final BrokerMetrics metrics = new BrokerMetrics();

    private BrokerServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.close();
        }
    }

    private void start(Map<String, String> environment) throws IOException {
        ErrorResponses errors = new ErrorResponses(CLOCK, metrics::error);
        MetricsEndpoint endpoint = MetricsEndpoint.fromEnvironment(
                environment,
                inFlight -> metrics.render(2, 8, 0, inFlight),
                errors);
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), 2, AUTHENTICATOR, PING,
                errors, logs::add, Duration.ZERO, () -> 0, Optional.of(endpoint), metrics::request);
    }

    private void startWithToken() throws IOException {
        start(Map.of(MetricsEndpoint.TOKEN_HASH, TokenHash.of(MONITORING_TOKEN).hex()));
    }

    private HttpResponse<String> send(String method, String path, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + server.address().getPort() + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertRefused(HttpResponse<String> response) throws IOException {
        assertEquals(401, response.statusCode());
        assertEquals("Bearer", response.headers().firstValue("WWW-Authenticate").orElseThrow());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("UNAUTHORIZED", body.get("code").asText());
        assertEquals(4, body.size());
    }

    @Test
    void shouldServeTheMetricsOnlyForTheMonitoringToken() throws Exception {

        startWithToken();

        HttpResponse<String> response = send("GET", MetricsEndpoint.PATH, MONITORING_TOKEN);

        assertEquals(200, response.statusCode());
        assertEquals(MetricsEndpoint.CONTENT_TYPE, response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertTrue(response.body().contains("cloudforge_broker_topics 2\n"));
        assertTrue(response.body().contains("cloudforge_broker_partitions 8\n"));

        for (String token : new String[] {null, "wrong", ADMIN_TOKEN, CLIENT_TOKEN}) {
            assertRefused(send("GET", MetricsEndpoint.PATH, token));
        }

        assertEquals(405, send("POST", MetricsEndpoint.PATH, MONITORING_TOKEN).statusCode());
        assertEquals(200, send("HEAD", MetricsEndpoint.PATH, MONITORING_TOKEN).statusCode());
    }

    @Test
    void shouldGrantNoApiAccessWithTheMonitoringToken() throws Exception {

        startWithToken();

        assertRefused(send("GET", "/api/v1/ping", MONITORING_TOKEN));
        assertEquals(200, send("GET", "/api/v1/ping", CLIENT_TOKEN).statusCode());
    }

    @Test
    void shouldCountApiRequestsAndErrorsButNotScrapes() throws Exception {

        startWithToken();

        assertEquals(200, send("GET", "/api/v1/ping", CLIENT_TOKEN).statusCode());
        assertEquals(200, send("GET", "/api/v1/ping", ADMIN_TOKEN).statusCode());
        assertEquals(404, send("GET", "/api/v1/unknown", CLIENT_TOKEN).statusCode());
        assertEquals(401, send("GET", "/api/v1/ping", "wrong").statusCode());

        String text = send("GET", MetricsEndpoint.PATH, MONITORING_TOKEN).body();
        text = send("GET", MetricsEndpoint.PATH, MONITORING_TOKEN).body();

        assertTrue(text.contains("cloudforge_broker_requests_total{outcome=\"succeeded\"} 2\n"), text);
        assertTrue(text.contains("cloudforge_broker_requests_total{outcome=\"failed\"} 2\n"), text);
        assertTrue(text.contains("cloudforge_broker_errors_total{error=\"not_found\"} 1\n"), text);
        assertTrue(text.contains("cloudforge_broker_errors_total{error=\"unauthorized\"} 1\n"), text);
        assertFalse(text.contains(CLIENT_TOKEN));
        assertFalse(text.contains("billing"));
    }

    @Test
    void shouldRefuseEveryRequestWithoutAConfiguredHash() throws Exception {

        start(Map.of());

        assertRefused(send("GET", MetricsEndpoint.PATH, MONITORING_TOKEN));
    }

    @Test
    void shouldRejectAnInvalidHashWithoutNamingIt() {

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> MetricsEndpoint.fromEnvironment(
                        Map.of(MetricsEndpoint.TOKEN_HASH, "secret-not-a-hash"),
                        inFlight -> "",
                        new ErrorResponses(CLOCK)));

        assertEquals("CLOUDFORGE_MONITORING_TOKEN_HASH must have 64 hexadecimal characters", failure.getMessage());
    }

    @Test
    void shouldNotServeTheMetricsWithoutAnEndpoint() throws Exception {

        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), 1, AUTHENTICATOR, PING,
                new ErrorResponses(CLOCK), logs::add, Duration.ZERO);

        assertEquals(404, send("GET", MetricsEndpoint.PATH, MONITORING_TOKEN).statusCode());
    }
}
