package com.cloudforge.gateway.backend;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class ControlPlaneRouteSourceTest {

    private static final String TOKEN = "gateway-token-value-1234567890";

    private static final String ANSWER = """
            {"generatedAt": "2026-12-16T10:00:05Z", "routes": [
              {"project": "demo", "application": "web", "backends": [
                {"deploymentId": "00000000-0000-0000-0000-000000000001", "hostPort": 18081,
                 "createdAt": "2026-12-16T10:00:01Z"}]}]}
            """;

    @FunctionalInterface
    interface Handler {
        void handle(HttpExchange exchange) throws IOException;
    }

    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private HttpServer controlPlane;
    private ControlPlaneRouteSource source;

    @AfterEach
    void stop() {
        if (source != null) {
            source.close();
        }
        if (controlPlane != null) {
            controlPlane.stop(0);
        }
        executor.shutdownNow();
    }

    @Test
    void shouldReadTheRoutesWithTheGatewayToken() throws Exception {

        start(exchange -> answer(exchange, 200, ANSWER));

        RouteTable table = source.fetch();

        assertEquals(1, table.backendCount());
        assertEquals(List.of("Bearer " + TOKEN), authorizations);
        assertEquals(List.of("/api/v1/gateway/routes"), paths);
    }

    @Test
    void shouldReportARefusedToken() throws Exception {

        start(exchange -> answer(exchange, 401, "{\"code\":\"AUTHENTICATION_FAILED\"}"));

        assertFailure("The Control Plane refused the gateway token");
    }

    @Test
    void shouldReportOtherStatusesWithoutTheBody() throws Exception {

        start(exchange -> answer(exchange, 500, "secret detail"));

        assertFailure("The Control Plane answered with status 500");
    }

    @Test
    void shouldNotFollowRedirects() throws Exception {

        start(exchange -> {
            exchange.getResponseHeaders().set("Location", "http://127.0.0.1:1/steal");
            exchange.sendResponseHeaders(302, -1);
        });

        assertFailure("The Control Plane answered with status 302");
        assertEquals(1, authorizations.size());
    }

    @Test
    void shouldRefuseAnAnswerAboveTheLimit() throws Exception {

        start(exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream output = exchange.getResponseBody()) {
                byte[] chunk = new byte[64 * 1024];
                for (int written = 0; written <= ControlPlaneRouteSource.MAX_ANSWER_BYTES; written += chunk.length) {
                    output.write(chunk);
                }
            } catch (IOException closedByGateway) {
                // The gateway stops reading at the limit.
            }
        });

        assertFailure("The route answer is too large");
    }

    @Test
    void shouldReportAnUnreachableControlPlane() throws Exception {

        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        source = new ControlPlaneRouteSource(URI.create("http://127.0.0.1:" + closedPort), TOKEN,
                Duration.ofSeconds(1), Duration.ofSeconds(2));

        assertFailure("The Control Plane could not be reached");
    }

    @Test
    void shouldReportATimeout() throws Exception {

        start(exchange -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }, Duration.ofMillis(500));

        assertFailure("The Control Plane did not answer in time");
    }

    @Test
    void shouldRequireAToken() {
        assertThrows(IllegalArgumentException.class, () -> new ControlPlaneRouteSource(
                URI.create("http://127.0.0.1:8080"), "", Duration.ofSeconds(1), Duration.ofSeconds(1)));
    }

    /**
     * Starts the Control Plane stand-in with a request timeout that an
     * answer meets also on one busy CPU, where the first request of a
     * new HTTP client took longer than 500 ms.
     */
    private void start(Handler handler) throws IOException {
        start(handler, Duration.ofSeconds(10));
    }

    private void start(Handler handler, Duration requestTimeout) throws IOException {

        controlPlane = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        controlPlane.createContext("/", exchange -> {
            try (exchange) {
                authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
                paths.add(exchange.getRequestURI().getPath());
                handler.handle(exchange);
            }
        });
        controlPlane.setExecutor(executor);
        controlPlane.start();

        source = new ControlPlaneRouteSource(
                URI.create("http://127.0.0.1:" + controlPlane.getAddress().getPort()),
                TOKEN, Duration.ofSeconds(1), requestTimeout);
    }

    private void assertFailure(String message) {
        RouteFetchException exception = assertThrows(RouteFetchException.class, () -> source.fetch());
        assertEquals(message, exception.getMessage());
        assertFalse(exception.getMessage().contains(TOKEN));
    }

    private static void answer(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
