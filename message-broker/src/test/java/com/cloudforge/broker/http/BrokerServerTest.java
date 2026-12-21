package com.cloudforge.broker.http;

import com.cloudforge.broker.auth.BrokerAuthenticator;
import com.cloudforge.broker.auth.Principal;
import com.cloudforge.broker.auth.TokenHash;
import com.cloudforge.broker.model.ResourceName;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class BrokerServerTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC);

    private static final String ADMIN_TOKEN = "admin-token-for-tests";
    private static final String CLIENT_TOKEN = "billing-token-for-tests";

    private static final BrokerAuthenticator AUTHENTICATOR = new BrokerAuthenticator(
            Optional.of(TokenHash.of(ADMIN_TOKEN)),
            Map.of(new ResourceName("billing"), TokenHash.of(CLIENT_TOKEN)));

    private static final ApiDispatcher MUST_NOT_DISPATCH = (exchange, principal, segments) -> {
        throw new AssertionError("Must not be dispatched");
    };

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private final List<String> logs = new CopyOnWriteArrayList<>();

    private BrokerServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.close();
        }
    }

    private BrokerServer start(int permits, ApiDispatcher dispatcher) throws IOException {
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), permits, AUTHENTICATOR,
                dispatcher, new ErrorResponses(CLOCK), logs::add, Duration.ZERO);
        return server;
    }

    private URI uri(String target) {
        return URI.create("http://127.0.0.1:" + server.address().getPort() + target);
    }

    private HttpResponse<String> send(String method, String target, String token) throws Exception {

        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(target))
                .method(method, HttpRequest.BodyPublishers.noBody());

        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }

        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void assertError(HttpResponse<String> response, BrokerError error) throws IOException {

        assertEquals(error.status(), response.statusCode());
        assertEquals("application/json", response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());

        JsonNode body = JSON.readTree(response.body());

        assertEquals("2026-12-17T10:00:00Z", body.get("timestamp").asText());
        assertEquals(error.status(), body.get("status").asInt());
        assertEquals(error.name(), body.get("code").asText());
        assertEquals(error.message(), body.get("message").asText());
        assertEquals(4, body.size(), "The error never echoes the request");
    }

    // ========================================================
    // A. Health
    // ========================================================

    @Test
    void shouldAnswerHealthWithoutAToken() throws Exception {

        start(1, MUST_NOT_DISPATCH);

        HttpResponse<String> response = send("GET", "/broker/health", null);

        assertEquals(200, response.statusCode());
        assertEquals("{\"status\":\"UP\"}", response.body());
        assertEquals("application/json", response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
    }

    @Test
    void shouldAnswerHeadForHealthWithoutABody() throws Exception {

        start(1, MUST_NOT_DISPATCH);

        HttpResponse<String> response = send("HEAD", "/broker/health", null);

        assertEquals(200, response.statusCode());
        assertEquals("", response.body());
    }

    @Test
    void shouldReportUnavailablePartitionsAsDegraded() throws Exception {

        AtomicLong unavailable = new AtomicLong();
        server = BrokerServer.start(new InetSocketAddress("127.0.0.1", 0), 1, AUTHENTICATOR, MUST_NOT_DISPATCH,
                new ErrorResponses(CLOCK), logs::add, Duration.ZERO, unavailable::get);

        assertEquals("{\"status\":\"UP\"}", send("GET", "/broker/health", null).body());

        unavailable.set(2);
        HttpResponse<String> degraded = send("GET", "/broker/health", null);

        assertEquals(200, degraded.statusCode());
        assertEquals("{\"status\":\"DEGRADED\",\"unavailablePartitions\":2}", degraded.body());
        assertEquals("application/json", degraded.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("no-store", degraded.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals(200, send("HEAD", "/broker/health", null).statusCode());

        unavailable.set(0);
        assertEquals("{\"status\":\"UP\"}", send("GET", "/broker/health", null).body());
    }

    @Test
    void shouldRejectOtherMethodsForHealth() throws Exception {

        start(1, MUST_NOT_DISPATCH);

        HttpResponse<String> response = send("POST", "/broker/health", null);

        assertError(response, BrokerError.METHOD_NOT_ALLOWED);
        assertEquals("GET, HEAD", response.headers().firstValue("Allow").orElseThrow());
    }

    // ========================================================
    // B. Paths
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {"/", "/broker", "/broker/health/extra", "/api", "/api/v2/topics", "/api/v1topics", "/apps/x"})
    void shouldAnswerNotFoundOutsideTheApi(String path) throws Exception {

        start(1, MUST_NOT_DISPATCH);

        assertError(send("GET", path, ADMIN_TOKEN), BrokerError.NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/topics/..",
            "/api/v1/topics/.",
            "/api/v1/topics/%2e%2e",
            "/api/v1/topics/orders%2Fx",
            "/api/v1/topics//records",
            "/api/v1/topics/",
            "/api/v1/",
            "/api/v1/topics/a:b",
            "/api/v1/topics/a@b"
    })
    void shouldRejectUnsafePathsBeforeAuthentication(String path) throws Exception {

        start(1, MUST_NOT_DISPATCH);

        String response = raw("GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n");

        assertTrue(response.startsWith("HTTP/1.1 400"), response);
        assertTrue(response.contains("\"code\":\"INVALID_REQUEST\""), response);
    }

    @Test
    void shouldRejectAbsoluteFormTargets() throws Exception {

        start(1, MUST_NOT_DISPATCH);

        String response = raw("GET http://example.org/api/v1/topics HTTP/1.1\r\n"
                + "Host: example.org\r\nConnection: close\r\n\r\n");

        assertTrue(response.startsWith("HTTP/1.1 400"), response);
        assertTrue(response.contains("\"code\":\"INVALID_REQUEST\""), response);
    }

    @Test
    void shouldSplitSegments() {

        assertEquals(Optional.of(List.of()), BrokerServer.segments(""));
        assertEquals(Optional.of(List.of("topics")), BrokerServer.segments("/topics"));
        assertEquals(Optional.of(List.of("topics", "orders", "partitions", "0", "records")),
                BrokerServer.segments("/topics/orders/partitions/0/records"));
        assertEquals(Optional.of(List.of("a.b", "c_d", "e-f", "g~h")), BrokerServer.segments("/a.b/c_d/e-f/g~h"));
        assertEquals(Optional.empty(), BrokerServer.segments("/"));
        assertEquals(Optional.empty(), BrokerServer.segments("/topics/"));
        assertEquals(Optional.empty(), BrokerServer.segments("/x".repeat(1) + "/" + "y".repeat(256)));
    }

    // ========================================================
    // C. Methods and authentication
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {"PUT", "PATCH", "DELETE", "HEAD", "OPTIONS"})
    void shouldAllowGetAndPostOnlyForTheApi(String method) throws Exception {

        start(1, MUST_NOT_DISPATCH);

        HttpResponse<String> response = send(method, "/api/v1/topics", ADMIN_TOKEN);

        assertEquals(405, response.statusCode());
        assertEquals("GET, POST", response.headers().firstValue("Allow").orElseThrow());
        if (!"HEAD".equals(method)) {
            assertError(response, BrokerError.METHOD_NOT_ALLOWED);
        }
    }

    @Test
    void shouldRequireAValidTokenBeforeMatchingResources() throws Exception {

        start(1, MUST_NOT_DISPATCH);

        for (String token : new String[] {null, "wrong-token"}) {
            HttpResponse<String> response = send("GET", "/api/v1/topics/unknown", token);
            assertError(response, BrokerError.UNAUTHORIZED);
            assertEquals("Bearer", response.headers().firstValue("WWW-Authenticate").orElseThrow());
            // The only permit returns after the client has the answer.
            assertPermitsReturn(1);
        }
    }

    @Test
    void shouldRejectTwoAuthorizationHeaders() throws Exception {

        start(1, MUST_NOT_DISPATCH);

        String response = raw("GET /api/v1/topics HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                + "Authorization: Bearer " + ADMIN_TOKEN + "\r\n"
                + "Authorization: Bearer " + ADMIN_TOKEN + "\r\nConnection: close\r\n\r\n");

        assertTrue(response.startsWith("HTTP/1.1 401"), response);
    }

    @Test
    void shouldDispatchWithThePrincipalAndSegments() throws Exception {

        AtomicReference<String> seen = new AtomicReference<>();

        start(1, (exchange, principal, segments) -> {
            seen.set(principal + " " + segments);
            exchange.sendResponseHeaders(204, -1);
            return true;
        });

        assertEquals(204, send("POST", "/api/v1/topics/orders/records?x=1", CLIENT_TOKEN).statusCode());
        assertEquals("Client[id=billing] [topics, orders, records]", seen.get());

        // The only permit returns after the client has the answer.
        assertPermitsReturn(1);

        assertEquals(204, send("GET", "/api/v1", ADMIN_TOKEN).statusCode());
        assertEquals(Principal.ADMIN + " []", seen.get());

        assertPermitsReturn(1);
    }

    @Test
    void shouldAnswerNotFoundWhenNoResourceMatches() throws Exception {

        start(1, ApiDispatcher.NONE);

        assertError(send("GET", "/api/v1/topics", ADMIN_TOKEN), BrokerError.NOT_FOUND);
        assertPermitsReturn(1);
    }

    // ========================================================
    // D. Bounds and failures
    // ========================================================

    @Test
    void shouldRejectRequestsBeyondTheConcurrencyLimit() throws Exception {

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        start(1, (exchange, principal, segments) -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(204, -1);
            return true;
        });

        CompletableFuture<HttpResponse<String>> first = client.sendAsync(
                HttpRequest.newBuilder(uri("/api/v1/topics")).header("Authorization", "Bearer " + ADMIN_TOKEN).build(),
                HttpResponse.BodyHandlers.ofString());

        assertTrue(entered.await(10, TimeUnit.SECONDS));

        HttpResponse<String> second = send("GET", "/api/v1/topics", ADMIN_TOKEN);

        assertError(second, BrokerError.BROKER_BUSY);
        assertEquals("1", second.headers().firstValue("Retry-After").orElseThrow());

        // Health checks need no permit.
        assertEquals(200, send("GET", "/broker/health", null).statusCode());

        release.countDown();

        assertEquals(204, first.get(10, TimeUnit.SECONDS).statusCode());
        assertPermitsReturn(1);
    }

    @Test
    void shouldAnswerInternalErrorWithoutDetailsWhenDispatchFails() throws Exception {

        start(1, (exchange, principal, segments) -> {
            throw new IllegalStateException("/var/lib/secret/path");
        });

        HttpResponse<String> response = send("GET", "/api/v1/topics", ADMIN_TOKEN);

        assertError(response, BrokerError.INTERNAL_ERROR);
        assertFalse(response.body().contains("secret"));
        assertEquals(List.of("Broker request failed: IllegalStateException"), logs);
        assertPermitsReturn(1);
    }

    @Test
    void shouldCloseTheExchangeWhenDispatchFailsAfterAnswering() throws Exception {

        start(1, (exchange, principal, segments) -> {
            exchange.sendResponseHeaders(204, -1);
            throw new IllegalStateException("late failure");
        });

        assertEquals(204, send("GET", "/api/v1/topics", ADMIN_TOKEN).statusCode());
        assertPermitsReturn(1);
    }

    @Test
    void shouldReleaseThePortOnClose() throws Exception {

        start(1, ApiDispatcher.NONE);

        int port = server.address().getPort();

        server.close();
        server = null;

        try (ServerSocket socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress("127.0.0.1", port));
            assertTrue(socket.isBound());
        }
    }

    @Test
    void shouldEnableNoDelayBeforeTheListenerIsCreated() throws Exception {

        start(1, ApiDispatcher.NONE);

        assertEquals("true", System.getProperty(BrokerServer.NO_DELAY_PROPERTY));
    }

    @Test
    void shouldKeepAnExplicitNoDelaySetting() {

        String previous = System.getProperty(BrokerServer.NO_DELAY_PROPERTY);

        try {
            System.setProperty(BrokerServer.NO_DELAY_PROPERTY, "false");
            BrokerServer.enableNoDelay();
            assertEquals("false", System.getProperty(BrokerServer.NO_DELAY_PROPERTY));
        } finally {
            if (previous == null) {
                System.clearProperty(BrokerServer.NO_DELAY_PROPERTY);
            } else {
                System.setProperty(BrokerServer.NO_DELAY_PROPERTY, previous);
            }
        }
    }

    @Test
    void shouldLimitTheTimeOfAnExchangeUnlessSetExplicitly() {

        String previous = System.getProperty(BrokerServer.EXCHANGE_TIMEOUT_PROPERTY);

        try {
            System.clearProperty(BrokerServer.EXCHANGE_TIMEOUT_PROPERTY);
            BrokerServer.limitExchangeTime();
            assertEquals("60", System.getProperty(BrokerServer.EXCHANGE_TIMEOUT_PROPERTY));

            System.setProperty(BrokerServer.EXCHANGE_TIMEOUT_PROPERTY, "5");
            BrokerServer.limitExchangeTime();
            assertEquals("5", System.getProperty(BrokerServer.EXCHANGE_TIMEOUT_PROPERTY));
        } finally {
            if (previous == null) {
                System.clearProperty(BrokerServer.EXCHANGE_TIMEOUT_PROPERTY);
            } else {
                System.setProperty(BrokerServer.EXCHANGE_TIMEOUT_PROPERTY, previous);
            }
        }
    }

    @Test
    void shouldLimitTheTimeOfAnExchangeBeforeTheListenerIsCreated() throws Exception {

        start(1, ApiDispatcher.NONE);

        // The name the JDK reads; ConsumerGroupSemanticsTest shows that it ends a stalled answer.
        assertEquals("60", System.getProperty("sun.net.httpserver.maxRspTime"));
    }

    @Test
    void shouldLimitTheTimeOfTheHeadersUnlessSetExplicitly() throws Exception {

        start(1, ApiDispatcher.NONE);

        // The name the JDK reads; BrokerCrashTest shows that it ends unfinished requests.
        assertEquals("15", System.getProperty("sun.net.httpserver.maxReqTime"));

        try {
            System.setProperty(BrokerServer.HEADER_TIMEOUT_PROPERTY, "5");
            BrokerServer.limitHeaderTime();
            assertEquals("5", System.getProperty(BrokerServer.HEADER_TIMEOUT_PROPERTY));
        } finally {
            System.setProperty(BrokerServer.HEADER_TIMEOUT_PROPERTY, "15");
        }
    }

    @Test
    void shouldRequireItsArguments() {

        assertThrows(IllegalArgumentException.class, () -> BrokerServer.start(
                new InetSocketAddress("127.0.0.1", 0), 0, AUTHENTICATOR, ApiDispatcher.NONE,
                new ErrorResponses(CLOCK), logs::add, Duration.ZERO));
        assertThrows(NullPointerException.class, () -> BrokerServer.start(
                new InetSocketAddress("127.0.0.1", 0), 1, null, ApiDispatcher.NONE,
                new ErrorResponses(CLOCK), logs::add, Duration.ZERO));
        assertThrows(NullPointerException.class, () -> BrokerServer.start(
                new InetSocketAddress("127.0.0.1", 0), 1, AUTHENTICATOR, ApiDispatcher.NONE,
                new ErrorResponses(CLOCK), logs::add, Duration.ZERO, null));
    }

    @Test
    void shouldKeepErrorCodesAndStatusesStable() {

        assertEquals(17, BrokerError.values().length);
        assertEquals(400, BrokerError.INVALID_REQUEST.status());
        assertEquals(400, BrokerError.OFFSET_OUT_OF_RANGE.status());
        assertEquals(401, BrokerError.UNAUTHORIZED.status());
        assertEquals(403, BrokerError.FORBIDDEN.status());
        assertEquals(404, BrokerError.NOT_FOUND.status());
        assertEquals(404, BrokerError.TOPIC_NOT_FOUND.status());
        assertEquals(404, BrokerError.PARTITION_NOT_FOUND.status());
        assertEquals(405, BrokerError.METHOD_NOT_ALLOWED.status());
        assertEquals(409, BrokerError.TOPIC_EXISTS.status());
        assertEquals(409, BrokerError.OFFSET_REGRESSION.status());
        assertEquals(409, BrokerError.QUOTA_EXCEEDED.status());
        assertEquals(413, BrokerError.PAYLOAD_TOO_LARGE.status());
        assertEquals(415, BrokerError.UNSUPPORTED_MEDIA_TYPE.status());
        assertEquals(500, BrokerError.INTERNAL_ERROR.status());
        assertEquals(503, BrokerError.BROKER_BUSY.status());
        assertEquals(503, BrokerError.PARTITION_UNAVAILABLE.status());
        assertEquals(507, BrokerError.STORAGE_FULL.status());
    }

    @Test
    void shouldWriteTheSameErrorBodyAsTheControlPlane() throws Exception {

        JsonNode body = JSON.readTree(ErrorResponses.body(BrokerError.TOPIC_NOT_FOUND, Instant.parse("2026-12-17T10:00:00Z")));

        assertEquals(List.of("timestamp", "status", "code", "message"), List.copyOf(iterable(body)));
        assertEquals("TOPIC_NOT_FOUND", body.get("code").asText());
    }

    private static List<String> iterable(JsonNode node) {
        List<String> names = new java.util.ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    // ========================================================
    // Helpers
    // ========================================================

    // The client receives the answer before the handler returns its permit.
    private void assertPermitsReturn(int expected) throws InterruptedException {

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);

        while (server.availablePermits() != expected && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }

        assertEquals(expected, server.availablePermits());
    }

    private String raw(String request) throws IOException {

        try (Socket socket = new Socket("127.0.0.1", server.address().getPort())) {

            socket.setSoTimeout(10_000);

            OutputStream output = socket.getOutputStream();
            output.write(request.getBytes(StandardCharsets.US_ASCII));
            output.flush();

            InputStream input = socket.getInputStream();

            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
