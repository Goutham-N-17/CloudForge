package com.cloudforge.agent.client;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentHeartbeatRequest;
import com.cloudforge.agent.heartbeat.HeartbeatException;
import com.cloudforge.agent.heartbeat.HeartbeatFailureReason;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.common.enums.NodeStatus;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ControlPlaneHeartbeatTest {

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    // Synthetic credential for testing only.
    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final Instant NOW =
            Instant.parse("2026-12-08T04:00:00Z");

    private static final String VALID_RESPONSE = """
            {
              "nodeId": "550e8400-e29b-41d4-a716-446655440000",
              "registrationEpoch": 1,
              "acceptedSequence": 10,
              "status": "READY",
              "reconciliationRequired": true,
              "heartbeatIntervalSeconds": 10,
              "serverTime": "2026-12-08T04:00:00Z"
            }
            """;

    private HttpServer server;

    private URI serverUrl;

    private ControlPlaneClient client;

    private AgentIdentity identity;

    private AgentHeartbeatRequest request;

    private final AtomicInteger requestCount =
            new AtomicInteger();

    private final AtomicReference<String> receivedBody =
            new AtomicReference<>();

    private final AtomicReference<String> receivedAuthorization =
            new AtomicReference<>();

    private final AtomicReference<String> receivedMethod =
            new AtomicReference<>();

    private final AtomicReference<String> receivedPath =
            new AtomicReference<>();

    private final AtomicReference<String> receivedContentType =
            new AtomicReference<>();

    private final AtomicInteger authorizationHeaderCount =
            new AtomicInteger();

    private final AtomicInteger responseStatus =
            new AtomicInteger(200);

    private final AtomicReference<String> responseBody =
            new AtomicReference<>(VALID_RESPONSE);

    private final AtomicReference<String> responseContentType =
            new AtomicReference<>("application/json");

    @BeforeEach
    void setUp() throws Exception {

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.createContext(
                "/api/v1/agents/",
                this::handleRequest
        );

        server.start();

        serverUrl = URI.create(
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
        );

        var config = new AgentConfig(
                serverUrl,
                Duration.ofSeconds(2),
                Duration.ofSeconds(5)
        );

        client = new ControlPlaneClient(
                config,
                AgentJson.createMapper()
        );

        identity = new AgentIdentity(
                1,
                serverUrl,
                NODE_ID,
                "test-node",
                1,
                CREDENTIAL,
                10,
                NOW
        );

        request = new AgentHeartbeatRequest(
                1,
                10,
                25.5,
                1024,
                null,
                0
        );
    }

    @AfterEach
    void tearDown() {

        if (server != null) {
            server.stop(0);
        }
    }

    private void handleRequest(HttpExchange exchange)
            throws IOException {

        try {

            requestCount.incrementAndGet();

            receivedMethod.set(
                    exchange.getRequestMethod()
            );

            receivedPath.set(
                    exchange.getRequestURI().getPath()
            );

            receivedAuthorization.set(
                    exchange.getRequestHeaders()
                            .getFirst("Authorization")
            );

            var authorizationHeaders =
                    exchange.getRequestHeaders()
                            .get("Authorization");

            authorizationHeaderCount.set(
                    authorizationHeaders == null
                            ? 0
                            : authorizationHeaders.size()
            );

            receivedContentType.set(
                    exchange.getRequestHeaders()
                            .getFirst("Content-Type")
            );

            receivedBody.set(
                    new String(
                            exchange.getRequestBody().readAllBytes(),
                            StandardCharsets.UTF_8
                    )
            );

            if (responseContentType.get() != null) {

                exchange.getResponseHeaders().set(
                        "Content-Type",
                        responseContentType.get()
                );
            }

            if (responseStatus.get() == 307) {

                exchange.getResponseHeaders().set(
                        "Location",
                        "/api/v1/agents/redirected"
                );
            }

            byte[] bytes = responseBody.get()
                    .getBytes(StandardCharsets.UTF_8);

            exchange.sendResponseHeaders(
                    responseStatus.get(),
                    bytes.length
            );

            exchange.getResponseBody().write(bytes);

        } finally {

            exchange.close();
        }
    }

    @Test
    void shouldSendAuthenticatedHeartbeat()
            throws Exception {

        var response = client.heartbeat(identity, request);

        assertEquals(1, requestCount.get());
        assertEquals("POST", receivedMethod.get());

        assertEquals(
                "/api/v1/agents/" + NODE_ID + "/heartbeat",
                receivedPath.get()
        );

        assertEquals(
                "Bearer " + CREDENTIAL,
                receivedAuthorization.get()
        );

        assertEquals(1, authorizationHeaderCount.get());

        assertEquals(
                "application/json",
                receivedContentType.get()
        );

        var json = AgentJson.createMapper()
                .readTree(receivedBody.get());

        assertEquals(6, json.size());
        assertEquals(1, json.get("registrationEpoch").asLong());
        assertEquals(10, json.get("sequence").asLong());
        assertEquals(25.5, json.get("cpuUsagePercent").asDouble());
        assertEquals(1024, json.get("memoryUsedMib").asLong());
        assertTrue(json.get("diskFreeMib").isNull());
        assertEquals(0, json.get("runningWorkloads").asInt());

        assertFalse(json.has("credential"));
        assertFalse(receivedBody.get().contains(CREDENTIAL));

        assertEquals(NODE_ID, response.nodeId());
        assertEquals(10, response.acceptedSequence());
        assertEquals(NodeStatus.READY, response.status());
        assertTrue(response.reconciliationRequired());
    }

    @Test
    void shouldAcceptUtf8JsonContentType()
            throws Exception {

        responseContentType.set(
                "application/json; charset=UTF-8"
        );

        assertNotNull(client.heartbeat(identity, request));
    }

    @ParameterizedTest
    @CsvSource({
            "400, REQUEST_REJECTED, false",
            "401, AUTHENTICATION_FAILED, false",
            "403, ACCESS_DENIED, false",
            "404, UNEXPECTED_HTTP_STATUS, false",
            "408, REQUEST_TIMEOUT, true",
            "409, HEARTBEAT_CONFLICT, false",
            "429, RATE_LIMITED, true",
            "500, SERVER_ERROR, true",
            "502, SERVER_ERROR, true",
            "503, SERVER_ERROR, true",
            "504, SERVER_ERROR, true",
            "201, UNEXPECTED_HTTP_STATUS, false",
            "307, UNEXPECTED_HTTP_STATUS, false"
    })
    void shouldClassifyHttpFailures(
            int status,
            HeartbeatFailureReason reason,
            boolean retryable
    ) {

        responseStatus.set(status);

        responseBody.set("sensitive-server-data");

        HeartbeatException exception = assertThrows(
                HeartbeatException.class,
                () -> client.heartbeat(identity, request)
        );

        assertEquals(reason, exception.reason());
        assertEquals(retryable, exception.isRetryable());

        assertEquals(
                status,
                exception.httpStatus().orElseThrow()
        );

        assertEquals(1, requestCount.get());

        assertFalse(
                exception.getMessage()
                        .contains("sensitive-server-data")
        );

        assertFalse(
                exception.getMessage().contains(CREDENTIAL)
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldRejectMissingContentType() {

        responseContentType.set(null);

        assertFailure(
                HeartbeatFailureReason.INVALID_CONTENT_TYPE
        );
    }

    @Test
    void shouldRejectUnsupportedContentType() {

        responseContentType.set("text/html");

        assertFailure(
                HeartbeatFailureReason.INVALID_CONTENT_TYPE
        );
    }

    @Test
    void shouldRejectMalformedResponse() {

        responseBody.set("invalid-json");

        assertFailure(
                HeartbeatFailureReason.INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectWrongNodeId() {

        responseBody.set(
                VALID_RESPONSE.replace(
                        NODE_ID.toString(),
                        "660e8400-e29b-41d4-a716-446655440000"
                )
        );

        assertFailure(
                HeartbeatFailureReason.RESPONSE_IDENTITY_MISMATCH
        );
    }

    @Test
    void shouldRejectWrongResponseEpoch() {

        responseBody.set(
                VALID_RESPONSE.replace(
                        "\"registrationEpoch\": 1",
                        "\"registrationEpoch\": 2"
                )
        );

        assertFailure(
                HeartbeatFailureReason.RESPONSE_IDENTITY_MISMATCH
        );
    }

    @Test
    void shouldRejectWrongAcceptedSequence() {

        responseBody.set(
                VALID_RESPONSE.replace(
                        "\"acceptedSequence\": 10",
                        "\"acceptedSequence\": 9"
                )
        );

        assertFailure(
                HeartbeatFailureReason.RESPONSE_IDENTITY_MISMATCH
        );
    }

    @Test
    void shouldRejectMismatchedRequestEpochBeforeTransmission() {

        var invalidRequest = new AgentHeartbeatRequest(
                2, 10, 25.5, 1024, null, 0
        );

        HeartbeatException exception = assertThrows(
                HeartbeatException.class,
                () -> client.heartbeat(identity, invalidRequest)
        );

        assertEquals(
                HeartbeatFailureReason.REQUEST_PREPARATION_FAILED,
                exception.reason()
        );

        assertEquals(0, requestCount.get());
    }

    @Test
    void shouldRejectMismatchedControlPlaneBeforeTransmission() {

        var wrongIdentity = new AgentIdentity(
                1,
                URI.create("https://example.invalid"),
                NODE_ID,
                "test-node",
                1,
                CREDENTIAL,
                10,
                NOW
        );

        HeartbeatException exception = assertThrows(
                HeartbeatException.class,
                () -> client.heartbeat(wrongIdentity, request)
        );

        assertEquals(
                HeartbeatFailureReason.REQUEST_PREPARATION_FAILED,
                exception.reason()
        );

        assertEquals(0, requestCount.get());
    }

    @Test
    void shouldRejectMissingIdentity() {

        HeartbeatException exception = assertThrows(
                HeartbeatException.class,
                () -> client.heartbeat(null, request)
        );

        assertEquals(
                HeartbeatFailureReason.REQUEST_PREPARATION_FAILED,
                exception.reason()
        );

        assertEquals(0, requestCount.get());
    }

    @Test
    void shouldRejectMissingRequest() {

        HeartbeatException exception = assertThrows(
                HeartbeatException.class,
                () -> client.heartbeat(identity, null)
        );

        assertEquals(
                HeartbeatFailureReason.REQUEST_PREPARATION_FAILED,
                exception.reason()
        );

        assertEquals(0, requestCount.get());
    }

    @Test
    void shouldRejectOversizedResponse() {

        responseBody.set("x".repeat(20 * 1024));

        assertFailure(
                HeartbeatFailureReason.TRANSPORT_FAILURE
        );
    }

    @Test
    void shouldHandleUnavailableServer() {

        server.stop(0);

        server = null;

        HeartbeatException exception = assertThrows(
                HeartbeatException.class,
                () -> client.heartbeat(identity, request)
        );

        assertEquals(
                HeartbeatFailureReason.TRANSPORT_FAILURE,
                exception.reason()
        );

        assertTrue(exception.isRetryable());
    }

    private void assertFailure(
            HeartbeatFailureReason reason
    ) {

        HeartbeatException exception = assertThrows(
                HeartbeatException.class,
                () -> client.heartbeat(identity, request)
        );

        assertEquals(reason, exception.reason());
    }
}