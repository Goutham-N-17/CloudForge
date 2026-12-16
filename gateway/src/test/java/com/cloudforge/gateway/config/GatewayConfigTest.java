package com.cloudforge.gateway.config;

import com.cloudforge.gateway.balance.BalancingMode;
import com.cloudforge.gateway.health.HealthPolicy;
import com.cloudforge.gateway.limit.RateLimitPolicy;
import com.cloudforge.gateway.limit.RateLimitSettings;
import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GatewayConfigTest {

    @Test
    void shouldUseSafeDefaults() {

        GatewayConfig config = GatewayConfig.fromEnvironment(Map.of());

        assertEquals("127.0.0.1", config.listenAddress().getAddress().getHostAddress());
        assertEquals(8090, config.listenAddress().getPort());
        assertEquals(URI.create("http://127.0.0.1:8080"), config.controlPlaneUrl());
        assertEquals(Duration.ofSeconds(1), config.upstreamConnectTimeout());
        assertEquals(Duration.ofSeconds(10), config.upstreamRequestTimeout());
        assertEquals(1_048_576, config.maxRequestBodyBytes());
        assertEquals(64, config.maxConcurrentRequests());
        assertEquals("", config.gatewayToken());
        assertFalse(config.hasGatewayToken());
        assertEquals(Duration.ofSeconds(2), config.routePollInterval());
    }

    @Test
    void shouldReadEveryValue() {

        GatewayConfig config = GatewayConfig.fromEnvironment(Map.of(
                GatewayConfig.HOST, "127.0.0.2",
                GatewayConfig.PORT, "18090",
                GatewayConfig.CONTROL_PLANE_URL, "http://localhost:9090/",
                GatewayConfig.CONNECT_TIMEOUT_MS, "250",
                GatewayConfig.REQUEST_TIMEOUT_MS, "3000",
                GatewayConfig.MAX_BODY_BYTES, "0",
                GatewayConfig.MAX_CONCURRENT_REQUESTS, "8",
                GatewayConfig.GATEWAY_TOKEN, "Token-With_Symbols.123~",
                GatewayConfig.ROUTE_POLL_MS, "500"
        ));

        assertEquals("127.0.0.2", config.listenAddress().getAddress().getHostAddress());
        assertEquals(18090, config.listenAddress().getPort());
        assertEquals(URI.create("http://localhost:9090"), config.controlPlaneUrl());
        assertEquals(Duration.ofMillis(250), config.upstreamConnectTimeout());
        assertEquals(Duration.ofMillis(3000), config.upstreamRequestTimeout());
        assertEquals(0, config.maxRequestBodyBytes());
        assertEquals(8, config.maxConcurrentRequests());
        assertEquals("Token-With_Symbols.123~", config.gatewayToken());
        assertTrue(config.hasGatewayToken());
        assertEquals(Duration.ofMillis(500), config.routePollInterval());
    }

    @Test
    void shouldNeverPrintTheGatewayToken() {

        GatewayConfig config = GatewayConfig.fromEnvironment(Map.of(
                GatewayConfig.GATEWAY_TOKEN, "very-secret-gateway-token"));

        assertFalse(config.toString().contains("very-secret-gateway-token"));
        assertTrue(config.toString().contains("gatewayToken=<set>"));
        assertTrue(GatewayConfig.fromEnvironment(Map.of()).toString().contains("gatewayToken=<none>"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"has space", "tab\tinside", "line\nbreak", "ümlaut"})
    void shouldRejectInvalidGatewayTokens(String token) {

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(GatewayConfig.GATEWAY_TOKEN, token)));

        assertFalse(exception.getMessage().contains(token));
    }

    @Test
    void shouldRejectAnOverlongGatewayToken() {

        assertTrue(GatewayConfig.fromEnvironment(Map.of(GatewayConfig.GATEWAY_TOKEN, "a".repeat(512)))
                .hasGatewayToken());
        assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(GatewayConfig.GATEWAY_TOKEN, "a".repeat(513))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"199", "60001", "-1", "2s"})
    void shouldRejectInvalidPollIntervals(String value) {
        assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(GatewayConfig.ROUTE_POLL_MS, value)));
    }

    @Test
    void shouldAcceptIpv6Loopback() {

        GatewayConfig config = GatewayConfig.fromEnvironment(Map.of(GatewayConfig.HOST, "::1"));

        assertTrue(config.listenAddress().getAddress().isLoopbackAddress());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0.0.0", "10.0.0.5", "192.168.1.10", "localhost", "example.org", "", "127.0.0"})
    void shouldRejectListenerOutsideLoopback(String host) {

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(GatewayConfig.HOST, host)));

        assertFalse(!host.isEmpty() && failure.getMessage().contains(host),
                "The message must not repeat the configured value");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "65536", "-1", "80a", " 8090", "99999999999"})
    void shouldRejectInvalidPort(String port) {

        assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(GatewayConfig.PORT, port)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ftp://127.0.0.1:8080",
            "http://user:secret@127.0.0.1:8080",
            "http://127.0.0.1:8080/api",
            "http://127.0.0.1:8080?x=1",
            "http://127.0.0.1:8080#part",
            "http://10.0.0.5:8080",
            "http://control-plane:8080",
            "127.0.0.1:8080",
            "not a url",
            " "
    })
    void shouldRejectUnsafeControlPlaneUrl(String url) {

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(GatewayConfig.CONTROL_PLANE_URL, url)));

        assertFalse(failure.getMessage().contains("secret"));
    }

    @Test
    void shouldAllowHttpsToAnyHost() {

        GatewayConfig config = GatewayConfig.fromEnvironment(Map.of(
                GatewayConfig.CONTROL_PLANE_URL, "https://control-plane.internal:8443"));

        assertEquals(URI.create("https://control-plane.internal:8443"), config.controlPlaneUrl());
    }

    @Test
    void shouldRejectValuesOutsideTheirBounds() {

        Map<String, String> invalid = new HashMap<>();
        invalid.put(GatewayConfig.CONNECT_TIMEOUT_MS, "99");
        invalid.put(GatewayConfig.REQUEST_TIMEOUT_MS, "300001");
        invalid.put(GatewayConfig.MAX_BODY_BYTES, "16777217");
        invalid.put(GatewayConfig.MAX_CONCURRENT_REQUESTS, "0");

        invalid.forEach((name, value) -> assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(name, value)), name));

        assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(GatewayConfig.MAX_CONCURRENT_REQUESTS, "1025")));
    }

    @Test
    void shouldReadTheBalancingMode() {

        assertEquals(BalancingMode.ROUND_ROBIN, GatewayConfig.fromEnvironment(Map.of()).balancing());
        assertEquals(BalancingMode.ACTIVE_BACKUP, GatewayConfig.fromEnvironment(
                Map.of(GatewayConfig.BALANCING, "active-backup")).balancing());
        assertEquals(BalancingMode.ROUND_ROBIN, GatewayConfig.fromEnvironment(
                Map.of(GatewayConfig.BALANCING, "round-robin")).balancing());
        assertTrue(GatewayConfig.fromEnvironment(Map.of(GatewayConfig.BALANCING, "active-backup"))
                .toString().contains("balancing=active-backup"));
    }

    @Test
    void shouldReadTheHealthPolicy() {

        assertEquals(GatewayConfig.DEFAULT_HEALTH, GatewayConfig.fromEnvironment(Map.of()).health());
        assertEquals(new HealthPolicy(Duration.ofMillis(200), Duration.ofMillis(100), 2, 1),
                GatewayConfig.fromEnvironment(Map.of(
                        GatewayConfig.HEALTH_INTERVAL_MS, "200",
                        GatewayConfig.HEALTH_TIMEOUT_MS, "100",
                        GatewayConfig.HEALTH_FAILURES, "2",
                        GatewayConfig.HEALTH_SUCCESSES, "1")).health());
    }

    @Test
    void shouldRefuseInvalidHealthSettings() {

        for (Map<String, String> environment : List.of(
                Map.of(GatewayConfig.HEALTH_INTERVAL_MS, "99"),
                Map.of(GatewayConfig.HEALTH_INTERVAL_MS, "60001"),
                Map.of(GatewayConfig.HEALTH_TIMEOUT_MS, "49"),
                Map.of(GatewayConfig.HEALTH_FAILURES, "0"),
                Map.of(GatewayConfig.HEALTH_SUCCESSES, "11"),
                Map.of(GatewayConfig.HEALTH_SUCCESSES, "two"))) {
            assertThrows(IllegalArgumentException.class, () -> GatewayConfig.fromEnvironment(environment),
                    environment.toString());
        }

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(
                        GatewayConfig.HEALTH_INTERVAL_MS, "500",
                        GatewayConfig.HEALTH_TIMEOUT_MS, "600")));

        assertEquals("CLOUDFORGE_GATEWAY_HEALTH_TIMEOUT_MS must not be greater than "
                + "CLOUDFORGE_GATEWAY_HEALTH_INTERVAL_MS", error.getMessage());
    }

    @Test
    void shouldLimitEveryRouteByDefault() {

        RateLimitSettings settings = GatewayConfig.fromEnvironment(Map.of()).rateLimit();

        assertEquals(GatewayConfig.DEFAULT_RATE_LIMIT, settings);
        assertEquals(Optional.of(RateLimitPolicy.perSecond(100, 50)),
                settings.policies().forRoute(new RouteKey("demo", "web")));
        assertEquals(10_000, settings.maxKeys());
        assertTrue(settings.trustedProxies().isEmpty());
    }

    @Test
    void shouldReadRateLimitSettings() {

        RateLimitSettings settings = GatewayConfig.fromEnvironment(Map.of(
                GatewayConfig.RATE_CAPACITY, "5",
                GatewayConfig.RATE_PER_SECOND, "2",
                GatewayConfig.RATE_ROUTES, "demo/api=50:25,demo/open=off",
                GatewayConfig.RATE_MAX_KEYS, "100",
                GatewayConfig.TRUSTED_PROXIES, "10.0.0.2, ::1")).rateLimit();

        assertEquals(Optional.of(RateLimitPolicy.perSecond(5, 2)),
                settings.policies().forRoute(new RouteKey("demo", "web")));
        assertEquals(Optional.of(RateLimitPolicy.perSecond(50, 25)),
                settings.policies().forRoute(new RouteKey("demo", "api")));
        assertEquals(Optional.empty(), settings.policies().forRoute(new RouteKey("demo", "open")));
        assertEquals(100, settings.maxKeys());
        assertEquals(2, settings.trustedProxies().size());
    }

    @Test
    void shouldDisableTheDefaultLimitWithCapacityZero() {

        RateLimitSettings settings = GatewayConfig.fromEnvironment(Map.of(
                GatewayConfig.RATE_CAPACITY, "0",
                GatewayConfig.RATE_ROUTES, "demo/api=5:1")).rateLimit();

        assertEquals(Optional.empty(), settings.policies().forRoute(new RouteKey("demo", "web")));
        assertTrue(settings.policies().forRoute(new RouteKey("demo", "api")).isPresent());
    }

    @Test
    void shouldRefuseInvalidRateLimitSettingsWithoutEchoingThem() {

        for (Map<String, String> environment : List.of(
                Map.of(GatewayConfig.RATE_CAPACITY, "1000001"),
                Map.of(GatewayConfig.RATE_PER_SECOND, "0"),
                Map.of(GatewayConfig.RATE_MAX_KEYS, "99"),
                Map.of(GatewayConfig.RATE_ROUTES, "demo/web=secret"),
                Map.of(GatewayConfig.TRUSTED_PROXIES, "proxy.secret.example"),
                Map.of(GatewayConfig.TRUSTED_PROXIES, "10.0.0.1,"))) {

            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> GatewayConfig.fromEnvironment(environment), environment.toString());
            assertFalse(error.getMessage().contains("secret"), error.getMessage());
        }
    }

    @Test
    void shouldRefuseAnUnknownBalancingModeWithoutEchoingIt() {

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> GatewayConfig.fromEnvironment(Map.of(GatewayConfig.BALANCING, "least-secret")));

        assertEquals("CLOUDFORGE_GATEWAY_BALANCING must be round-robin or active-backup", error.getMessage());
    }

    @Test
    void shouldValidateDirectConstruction() {

        InetSocketAddress loopback = new InetSocketAddress("127.0.0.1", 8090);
        URI url = URI.create("http://127.0.0.1:8080");

        assertThrows(IllegalArgumentException.class, () -> new GatewayConfig(
                new InetSocketAddress("0.0.0.0", 8090), url,
                Duration.ofSeconds(1), Duration.ofSeconds(10), 1, 1, "", Duration.ofSeconds(2), BalancingMode.ROUND_ROBIN, GatewayConfig.DEFAULT_HEALTH,
                GatewayConfig.DEFAULT_RATE_LIMIT));

        assertThrows(IllegalArgumentException.class, () -> new GatewayConfig(
                loopback, url, Duration.ofMillis(50), Duration.ofSeconds(10), 1, 1, "", Duration.ofSeconds(2), BalancingMode.ROUND_ROBIN, GatewayConfig.DEFAULT_HEALTH,
                GatewayConfig.DEFAULT_RATE_LIMIT));

        assertThrows(NullPointerException.class, () -> new GatewayConfig(
                loopback, null, Duration.ofSeconds(1), Duration.ofSeconds(10), 1, 1, "", Duration.ofSeconds(2), BalancingMode.ROUND_ROBIN, GatewayConfig.DEFAULT_HEALTH,
                GatewayConfig.DEFAULT_RATE_LIMIT));

        assertThrows(NullPointerException.class, () -> new GatewayConfig(
                loopback, url, Duration.ofSeconds(1), Duration.ofSeconds(10), 1, 1, null, Duration.ofSeconds(2), BalancingMode.ROUND_ROBIN, GatewayConfig.DEFAULT_HEALTH,
                GatewayConfig.DEFAULT_RATE_LIMIT));
    }
}
