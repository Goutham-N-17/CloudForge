package com.cloudforge.gateway.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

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
                GatewayConfig.MAX_CONCURRENT_REQUESTS, "8"
        ));

        assertEquals("127.0.0.2", config.listenAddress().getAddress().getHostAddress());
        assertEquals(18090, config.listenAddress().getPort());
        assertEquals(URI.create("http://localhost:9090"), config.controlPlaneUrl());
        assertEquals(Duration.ofMillis(250), config.upstreamConnectTimeout());
        assertEquals(Duration.ofMillis(3000), config.upstreamRequestTimeout());
        assertEquals(0, config.maxRequestBodyBytes());
        assertEquals(8, config.maxConcurrentRequests());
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
    void shouldValidateDirectConstruction() {

        InetSocketAddress loopback = new InetSocketAddress("127.0.0.1", 8090);
        URI url = URI.create("http://127.0.0.1:8080");

        assertThrows(IllegalArgumentException.class, () -> new GatewayConfig(
                new InetSocketAddress("0.0.0.0", 8090), url,
                Duration.ofSeconds(1), Duration.ofSeconds(10), 1, 1));

        assertThrows(IllegalArgumentException.class, () -> new GatewayConfig(
                loopback, url, Duration.ofMillis(50), Duration.ofSeconds(10), 1, 1));

        assertThrows(NullPointerException.class, () -> new GatewayConfig(
                loopback, null, Duration.ofSeconds(1), Duration.ofSeconds(10), 1, 1));
    }
}
