package com.cloudforge.agent.client;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.json.AgentJson;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Isolated
class ControlPlaneTransportSecurityTest {

    private HttpServer controlPlaneServer;

    private HttpServer proxyServer;

    private ProxySelector originalProxySelector;

    private AtomicInteger controlPlaneRequests;

    private AtomicInteger proxyRequests;

    private AtomicInteger proxySelections;

    private AtomicInteger redirectRequests;

    private static final String HEALTH_ENDPOINT =
            "/api/v1/health";

    // ==========================================
    // Test environment lifecycle
    // ==========================================

    @BeforeEach
    void setUp() throws IOException {

        originalProxySelector =
                ProxySelector.getDefault();

        controlPlaneRequests =
                new AtomicInteger();

        proxyRequests =
                new AtomicInteger();

        proxySelections =
                new AtomicInteger();

        redirectRequests =
                new AtomicInteger();

        controlPlaneServer = HttpServer.create(
                new InetSocketAddress(
                        "127.0.0.1",
                        0
                ),
                0
        );

        proxyServer = HttpServer.create(
                new InetSocketAddress(
                        "127.0.0.1",
                        0
                ),
                0
        );

        proxyServer.createContext(
                "/",
                exchange -> {

                    proxyRequests.incrementAndGet();

                    respond(
                            exchange,
                            200,
                            "{\"status\":\"DOWN\"}"
                    );
                }
        );

        controlPlaneServer.start();

        proxyServer.start();
    }

    @AfterEach
    void tearDown() {

        try {

            ProxySelector.setDefault(
                    originalProxySelector
            );

        } finally {

            if (controlPlaneServer != null) {

                controlPlaneServer.stop(0);
            }

            if (proxyServer != null) {

                proxyServer.stop(0);
            }
        }
    }

    // ==========================================
    // Reusable HTTP test fixtures
    // ==========================================

    private String controlPlaneUrl() {

        return "http://127.0.0.1:"
                + controlPlaneServer
                        .getAddress()
                        .getPort();
    }

    private String proxyUrl() {

        return "http://127.0.0.1:"
                + proxyServer
                        .getAddress()
                        .getPort();
    }

    private AgentConfig configuration(
            String url
    ) {

        return new AgentConfig(

                URI.create(url),

                Duration.ofSeconds(2),

                Duration.ofSeconds(3)
        );
    }

    private ControlPlaneClient createClient() {

        return new ControlPlaneClient(

                configuration(controlPlaneUrl()),

                AgentJson.createMapper()
        );
    }

    private void configureHealthyControlPlane() {

        controlPlaneServer.createContext(

                HEALTH_ENDPOINT,

                exchange -> {

                    controlPlaneRequests.incrementAndGet();

                    respond(
                            exchange,
                            200,
                            "{\"status\":\"UP\"}"
                    );
                }
        );
    }

    // ==========================================
    // Controlled proxy selector
    // ==========================================

    private ProxySelector createForcedProxySelector() {

        return new ProxySelector() {

            @Override
            public List<Proxy> select(URI uri) {

                proxySelections.incrementAndGet();

                return List.of(

                        new Proxy(

                                Proxy.Type.HTTP,

                                new InetSocketAddress(
                                        "127.0.0.1",
                                        proxyServer
                                                .getAddress()
                                                .getPort()
                                )
                        )
                );
            }

            @Override
            public void connectFailed(
                    URI uri,
                    SocketAddress address,
                    IOException exception
            ) {

                // No additional processing required.
            }
        };
    }

    private ProxySelector createFailingProxySelector() {

        return new ProxySelector() {

            @Override
            public List<Proxy> select(URI uri) {

                proxySelections.incrementAndGet();

                throw new IllegalStateException(
                        "Unexpected default proxy selection"
                );
            }

            @Override
            public void connectFailed(
                    URI uri,
                    SocketAddress address,
                    IOException exception
            ) {

                // No additional processing required.
            }
        };
    }

    // ==========================================
    // Positive control: ordinary HTTP client
    // ==========================================

    @Test
    void shouldRouteOrdinaryHttpClientThroughDefaultProxy()
            throws Exception {

        configureHealthyControlPlane();

        ProxySelector.setDefault(
                createForcedProxySelector()
        );

        try (HttpClient ordinaryClient =
                     HttpClient.newBuilder()

                             .connectTimeout(
                                     Duration.ofSeconds(2)
                             )

                             .build()) {

            HttpRequest request =
                    HttpRequest.newBuilder()

                            .uri(
                                    URI.create(
                                            controlPlaneUrl()
                                                    + HEALTH_ENDPOINT
                                    )
                            )

                            .timeout(
                                    Duration.ofSeconds(3)
                            )

                            .GET()

                            .build();

            HttpResponse<String> response =
                    ordinaryClient.send(

                            request,

                            HttpResponse.BodyHandlers
                                    .ofString()
                    );

            assertEquals(
                    200,
                    response.statusCode()
            );

            assertEquals(
                    "{\"status\":\"DOWN\"}",
                    response.body()
            );

            assertTrue(
                    proxySelections.get() > 0
            );

            assertEquals(
                    1,
                    proxyRequests.get()
            );

            assertEquals(
                    0,
                    controlPlaneRequests.get()
            );
        }
    }

    // ==========================================
    // Explicit proxy bypass
    // ==========================================

    @Test
    void shouldBypassJvmDefaultProxy()
            throws Exception {

        configureHealthyControlPlane();

        ProxySelector.setDefault(
                createForcedProxySelector()
        );

        ControlPlaneClient client =
                createClient();

        assertTrue(
                client.checkHealth()
        );

        assertEquals(
                1,
                controlPlaneRequests.get()
        );

        assertEquals(
                0,
                proxyRequests.get()
        );

        assertEquals(
                0,
                proxySelections.get()
        );
    }

    @Test
    void shouldIgnoreFailingDefaultProxySelector()
            throws Exception {

        configureHealthyControlPlane();

        ProxySelector.setDefault(
                createFailingProxySelector()
        );

        ControlPlaneClient client =
                createClient();

        assertTrue(
                client.checkHealth()
        );

        assertEquals(
                1,
                controlPlaneRequests.get()
        );

        assertEquals(
                0,
                proxyRequests.get()
        );

        assertEquals(
                0,
                proxySelections.get()
        );
    }

    @Test
    void shouldNotModifyJvmDefaultProxySelector()
            throws Exception {

        configureHealthyControlPlane();

        ProxySelector selector =
                createForcedProxySelector();

        ProxySelector.setDefault(selector);

        ControlPlaneClient client =
                createClient();

        assertSame(
                selector,
                ProxySelector.getDefault()
        );

        assertTrue(
                client.checkHealth()
        );

        assertSame(
                selector,
                ProxySelector.getDefault()
        );

        assertEquals(
                0,
                proxyRequests.get()
        );
    }

    // ==========================================
    // Redirect prevention
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            301,
            302,
            303,
            307,
            308
    })
    void shouldRejectAutomaticRedirects(
            int status
    ) {

        controlPlaneServer.createContext(

                HEALTH_ENDPOINT,

                exchange -> {

                    controlPlaneRequests.incrementAndGet();

                    exchange.getResponseHeaders()
                            .set(
                                    "Location",
                                    "/redirected"
                            );

                    respond(
                            exchange,
                            status,
                            ""
                    );
                }
        );

        controlPlaneServer.createContext(

                "/redirected",

                exchange -> {

                    redirectRequests.incrementAndGet();

                    respond(
                            exchange,
                            200,
                            "{\"status\":\"UP\"}"
                    );
                }
        );

        ControlPlaneClient client =
                createClient();

        IOException exception =
                assertThrows(

                        IOException.class,

                        client::checkHealth
                );

        assertEquals(

                "Health check failed with HTTP status "
                        + status,

                exception.getMessage()
        );

        assertEquals(
                1,
                controlPlaneRequests.get()
        );

        assertEquals(
                0,
                redirectRequests.get()
        );

        assertEquals(
                0,
                proxyRequests.get()
        );
    }

    // ==========================================
    // Cross-server redirect prevention
    // ==========================================

    @Test
    void shouldNotFollowRedirectToDifferentServer() {

        controlPlaneServer.createContext(

                HEALTH_ENDPOINT,

                exchange -> {

                    controlPlaneRequests.incrementAndGet();

                    exchange.getResponseHeaders()
                            .set(

                                    "Location",

                                    proxyUrl()
                                            + "/redirected"
                            );

                    respond(
                            exchange,
                            307,
                            ""
                    );
                }
        );

        ControlPlaneClient client =
                createClient();

        IOException exception =
                assertThrows(

                        IOException.class,

                        client::checkHealth
                );

        assertEquals(

                "Health check failed with HTTP status 307",

                exception.getMessage()
        );

        assertEquals(
                1,
                controlPlaneRequests.get()
        );

        assertEquals(
                0,
                proxyRequests.get()
        );
    }

    // ==========================================
    // Canonical URL compatibility
    // ==========================================

    @Test
    void shouldConnectUsingCanonicalizedBaseUrl()
            throws Exception {

        configureHealthyControlPlane();

        String suppliedUrl =
                "HTTP://127.0.0.1:"
                        + controlPlaneServer
                                .getAddress()
                                .getPort()
                        + "/";

        AgentConfig config =
                configuration(suppliedUrl);

        assertEquals(

                controlPlaneUrl(),

                config.controlPlaneUrl()
                        .toString()
        );

        ControlPlaneClient client =
                new ControlPlaneClient(

                        config,

                        AgentJson.createMapper()
                );

        assertTrue(
                client.checkHealth()
        );

        assertEquals(
                1,
                controlPlaneRequests.get()
        );

        assertEquals(
                0,
                proxyRequests.get()
        );
    }

    // ==========================================
    // HTTP response utility
    // ==========================================

    private static void respond(
            HttpExchange exchange,
            int status,
            String body
    ) throws IOException {

        byte[] bytes =
                body.getBytes(
                        StandardCharsets.UTF_8
                );

        exchange.getResponseHeaders()
                .set(
                        "Content-Type",
                        "application/json"
                );

        try {

            exchange.sendResponseHeaders(

                    status,

                    bytes.length == 0
                            ? -1
                            : bytes.length
            );

            if (bytes.length > 0) {

                exchange.getResponseBody()
                        .write(bytes);
            }

        } finally {

            exchange.close();
        }
    }
}