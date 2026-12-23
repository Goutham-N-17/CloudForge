package com.cloudforge.gateway.proxy;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.http.ErrorResponses;
import com.cloudforge.gateway.http.GatewayError;
import com.cloudforge.gateway.http.GatewayServer;
import com.cloudforge.gateway.route.RouteKey;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 60, unit = TimeUnit.SECONDS)
class ReverseProxyTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-15T10:15:30Z"), ZoneOffset.UTC);

    private static final RouteKey ROUTE = new RouteKey("demo", "web");

    private static final int BODY_LIMIT = 16;

    private static final String REQUEST_ID = "gateway-test-0001";

    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final List<String> logs = new CopyOnWriteArrayList<>();
    private final List<AutoCloseable> resources = new ArrayList<>();

    private GatewayServer gateway;

    @AfterEach
    void stop() throws Exception {
        for (int index = resources.size() - 1; index >= 0; index--) {
            resources.get(index).close();
        }
        client.close();
    }

    // ========================================================
    // A. Forwarding
    // ========================================================

    @Test
    void shouldForwardMethodTargetAndBodyAndReturnTheAnswer() throws Exception {

        RecordingBackend backend = backend((exchange, received) -> {
            exchange.getResponseHeaders().add("X-Backend", "yes");
            byte[] body = "created".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(201, body.length);
            exchange.getResponseBody().write(body);
        });
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = client.send(
                request("/apps/demo/web/items/4?name=a%20b&x=1")
                        .POST(HttpRequest.BodyPublishers.ofString("hello"))
                        .header("Content-Type", "text/plain")
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(201, response.statusCode());
        assertEquals("created", response.body());
        assertEquals("yes", response.headers().firstValue("X-Backend").orElseThrow());

        RecordingBackend.Received received = backend.received().getFirst();
        assertEquals("POST", received.method());
        assertEquals("/items/4?name=a%20b&x=1", received.target());
        assertEquals("hello", new String(received.body(), StandardCharsets.UTF_8));
        assertEquals("text/plain", received.header("Content-Type"));
        assertEquals("5", received.header("Content-Length"));
    }

    @Test
    void shouldForwardTheRouteRootAsSlash() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "root"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        assertEquals("root", send("/apps/demo/web").body());
        assertEquals("/", backend.received().getFirst().target());
    }

    @Test
    void shouldSendRequestsWithoutBodyWithoutLength() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "ok"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        assertEquals(200, send("/apps/demo/web/").statusCode());

        RecordingBackend.Received received = backend.received().getFirst();
        assertEquals("GET", received.method());
        assertNull(received.header("Content-Length"));
        assertNull(received.header("Transfer-Encoding"));
        assertEquals(0, received.body().length);
    }

    @Test
    void shouldRewriteHostAndSetForwardedHeaders() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "ok"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        String response = raw("GET /apps/demo/web/ HTTP/1.1\r\n"
                + "Host: shop.example\r\n"
                + "X-Forwarded-For: 203.0.113.9\r\n"
                + "X-Forwarded-Host: forged.example\r\n"
                + "X-Forwarded-Proto: https\r\n"
                + "Forwarded: for=203.0.113.9\r\n"
                + "Connection: close\r\n\r\n");

        assertTrue(response.startsWith("HTTP/1.1 200"), response);

        RecordingBackend.Received received = backend.received().getFirst();
        assertEquals("127.0.0.1:" + backend.port(), received.header("Host"));
        assertEquals("127.0.0.1", received.header("X-Forwarded-For"));
        assertEquals("shop.example", received.header("X-Forwarded-Host"));
        assertEquals("http", received.header("X-Forwarded-Proto"));
        assertNull(received.header("Forwarded"));
    }

    @Test
    void shouldPassAWellFormedRequestIdAndReturnIt() throws Exception {

        RecordingBackend backend = backend((exchange, received) -> {
            exchange.getResponseHeaders().set(RequestIds.HEADER, "backend-own-id");
            exchange.sendResponseHeaders(204, -1);
        });
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = send("/apps/demo/web/");

        assertEquals(REQUEST_ID, backend.received().getFirst().header(RequestIds.HEADER));
        assertEquals(List.of(REQUEST_ID), response.headers().allValues(RequestIds.HEADER));
    }

    @Test
    void shouldReplaceAMalformedOrRepeatedRequestId() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "ok"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        List<String> sent = List.of(
                "X-Request-Id: bad id with spaces\r\n",
                "X-Request-Id: short\r\n",
                "X-Request-Id: " + REQUEST_ID + "\r\nX-Request-Id: gateway-test-0002\r\n",
                "");

        for (int i = 0; i < sent.size(); i++) {
            String response = raw("GET /apps/demo/web/ HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                    + sent.get(i) + "Connection: close\r\n\r\n");

            String forwarded = backend.received().get(i).header(RequestIds.HEADER);
            assertEquals(forwarded, UUID.fromString(forwarded).toString());
            assertTrue(response.contains("\r\nX-request-id: " + forwarded + "\r\n")
                    || response.contains("\r\nX-Request-Id: " + forwarded + "\r\n"), response);
        }
    }

    @Test
    void shouldRemoveHopByHopRequestHeaders() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "ok"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        raw("GET /apps/demo/web/ HTTP/1.1\r\n"
                + "Host: 127.0.0.1\r\n"
                + "Connection: close\r\n"
                + "Connection: X-Secret\r\n"
                + "X-Secret: internal\r\n"
                + "Keep-Alive: timeout=5\r\n"
                + "TE: trailers\r\n"
                + "Trailer: X-Checksum\r\n"
                + "Proxy-Authorization: Basic dXNlcjpwYXNz\r\n"
                + "Proxy-Connection: keep-alive\r\n"
                + "Upgrade: websocket\r\n"
                + "Expect: 100-continue\r\n"
                + "X-Kept: yes\r\n\r\n");

        RecordingBackend.Received received = backend.received().getFirst();

        for (String removed : List.of("X-Secret", "Keep-Alive", "TE", "Trailer",
                "Proxy-Authorization", "Proxy-Connection", "Upgrade", "Expect")) {
            assertNull(received.header(removed), removed);
        }
        assertEquals("yes", received.header("X-Kept"));
    }

    @Test
    void shouldRemoveHopByHopResponseHeaders() throws Exception {

        RawBackend backend = rawBackend((output, self) -> output.write(ascii("HTTP/1.1 200 OK\r\n"
                + "Connection: X-Internal\r\n"
                + "X-Internal: secret\r\n"
                + "Keep-Alive: timeout=5\r\n"
                + "Proxy-Authenticate: Basic\r\n"
                + "Trailer: X-Checksum\r\n"
                + "Upgrade: h2c\r\n"
                + "Date: Thu, 01 Jan 1970 00:00:00 GMT\r\n"
                + "X-Visible: yes\r\n"
                + "Content-Length: 2\r\n\r\nok")));
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = send("/apps/demo/web/");

        assertEquals(200, response.statusCode());
        assertEquals("ok", response.body());
        assertEquals("yes", response.headers().firstValue("X-Visible").orElseThrow());

        for (String removed : List.of("X-Internal", "Keep-Alive", "Proxy-Authenticate", "Trailer", "Upgrade")) {
            assertTrue(response.headers().firstValue(removed).isEmpty(), removed);
        }
        assertEquals(1, response.headers().allValues("Date").size());
        assertFalse(response.headers().firstValue("Date").orElseThrow().contains("1970"));
    }

    @Test
    void shouldKeepRepeatedResponseHeaders() throws Exception {

        RecordingBackend backend = backend((exchange, received) -> {
            exchange.getResponseHeaders().add("Set-Cookie", "a=1");
            exchange.getResponseHeaders().add("Set-Cookie", "b=2");
            exchange.sendResponseHeaders(200, -1);
        });
        startGateway(backend.port(), Duration.ofSeconds(5));

        assertEquals(List.of("a=1", "b=2"), send("/apps/demo/web/").headers().allValues("Set-Cookie"));
    }

    @Test
    void shouldPassRedirectsWithoutFollowingThem() throws Exception {

        RecordingBackend backend = backend((exchange, received) -> {
            exchange.getResponseHeaders().set("Location", "http://127.0.0.1:1/elsewhere");
            exchange.sendResponseHeaders(302, -1);
        });
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = send("/apps/demo/web/old");

        assertEquals(302, response.statusCode());
        assertEquals("http://127.0.0.1:1/elsewhere", response.headers().firstValue("Location").orElseThrow());
        assertEquals(1, backend.received().size());
    }

    @Test
    void shouldPassBackendErrorsUnchanged() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(503, "maintenance"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = send("/apps/demo/web/");

        assertEquals(503, response.statusCode());
        assertEquals("maintenance", response.body());
        assertTrue(logs.isEmpty(), logs.toString());
    }

    @Test
    void shouldAnswerHeadWithTheLengthButWithoutBody() throws Exception {

        RecordingBackend backend = backend((exchange, received) -> {
            exchange.getResponseHeaders().set("Content-Length", "5");
            exchange.sendResponseHeaders(200, -1);
        });
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = client.send(
                request("/apps/demo/web/file").method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        assertEquals("5", response.headers().firstValue("Content-Length").orElseThrow());
        assertEquals("", response.body());
        assertEquals("HEAD", backend.received().getFirst().method());
    }

    @Test
    void shouldAnswerNoContentWithoutBody() throws Exception {

        RecordingBackend backend = backend((exchange, received) -> exchange.sendResponseHeaders(204, -1));
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = client.send(
                request("/apps/demo/web/items/4").DELETE().build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(204, response.statusCode());
        assertEquals("", response.body());
    }

    @Test
    void shouldStreamLargeResponsesWithoutChange() throws Exception {

        byte[] payload = new byte[8 * 1024 * 1024];
        new Random(42).nextBytes(payload);

        RecordingBackend backend = backend((exchange, received) -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream output = exchange.getResponseBody()) {
                for (int offset = 0; offset < payload.length; offset += 65536) {
                    output.write(payload, offset, 65536);
                }
            }
        });
        startGateway(backend.port(), Duration.ofSeconds(30));

        HttpResponse<byte[]> response = client.send(
                request("/apps/demo/web/large").build(), HttpResponse.BodyHandlers.ofByteArray());

        assertEquals(200, response.statusCode());
        assertArrayEquals(sha256(payload), sha256(response.body()));
    }

    // ========================================================
    // B. Request body limit
    // ========================================================

    @Test
    void shouldForwardABodyAtTheLimit() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "ok"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = client.send(
                request("/apps/demo/web/").PUT(HttpRequest.BodyPublishers.ofString("x".repeat(BODY_LIMIT))).build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
        assertEquals(BODY_LIMIT, backend.received().getFirst().body().length);
    }

    @Test
    void shouldRejectADeclaredBodyAboveTheLimit() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "ok"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = client.send(
                request("/apps/demo/web/").POST(HttpRequest.BodyPublishers.ofString("x".repeat(BODY_LIMIT + 1))).build(),
                HttpResponse.BodyHandlers.ofString());

        assertError(response, GatewayError.PAYLOAD_TOO_LARGE);
        assertTrue(backend.received().isEmpty());
    }

    @Test
    void shouldRejectAChunkedBodyAboveTheLimit() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "ok"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        byte[] body = "y".repeat(BODY_LIMIT + 4).getBytes(StandardCharsets.UTF_8);

        // A publisher of unknown length makes the client send the body chunked.
        HttpResponse<String> response = client.send(
                request("/apps/demo/web/").POST(HttpRequest.BodyPublishers.ofInputStream(
                        () -> new ByteArrayInputStream(body))).build(),
                HttpResponse.BodyHandlers.ofString());

        assertError(response, GatewayError.PAYLOAD_TOO_LARGE);
        assertTrue(backend.received().isEmpty());
    }

    // ========================================================
    // C. Backend failures
    // ========================================================

    @Test
    void shouldAnswerBadGatewayWhenTheBackendRefusesConnections() throws Exception {

        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        startGateway(closedPort, Duration.ofSeconds(5));

        assertError(send("/apps/demo/web/"), GatewayError.BAD_GATEWAY);
        assertOnlyLog("Backend request failed for demo/web: BACKEND_UNAVAILABLE, request " + REQUEST_ID);
    }

    @Test
    void shouldAnswerGatewayTimeoutWhenTheBackendDoesNotAnswer() throws Exception {

        RawBackend backend = rawBackend((output, self) -> self.stall());
        startGateway(backend.port(), Duration.ofMillis(300));

        long started = System.nanoTime();
        HttpResponse<String> response = send("/apps/demo/web/");
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertError(response, GatewayError.GATEWAY_TIMEOUT);
        assertTrue(elapsedMillis >= 250 && elapsedMillis < 10_000, "elapsed " + elapsedMillis);
        assertOnlyLog("Backend request failed for demo/web: BACKEND_TIMEOUT, request " + REQUEST_ID);
    }

    @Test
    void shouldAnswerBadGatewayForAMalformedResponse() throws Exception {

        RawBackend backend = rawBackend((output, self) -> output.write(ascii("NOT-HTTP garbage\r\n\r\n")));
        startGateway(backend.port(), Duration.ofSeconds(5));

        HttpResponse<String> response = send("/apps/demo/web/");

        assertError(response, GatewayError.BAD_GATEWAY);
        assertFalse(response.body().contains(String.valueOf(backend.port())));
        assertOnlyLog("Backend request failed for demo/web: BAD_RESPONSE, request " + REQUEST_ID);
    }

    @Test
    void shouldEndAStalledResponseBodyAtTheDeadline() throws Exception {

        RawBackend backend = rawBackend((output, self) -> {
            output.write(ascii("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\n0123456789"));
            output.flush();
            self.stall();
        });
        // The headers must reach the client before the deadline,
        // also on one busy CPU.
        startGateway(backend.port(), Duration.ofSeconds(2));

        long started = System.nanoTime();
        // Keep-alive: only a closed connection ends the read before its timeout.
        String response = raw("GET /apps/demo/web/ HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Request-Id: " + REQUEST_ID + "\r\n\r\n");
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertTrue(response.startsWith("HTTP/1.1 200"), response);
        assertTrue(response.endsWith("0123456789"), response);
        assertTrue(elapsedMillis < 10_000, "elapsed " + elapsedMillis);
        awaitLog("Backend request failed for demo/web: BACKEND_TIMEOUT, request " + REQUEST_ID);
        awaitPermits();
    }

    @Test
    void shouldNotCompleteAStalledChunkedBody() throws Exception {

        RawBackend backend = rawBackend((output, self) -> {
            output.write(ascii("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nhello\r\n"));
            output.flush();
            self.stall();
        });
        // The headers must reach the client before the deadline,
        // also on one busy CPU.
        startGateway(backend.port(), Duration.ofSeconds(2));

        String response = raw("GET /apps/demo/web/ HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Request-Id: " + REQUEST_ID + "\r\n\r\n");

        assertTrue(response.startsWith("HTTP/1.1 200"), response);
        assertTrue(response.contains("hello"), response);
        assertFalse(response.endsWith("0\r\n\r\n"), response);
        awaitLog("Backend request failed for demo/web: BACKEND_TIMEOUT, request " + REQUEST_ID);
        awaitPermits();
    }

    @Test
    void shouldCloseTheClientConnectionWhenTheBackendBreaksOff() throws Exception {

        RawBackend backend = rawBackend((output, self) ->
                output.write(ascii("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\nabc")));
        startGateway(backend.port(), Duration.ofSeconds(5));

        long started = System.nanoTime();
        String response = raw("GET /apps/demo/web/ HTTP/1.1\r\nHost: 127.0.0.1\r\nX-Request-Id: " + REQUEST_ID + "\r\n\r\n");

        assertTrue(response.startsWith("HTTP/1.1 200"), response);
        assertTrue(response.endsWith("abc"), response);
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 5);
        awaitLog("Backend request failed for demo/web: ABORTED, request " + REQUEST_ID);
        awaitPermits();
    }

    // ========================================================
    // D. Selection
    // ========================================================

    @Test
    void shouldAnswerServiceUnavailableWithoutAHealthyBackend() throws Exception {

        startGateway(route -> BackendSelector.Selection.NO_HEALTHY_BACKEND, Duration.ofSeconds(5));

        assertError(send("/apps/demo/web/"), GatewayError.NO_HEALTHY_BACKEND);
    }

    @Test
    void shouldAnswerNotFoundForAnUnknownRoute() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "ok"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        assertError(send("/apps/demo/other/"), GatewayError.ROUTE_NOT_FOUND);
        assertTrue(backend.received().isEmpty());
    }

    @Test
    void shouldReturnTheRequestSlotAfterForwarding() throws Exception {

        RecordingBackend backend = backend(RecordingBackendResponses.text(200, "ok"));
        startGateway(backend.port(), Duration.ofSeconds(5));

        for (int index = 0; index < 20; index++) {
            assertEquals(200, send("/apps/demo/web/" + index).statusCode());
        }

        awaitPermits();
    }

    @Test
    void shouldRejectInvalidConstruction() {

        ErrorResponses errors = new ErrorResponses(CLOCK);

        assertThrows(IllegalArgumentException.class,
                () -> new ReverseProxy(Duration.ZERO, Duration.ofSeconds(1), 1, errors, logs::add));
        assertThrows(IllegalArgumentException.class,
                () -> new ReverseProxy(Duration.ofSeconds(1), Duration.ofSeconds(-1), 1, errors, logs::add));
        assertThrows(IllegalArgumentException.class,
                () -> new ReverseProxy(Duration.ofSeconds(1), Duration.ofSeconds(1), -1, errors, logs::add));
    }

    @Test
    void shouldParseOnlyPlainContentLengths() {

        assertEquals(12, ReverseProxy.contentLength("12").getAsLong());
        assertEquals(0, ReverseProxy.contentLength("0").getAsLong());
        assertTrue(ReverseProxy.contentLength(null).isEmpty());
        assertTrue(ReverseProxy.contentLength("").isEmpty());
        assertTrue(ReverseProxy.contentLength("-1").isEmpty());
        assertTrue(ReverseProxy.contentLength("1 2").isEmpty());
        assertTrue(ReverseProxy.contentLength("+5").isEmpty());
        assertTrue(ReverseProxy.contentLength("9".repeat(19)).isEmpty());
    }

    // ========================================================
    // Helpers
    // ========================================================

    private RecordingBackend backend(RecordingBackend.Responder responder) throws IOException {
        RecordingBackend backend = new RecordingBackend(responder);
        resources.add(backend);
        return backend;
    }

    private RawBackend rawBackend(RawBackend.Script script) throws IOException {
        RawBackend backend = new RawBackend(script);
        resources.add(backend);
        return backend;
    }

    private void startGateway(int backendPort, Duration requestTimeout) throws IOException {
        Backend backend = new Backend(UUID.randomUUID(), backendPort, Instant.now());
        startGateway(route -> ROUTE.equals(route)
                ? new BackendSelector.Selected(backend)
                : BackendSelector.Selection.UNKNOWN_ROUTE, requestTimeout);
    }

    private void startGateway(BackendSelector selector, Duration requestTimeout) throws IOException {

        ErrorResponses errors = new ErrorResponses(CLOCK);
        ReverseProxy proxy = new ReverseProxy(Duration.ofSeconds(1), requestTimeout, BODY_LIMIT, errors, logs::add);
        resources.add(proxy);

        gateway = GatewayServer.start(new InetSocketAddress("127.0.0.1", 0), 4,
                new ProxyDispatcher(selector, proxy, errors), errors, logs::add, Duration.ZERO);
        resources.add(gateway);
    }

    private HttpRequest.Builder request(String target) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + gateway.address().getPort() + target))
                .header(RequestIds.HEADER, REQUEST_ID)
                .timeout(Duration.ofSeconds(30));
    }

    private HttpResponse<String> send(String target) throws Exception {
        return client.send(request(target).build(), HttpResponse.BodyHandlers.ofString());
    }

    private String raw(String request) throws IOException {

        try (Socket socket = new Socket("127.0.0.1", gateway.address().getPort())) {

            socket.setSoTimeout(20_000);
            socket.getOutputStream().write(ascii(request));
            socket.getOutputStream().flush();

            InputStream input = socket.getInputStream();
            StringBuilder response = new StringBuilder();
            byte[] buffer = new byte[8192];

            try {
                int read;
                while ((read = input.read(buffer)) != -1) {
                    response.append(new String(buffer, 0, read, StandardCharsets.ISO_8859_1));
                }
            } catch (SocketException reset) {
                // An aborted answer can end with a reset; a timeout fails the test.
            }

            return response.toString();
        }
    }

    // The client receives the answer before the handler returns its slot.
    private void awaitPermits() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (gateway.availablePermits() != 4 && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }
        assertEquals(4, gateway.availablePermits());
    }

    // The gateway logs a failure after it has answered the client.
    private void assertOnlyLog(String line) throws InterruptedException {
        awaitLog(line);
        assertEquals(List.of(line), logs);
    }

    private void awaitLog(String line) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!logs.contains(line) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertTrue(logs.contains(line), logs.toString());
    }

    private static void assertError(HttpResponse<String> response, GatewayError error) throws IOException {

        assertEquals(error.status(), response.statusCode());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());

        JsonNode body = JSON.readTree(response.body());
        assertEquals(error.name(), body.get("code").asText());
        assertEquals(error.message(), body.get("message").asText());
        assertEquals(4, body.size());
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    /** Ready-made answers of the recording backend. */
    static final class RecordingBackendResponses {

        private RecordingBackendResponses() {
        }

        static RecordingBackend.Responder text(int status, String text) {
            return (exchange, received) -> {
                byte[] body = text.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            };
        }
    }
}
