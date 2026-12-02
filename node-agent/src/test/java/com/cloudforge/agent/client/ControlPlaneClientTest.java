
package com.cloudforge.agent.client;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.json.AgentJson;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ControlPlaneClientTest {

    private HttpServer server;
    private ControlPlaneClient client;

    @BeforeEach
    void setUp() throws IOException {

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.start();

        AgentConfig config = new AgentConfig(
                URI.create(
                        "http://127.0.0.1:"
                                + server.getAddress().getPort()
                ),
                Duration.ofSeconds(2),
                Duration.ofSeconds(3)
        );

        client = new ControlPlaneClient(
                config,
                AgentJson.createMapper()
        );
    }

    @AfterEach
    void tearDown() {

        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void shouldAcceptHealthyResponse()
            throws Exception {

        server.createContext(
                "/api/v1/health",
                exchange -> respond(
                        exchange,
                        200,
                        "{\"status\":\"UP\"}"
                )
        );

        assertTrue(client.checkHealth());
    }

    @Test
    void shouldRejectUnhealthyResponse()
            throws Exception {

        server.createContext(
                "/api/v1/health",
                exchange -> respond(
                        exchange,
                        200,
                        "{\"status\":\"DOWN\"}"
                )
        );

        assertFalse(client.checkHealth());
    }

    @Test
    void shouldRejectMissingStatus()
            throws Exception {

        server.createContext(
                "/api/v1/health",
                exchange -> respond(
                        exchange,
                        200,
                        "{}"
                )
        );

        assertFalse(client.checkHealth());
    }

    @Test
    void shouldRejectServerError() {

        server.createContext(
                "/api/v1/health",
                exchange -> respond(
                        exchange,
                        500,
                        "{\"error\":\"Internal error\"}"
                )
        );

        IOException exception = assertThrows(
                IOException.class,
                client::checkHealth
        );

        assertTrue(
                exception.getMessage().contains("500")
        );
    }

    @Test
    void shouldRejectMalformedResponse() {

        server.createContext(
                "/api/v1/health",
                exchange -> respond(
                        exchange,
                        200,
                        "invalid-json"
                )
        );

        assertThrows(
                IOException.class,
                client::checkHealth
        );
    }

    @Test
    void shouldNotFollowRedirects() {

        AtomicInteger redirectRequests =
                new AtomicInteger();

        server.createContext(
                "/api/v1/health",
                exchange -> {

                    exchange.getResponseHeaders().add(
                            "Location",
                            "/redirected"
                    );

                    respond(exchange, 302, "");
                }
        );

        server.createContext(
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

        assertThrows(
                IOException.class,
                client::checkHealth
        );

        assertEquals(0, redirectRequests.get());
    }

    @Test
    void shouldSendCorrectMethodAndAcceptHeader()
            throws Exception {

        server.createContext(
                "/api/v1/health",
                exchange -> {

                    boolean valid =
                            "GET".equals(
                                    exchange.getRequestMethod()
                            )
                            && "application/json".equals(
                                    exchange.getRequestHeaders()
                                            .getFirst("Accept")
                            );

                    respond(
                            exchange,
                            valid ? 200 : 400,
                            valid
                                    ? "{\"status\":\"UP\"}"
                                    : "{\"status\":\"DOWN\"}"
                    );
                }
        );

        assertTrue(client.checkHealth());
    }

    @Test
    void shouldTimeoutWhenServerDoesNotRespond() {

        AgentConfig shortTimeoutConfig =
                new AgentConfig(
                        URI.create(
                                "http://127.0.0.1:"
                                        + server.getAddress()
                                                .getPort()
                        ),
                        Duration.ofSeconds(2),
                        Duration.ofMillis(300)
                );

        ControlPlaneClient shortTimeoutClient =
                new ControlPlaneClient(
                        shortTimeoutConfig,
                        AgentJson.createMapper()
                );

        server.createContext(
                "/api/v1/health",
                exchange -> {
                    try {
                        Thread.sleep(1000);

                        respond(
                                exchange,
                                200,
                                "{\"status\":\"UP\"}"
                        );

                    } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                    } finally {
                        exchange.close();
                    }
                }
        );

        assertThrows(
                HttpTimeoutException.class,
                shortTimeoutClient::checkHealth
        );
    }

    private static void respond(
            HttpExchange exchange,
            int status,
            String body
    ) throws IOException {

        byte[] bytes =
                body.getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set(
                "Content-Type",
                "application/json"
        );

        try {
            exchange.sendResponseHeaders(
                    status,
                    bytes.length
            );

            exchange.getResponseBody().write(bytes);

        } finally {
            exchange.close();
        }
    }
}
