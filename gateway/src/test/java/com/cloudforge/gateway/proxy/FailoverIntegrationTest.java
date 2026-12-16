package com.cloudforge.gateway.proxy;

import com.cloudforge.gateway.backend.Backend;
import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.backend.RouteTable;
import com.cloudforge.gateway.balance.ActiveBackupStrategy;
import com.cloudforge.gateway.balance.BalancingStrategy;
import com.cloudforge.gateway.balance.LoadBalancer;
import com.cloudforge.gateway.balance.RoundRobinStrategy;
import com.cloudforge.gateway.health.HealthMonitor;
import com.cloudforge.gateway.health.HealthPolicy;
import com.cloudforge.gateway.health.HealthState;
import com.cloudforge.gateway.health.HttpHealthProbe;
import com.cloudforge.gateway.http.ErrorResponses;
import com.cloudforge.gateway.http.GatewayError;
import com.cloudforge.gateway.http.GatewayServer;
import com.cloudforge.gateway.route.RouteKey;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.BindException;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The gateway with real backends, the health monitor, the load
 * balancer and the reverse proxy: backends fail, recover and leave
 * the route table while requests continue.
 */
class FailoverIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC);
    private static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");
    private static final RouteKey ROUTE = new RouteKey("demo", "web");
    private static final HealthPolicy FAST =
            new HealthPolicy(Duration.ofMillis(200), Duration.ofMillis(200), 3, 2);
    private static final String PROBE_AGENT = "cloudforge-gateway-health";

    private final HttpClient client = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final BackendRegistry registry = new BackendRegistry();
    private final List<String> logs = new CopyOnWriteArrayList<>();
    private final List<AutoCloseable> resources = new ArrayList<>();
    private HealthMonitor health;
    private GatewayServer gateway;

    @AfterEach
    void close() throws Exception {
        for (int i = resources.size() - 1; i >= 0; i--) {
            resources.get(i).close();
        }
    }

    @Test
    void shouldSendNewRequestsOnlyToTheHealthyBackendAfterAFailure() throws Exception {

        RecordingBackend first = backend("first");
        RecordingBackend second = backend("second");
        Backend firstBackend = route(first, 0);
        Backend secondBackend = route(second, 1);

        start(new RoundRobinStrategy(), firstBackend, secondBackend);
        awaitState(firstBackend, HealthState.HEALTHY);
        awaitState(secondBackend, HealthState.HEALTHY);

        assertEquals(List.of("first", "second", "first", "second"), bodies(4));

        first.close();
        awaitState(firstBackend, HealthState.UNHEALTHY);

        assertEquals(List.of("second", "second", "second", "second", "second", "second"), bodies(6));
    }

    @Test
    void shouldAnswerServiceUnavailableWhenEveryBackendFailedAndServeAgainAfterRecovery() throws Exception {

        RecordingBackend first = backend("first");
        RecordingBackend second = backend("second");
        Backend firstBackend = route(first, 0);
        Backend secondBackend = route(second, 1);

        start(new RoundRobinStrategy(), firstBackend, secondBackend);
        awaitState(firstBackend, HealthState.HEALTHY);
        awaitState(secondBackend, HealthState.HEALTHY);

        first.close();
        second.close();
        awaitState(firstBackend, HealthState.UNHEALTHY);
        awaitState(secondBackend, HealthState.UNHEALTHY);

        HttpResponse<String> unavailable = get("/item");

        assertEquals(503, unavailable.statusCode());
        assertEquals(GatewayError.NO_HEALTHY_BACKEND.name(), JSON.readTree(unavailable.body()).get("code").asText());
        assertTrue(!unavailable.body().contains("127.0.0.1"), unavailable.body());

        RecordingBackend restarted = restart(secondBackend.hostPort(), "second again");
        awaitState(secondBackend, HealthState.HEALTHY);

        assertEquals(List.of("second again", "second again"), bodies(2));
        assertEquals(2, applicationRequests(restarted));
    }

    @Test
    void shouldFailOverToTheBackupAndReturnToThePrimary() throws Exception {

        RecordingBackend primary = backend("primary");
        RecordingBackend backup = backend("backup");
        Backend primaryBackend = route(primary, 0);
        Backend backupBackend = route(backup, 1);

        start(new ActiveBackupStrategy(), backupBackend, primaryBackend);
        awaitState(primaryBackend, HealthState.HEALTHY);
        awaitState(backupBackend, HealthState.HEALTHY);

        assertEquals(List.of("primary", "primary", "primary"), bodies(3));
        assertEquals(0, applicationRequests(backup));

        primary.close();
        awaitState(primaryBackend, HealthState.UNHEALTHY);

        assertEquals(List.of("backup", "backup", "backup"), bodies(3));

        restart(primaryBackend.hostPort(), "primary again");
        awaitState(primaryBackend, HealthState.HEALTHY);

        assertEquals(List.of("primary again", "primary again"), bodies(2));
        assertEquals(3, applicationRequests(backup));
    }

    @Test
    void shouldStopSendingRequestsToABackendRemovedFromTheTable() throws Exception {

        RecordingBackend first = backend("first");
        RecordingBackend second = backend("second");
        Backend firstBackend = route(first, 0);
        Backend secondBackend = route(second, 1);

        start(new RoundRobinStrategy(), firstBackend, secondBackend);
        awaitState(firstBackend, HealthState.HEALTHY);
        awaitState(secondBackend, HealthState.HEALTHY);

        bodies(2);
        registry.replace(new RouteTable(T0.plusSeconds(10), Map.of(ROUTE, List.of(secondBackend))));

        assertEquals(List.of("second", "second", "second", "second"), bodies(4));
        assertEquals(1, applicationRequests(first));

        registry.replace(new RouteTable(T0.plusSeconds(20), Map.of()));

        assertEquals(404, get("/item").statusCode());
    }

    @Test
    void shouldNotRetryARequestThatFailedAtItsBackend() throws Exception {

        RecordingBackend primary = new RecordingBackend((exchange, received) -> {
            if (received.method().equals("POST")) {
                throw new IOException("connection lost while processing");
            }
            answer(exchange, "primary");
        });
        resources.add(primary);
        RecordingBackend backup = backend("backup");
        Backend primaryBackend = route(primary, 0);
        Backend backupBackend = route(backup, 1);

        start(new ActiveBackupStrategy(), primaryBackend, backupBackend);
        awaitState(primaryBackend, HealthState.HEALTHY);
        awaitState(backupBackend, HealthState.HEALTHY);

        HttpResponse<String> failed = client.send(request("/orders")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"order\":1}")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(502, failed.statusCode());
        assertEquals(1, primary.received().stream().filter(r -> r.method().equals("POST")).count());
        assertEquals(0, backup.received().stream().filter(r -> r.method().equals("POST")).count());

        // One failed request does not make the backend unhealthy; only probes do.
        assertEquals(Optional.of(HealthState.HEALTHY), health.state(primaryBackend));
        assertEquals(List.of("primary"), bodies(1));
    }

    @Test
    void shouldNotSendRequestsToABackendBeforeItsFirstSuccessfulProbe() throws Exception {

        RecordingBackend first = backend("first");
        Backend firstBackend = route(first, 0);
        Backend silent = new Backend(UUID.randomUUID(), unusedPort(), T0.plusSeconds(1));

        start(new RoundRobinStrategy(), firstBackend, silent);
        awaitState(firstBackend, HealthState.HEALTHY);

        assertEquals(List.of("first", "first", "first", "first"), bodies(4));
        assertTrue(health.state(silent).filter(HealthState.HEALTHY::equals).isEmpty());
    }

    // ========================================================
    // Helpers
    // ========================================================

    private void start(BalancingStrategy strategy, Backend... backends) throws IOException {

        registry.replace(new RouteTable(T0, Map.of(ROUTE, List.of(backends))));

        health = new HealthMonitor(registry, new HttpHealthProbe(FAST.timeout()), FAST, logs::add);
        resources.add(health);

        ErrorResponses errors = new ErrorResponses(CLOCK);
        ReverseProxy proxy = new ReverseProxy(Duration.ofSeconds(1), Duration.ofSeconds(10), 1024, errors, logs::add);
        resources.add(proxy);

        gateway = GatewayServer.start(new InetSocketAddress("127.0.0.1", 0), 8,
                new ProxyDispatcher(new LoadBalancer(registry, health, strategy), proxy, errors),
                errors, logs::add, Duration.ZERO);
        resources.add(gateway);

        health.start();
    }

    private RecordingBackend backend(String name) throws IOException {
        RecordingBackend backend = new RecordingBackend((exchange, received) -> answer(exchange, name));
        resources.add(backend);
        return backend;
    }

    private RecordingBackend restart(int port, String name) throws Exception {

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);

        while (true) {
            try {
                RecordingBackend backend = new RecordingBackend(port, (exchange, received) -> answer(exchange, name));
                resources.add(backend);
                return backend;
            } catch (BindException busy) {
                if (System.nanoTime() > deadline) {
                    throw busy;
                }
                Thread.sleep(50);
            }
        }
    }

    private static void answer(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static Backend route(RecordingBackend backend, int order) {
        return new Backend(UUID.randomUUID(), backend.port(), T0.plusSeconds(order));
    }

    private void awaitState(Backend backend, HealthState state) throws InterruptedException {

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);

        while (!health.state(backend).equals(Optional.of(state)) && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }

        assertEquals(Optional.of(state), health.state(backend), logs.toString());
    }

    private List<String> bodies(int count) throws Exception {

        List<String> bodies = new ArrayList<>();

        for (int i = 0; i < count; i++) {
            HttpResponse<String> response = get("/item");
            assertEquals(200, response.statusCode(), response.body());
            bodies.add(response.body());
        }

        return bodies;
    }

    private HttpResponse<String> get(String path) throws Exception {
        return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(
                        "http://127.0.0.1:" + gateway.address().getPort() + "/apps/demo/web" + path))
                .timeout(Duration.ofSeconds(30));
    }

    private static long applicationRequests(RecordingBackend backend) {
        return backend.received().stream()
                .filter(received -> !PROBE_AGENT.equals(received.header("User-Agent")))
                .count();
    }

    private static int unusedPort() throws IOException {
        try (java.net.ServerSocket socket = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }
}
