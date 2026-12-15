package com.cloudforge.gateway.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class GatewayServerTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC);

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final List<String> logs = new CopyOnWriteArrayList<>();

    private GatewayServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.close();
        }
    }

    private GatewayServer start(int permits, RouteDispatcher dispatcher) throws IOException {
        server = GatewayServer.start(
                new InetSocketAddress("127.0.0.1", 0),
                permits,
                dispatcher,
                new ErrorResponses(CLOCK),
                logs::add,
                Duration.ZERO
        );
        return server;
    }

    private URI uri(String target) {
        return URI.create("http://127.0.0.1:" + server.address().getPort() + target);
    }

    private HttpResponse<String> send(String method, String target) throws Exception {
        return client.send(
                HttpRequest.newBuilder(uri(target))
                        .method(method, HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static void assertError(HttpResponse<String> response, GatewayError error) throws IOException {

        assertEquals(error.status(), response.statusCode());
        assertEquals("application/json", response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());

        JsonNode body = JSON.readTree(response.body());

        assertEquals("2026-12-15T10:00:00Z", body.get("timestamp").asText());
        assertEquals(error.status(), body.get("status").asInt());
        assertEquals(error.name(), body.get("code").asText());
        assertEquals(error.message(), body.get("message").asText());
        assertEquals(4, body.size(), "The error never echoes the request path");
    }

    // ========================================================
    // A. Health and unknown routes
    // ========================================================

    @Test
    void shouldAnswerItsOwnHealthEndpoint() throws Exception {

        start(1, RouteDispatcher.NONE);

        HttpResponse<String> response = send("GET", "/gateway/health");

        assertEquals(200, response.statusCode());
        assertEquals("{\"status\":\"UP\"}", response.body());
        assertEquals(405, send("POST", "/gateway/health").statusCode());
        assertEquals(200, send("HEAD", "/gateway/health").statusCode());
    }

    @Test
    void shouldAnswerRouteNotFoundWhenNoRouteIsKnown() throws Exception {

        start(1, RouteDispatcher.NONE);

        assertError(send("GET", "/apps/demo/web/"), GatewayError.ROUTE_NOT_FOUND);
        assertError(send("POST", "/api/v1/deployments"), GatewayError.ROUTE_NOT_FOUND);
        assertError(send("GET", "/"), GatewayError.ROUTE_NOT_FOUND);
    }

    @Test
    void shouldSendNoBodyForHead() throws Exception {

        start(1, RouteDispatcher.NONE);

        HttpResponse<String> response = send("HEAD", "/apps/demo/web/");

        assertEquals(404, response.statusCode());
        assertEquals("", response.body());
    }

    // ========================================================
    // B. Rejected requests
    // ========================================================

    @Test
    void shouldRejectUnsupportedMethods() throws Exception {

        start(1, (exchange, request) -> {
            throw new AssertionError("Must not be dispatched");
        });

        HttpResponse<String> response = send("TRACE", "/apps/demo/web/");

        assertError(response, GatewayError.METHOD_NOT_ALLOWED);
        assertEquals(GatewayServer.ALLOWED_METHODS,
                response.headers().firstValue("Allow").orElseThrow());
    }

    @Test
    void shouldRejectAbsoluteFormTarget() throws Exception {

        start(1, (exchange, request) -> {
            throw new AssertionError("Must not be dispatched");
        });

        String response = raw("GET http://example.org/apps/demo/web/ HTTP/1.1\r\n"
                + "Host: example.org\r\nConnection: close\r\n\r\n");

        assertTrue(response.startsWith("HTTP/1.1 400"), response);
        assertTrue(response.contains("\"code\":\"INVALID_REQUEST\""), response);
    }

    @Test
    void shouldRejectDotSegments() throws Exception {

        start(1, (exchange, request) -> {
            throw new AssertionError("Must not be dispatched");
        });

        String response = raw("GET /apps/demo/web/%2e%2e/admin HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\nConnection: close\r\n\r\n");

        assertTrue(response.startsWith("HTTP/1.1 400"), response);
    }

    // ========================================================
    // C. Dispatching
    // ========================================================

    @Test
    void shouldDispatchRoutedRequests() throws Exception {

        AtomicReference<String> seen = new AtomicReference<>();

        start(1, (exchange, request) -> {
            seen.set(request.route() + " " + request.upstreamTarget());
            exchange.sendResponseHeaders(204, -1);
            return true;
        });

        assertEquals(204, send("DELETE", "/apps/demo/web/items/4?force=true").statusCode());
        assertEquals("demo/web /items/4?force=true", seen.get());
        assertPermitsReturn(1);
    }

    @Test
    void shouldRejectRequestsBeyondTheConcurrencyLimit() throws Exception {

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        start(1, (exchange, request) -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(200, -1);
            return true;
        });

        CompletableFuture<HttpResponse<String>> first = client.sendAsync(
                HttpRequest.newBuilder(uri("/apps/demo/web/")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertTrue(entered.await(10, TimeUnit.SECONDS));

        HttpResponse<String> second = send("GET", "/apps/demo/web/");

        assertError(second, GatewayError.GATEWAY_BUSY);
        assertEquals("1", second.headers().firstValue("Retry-After").orElseThrow());

        // The health endpoint needs no permit.
        assertEquals(200, send("GET", "/gateway/health").statusCode());

        release.countDown();

        assertEquals(200, first.get(10, TimeUnit.SECONDS).statusCode());
        assertPermitsReturn(1);
    }

    @Test
    void shouldAnswerInternalErrorWhenDispatchFails() throws Exception {

        start(1, (exchange, request) -> {
            throw new IllegalStateException("secret detail");
        });

        HttpResponse<String> response = send("GET", "/apps/demo/web/");

        assertError(response, GatewayError.INTERNAL_ERROR);
        assertTrue(logs.contains("Gateway request failed: IllegalStateException"));
        assertTrue(logs.stream().noneMatch(line -> line.contains("secret detail")));
        assertPermitsReturn(1);
    }

    // ========================================================
    // D. Lifecycle
    // ========================================================

    @Test
    void shouldReleaseThePortOnClose() throws Exception {

        start(1, RouteDispatcher.NONE);

        int port = server.address().getPort();

        server.close();
        server = null;

        try (ServerSocket socket = new ServerSocket()) {
            socket.bind(new InetSocketAddress("127.0.0.1", port));
            assertTrue(socket.isBound());
        }
    }

    @Test
    void shouldRequireAtLeastOnePermit() {

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> GatewayServer.start(new InetSocketAddress("127.0.0.1", 0), 0,
                        RouteDispatcher.NONE, new ErrorResponses(CLOCK), logs::add, Duration.ZERO));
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
