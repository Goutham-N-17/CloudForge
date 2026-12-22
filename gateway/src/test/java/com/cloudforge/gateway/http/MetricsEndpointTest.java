package com.cloudforge.gateway.http;

import com.cloudforge.gateway.metrics.GatewayMetrics;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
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

    private static final String TOKEN = "Kq3_monitoring-token.for~tests";

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final List<String> logs = new CopyOnWriteArrayList<>();

    private final GatewayMetrics metrics = new GatewayMetrics();

    private GatewayServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.close();
        }
    }

    private static String sha256(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
    }

    private void start(Map<String, String> environment) throws IOException {
        ErrorResponses errors = new ErrorResponses(CLOCK, metrics::error);
        MetricsEndpoint endpoint = MetricsEndpoint.fromEnvironment(
                environment,
                inFlight -> metrics.render(
                        () -> com.cloudforge.gateway.backend.RouteTable.EMPTY,
                        backend -> Optional.empty(),
                        () -> inFlight),
                errors);
        server = GatewayServer.start(
                new InetSocketAddress("127.0.0.1", 0),
                2,
                RouteDispatcher.NONE,
                errors,
                logs::add,
                Duration.ZERO,
                Optional.of(endpoint)
        );
    }

    private void startWithToken() throws Exception {
        start(Map.of(MetricsEndpoint.TOKEN_HASH, sha256(TOKEN)));
    }

    private HttpResponse<String> send(String method, String authorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + server.address().getPort() + MetricsEndpoint.PATH))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertRefused(HttpResponse<String> response) throws IOException {
        assertEquals(401, response.statusCode());
        assertEquals("Bearer", response.headers().firstValue("WWW-Authenticate").orElseThrow());
        JsonNode body = JSON.readTree(response.body());
        assertEquals("AUTHENTICATION_FAILED", body.get("code").asText());
        assertEquals("Monitoring authentication failed", body.get("message").asText());
        assertEquals(4, body.size());
    }

    @Test
    void shouldServeTheMetricsForTheMonitoringToken() throws Exception {

        startWithToken();

        HttpResponse<String> response = send("GET", "Bearer " + TOKEN);

        assertEquals(200, response.statusCode());
        assertEquals(MetricsEndpoint.CONTENT_TYPE, response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertTrue(response.body().contains("cloudforge_gateway_errors_total{error=\"route_not_found\"} 0\n"));
        assertTrue(response.body().contains("cloudforge_gateway_requests_in_flight 0\n"));

        HttpResponse<String> head = send("HEAD", "Bearer " + TOKEN);
        assertEquals(200, head.statusCode());
        assertEquals("", head.body());

        HttpResponse<String> post = send("POST", "Bearer " + TOKEN);
        assertEquals(405, post.statusCode());
        assertEquals("GET, HEAD", post.headers().firstValue("Allow").orElseThrow());
    }

    @Test
    void shouldRefuseEveryRequestWithoutTheMonitoringToken() throws Exception {

        startWithToken();

        for (String authorization : new String[] {
                null,
                "Bearer wrong",
                "Bearer " + TOKEN + "x",
                "Bearer  " + TOKEN,
                "bearer " + TOKEN,
                "Basic " + TOKEN,
                "Bearer " + sha256(TOKEN)
        }) {
            assertRefused(send("GET", authorization));
        }

        // Each refusal is counted, and the endpoint never echoes a token.
        String text = send("GET", "Bearer " + TOKEN).body();
        assertTrue(text.contains("cloudforge_gateway_errors_total{error=\"authentication_failed\"} 7\n"), text);
        assertFalse(text.contains(TOKEN));
    }

    @Test
    void shouldRefuseEveryRequestWithoutAConfiguredHash() throws Exception {

        start(Map.of());

        assertRefused(send("GET", "Bearer " + TOKEN));
        assertRefused(send("GET", "Bearer "));
    }

    @Test
    void shouldRejectAnInvalidHashWithoutNamingIt() {

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> MetricsEndpoint.fromEnvironment(
                        Map.of(MetricsEndpoint.TOKEN_HASH, "secret-not-a-hash"),
                        inFlight -> "",
                        new ErrorResponses(CLOCK)));

        assertEquals("CLOUDFORGE_MONITORING_TOKEN_HASH must have 64 hexadecimal characters", failure.getMessage());
        assertFalse(failure.getMessage().contains("secret-not-a-hash"));
    }

    @Test
    void shouldNotServeTheMetricsWithoutAnEndpoint() throws Exception {

        server = GatewayServer.start(
                new InetSocketAddress("127.0.0.1", 0),
                1,
                RouteDispatcher.NONE,
                new ErrorResponses(CLOCK),
                logs::add,
                Duration.ZERO
        );

        assertEquals(404, send("GET", "Bearer " + TOKEN).statusCode());
    }
}
