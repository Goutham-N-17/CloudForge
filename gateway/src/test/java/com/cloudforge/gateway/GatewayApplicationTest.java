package com.cloudforge.gateway;

import com.cloudforge.gateway.backend.BackendRegistry;
import com.cloudforge.gateway.backend.RoutePoller;
import com.cloudforge.gateway.balance.BalancingMode;
import com.cloudforge.gateway.config.GatewayConfig;
import com.cloudforge.gateway.http.GatewayServer;
import com.cloudforge.gateway.http.RouteDispatcher;
import com.cloudforge.gateway.proxy.BackendSelector;
import com.cloudforge.gateway.proxy.ReverseProxy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class GatewayApplicationTest {

    @Test
    void shouldReportInvalidConfigurationWithoutTheValue() {

        ByteArrayOutputStream err = new ByteArrayOutputStream();

        Optional<GatewayConfig> config = GatewayApplication.configure(
                Map.of(GatewayConfig.CONTROL_PLANE_URL, "http://user:hunter2@10.1.1.1:8080"),
                new PrintStream(err, true, StandardCharsets.UTF_8));

        String output = err.toString(StandardCharsets.UTF_8);

        assertTrue(config.isEmpty());
        assertTrue(output.startsWith("Invalid gateway configuration: "), output);
        assertFalse(output.contains("hunter2"));
        assertFalse(output.contains("10.1.1.1"));
    }

    @Test
    void shouldStartAndStopWithValidConfiguration() throws Exception {

        List<String> logs = new CopyOnWriteArrayList<>();

        GatewayConfig config = new GatewayConfig(
                new InetSocketAddress("127.0.0.1", 0),
                URI.create("http://127.0.0.1:8080"),
                Duration.ofSeconds(1),
                Duration.ofSeconds(10),
                1024,
                4,
                "",
                Duration.ofSeconds(2), BalancingMode.ROUND_ROBIN, GatewayConfig.DEFAULT_HEALTH,
                GatewayConfig.DEFAULT_RATE_LIMIT);

        try (GatewayServer server = GatewayApplication.start(config, RouteDispatcher.NONE, logs::add)) {

            int port = server.address().getPort();

            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/gateway/health")).build(),
                    HttpResponse.BodyHandlers.ofString());

            assertEquals(200, response.statusCode());
            assertEquals(List.of("Gateway listening on 127.0.0.1:" + port), logs);
            assertEquals(4, server.availablePermits());
        }
    }

    @Test
    void shouldAnswerNotFoundForRoutesWithoutBackends() throws Exception {

        List<String> logs = new CopyOnWriteArrayList<>();

        GatewayConfig config = new GatewayConfig(
                new InetSocketAddress("127.0.0.1", 0),
                URI.create("http://127.0.0.1:8080"),
                Duration.ofSeconds(1),
                Duration.ofSeconds(10),
                1024,
                4,
                "",
                Duration.ofSeconds(2), BalancingMode.ROUND_ROBIN, GatewayConfig.DEFAULT_HEALTH,
                GatewayConfig.DEFAULT_RATE_LIMIT);

        try (ReverseProxy proxy = GatewayApplication.proxy(config, logs::add);
             GatewayServer server = GatewayApplication.start(
                     config, GatewayApplication.dispatcher(BackendSelector.NONE, proxy), logs::add)) {

            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create(
                            "http://127.0.0.1:" + server.address().getPort() + "/apps/demo/web/")).build(),
                    HttpResponse.BodyHandlers.ofString());

            assertEquals(404, response.statusCode());
            assertTrue(response.body().contains("\"ROUTE_NOT_FOUND\""), response.body());
        }
    }

    @Test
    void shouldStartWithoutRoutesWhenNoGatewayTokenIsConfigured() {

        List<String> logs = new CopyOnWriteArrayList<>();
        GatewayConfig config = GatewayConfig.fromEnvironment(Map.of());

        assertTrue(GatewayApplication.routes(config, new BackendRegistry(), logs::add).isEmpty());
        assertEquals(List.of("No gateway token is configured; the gateway has no routes"), logs);
    }

    @Test
    void shouldPollRoutesWhenAGatewayTokenIsConfigured() {

        List<String> logs = new CopyOnWriteArrayList<>();
        GatewayConfig config = GatewayConfig.fromEnvironment(
                Map.of(GatewayConfig.GATEWAY_TOKEN, "configured-gateway-token"));

        Optional<RoutePoller> poller = GatewayApplication.routes(config, new BackendRegistry(), logs::add);

        assertTrue(poller.isPresent());
        poller.get().close();
        assertTrue(logs.isEmpty(), logs.toString());
    }

    @Test
    void shouldPrefixLogLinesWithTime() {

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        GatewayApplication.logTo(new PrintStream(out, true, StandardCharsets.UTF_8)).accept("ready");

        String line = out.toString(StandardCharsets.UTF_8).strip();

        assertTrue(line.matches("\\d{4}-\\d{2}-\\d{2}T\\S+Z ready"), line);
    }
}
