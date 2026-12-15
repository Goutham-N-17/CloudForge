package com.cloudforge.agent.client;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentWorkloadStatusRequest;
import com.cloudforge.agent.dto.AgentWorkloadStatusResponse;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.agent.workload.report.WorkloadReportException;
import com.cloudforge.agent.workload.report.WorkloadReportFailureReason;
import com.cloudforge.common.enums.WorkloadState;

import com.fasterxml.jackson.databind.JsonNode;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControlPlaneWorkloadStatusTest {

    private static final UUID NODE_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440000");

    private static final UUID RUNNING_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440001");

    private static final UUID EXITED_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440002");

    // Synthetic credential for testing only.
    private static final String CREDENTIAL = "A".repeat(43);

    private static final String CONTAINER_ID = "c".repeat(64);

    private HttpServer server;

    private ControlPlaneClient client;

    private AgentIdentity identity;

    private final AgentWorkloadStatusRequest request =
            new AgentWorkloadStatusRequest(
                    2,
                    41,
                    List.of(
                            new AgentWorkloadStatusRequest.Observation(
                                    RUNNING_ID, 3, WorkloadState.RUNNING,
                                    CONTAINER_ID, null),
                            new AgentWorkloadStatusRequest.Observation(
                                    EXITED_ID, 1, WorkloadState.EXITED,
                                    CONTAINER_ID, 137)
                    )
            );

    private final AtomicInteger requestCount = new AtomicInteger();

    private final AtomicReference<String> receivedPath =
            new AtomicReference<>();

    private final AtomicReference<String> receivedAuthorization =
            new AtomicReference<>();

    private final AtomicReference<String> receivedBody =
            new AtomicReference<>();

    private final AtomicInteger responseStatus = new AtomicInteger(200);

    private final AtomicReference<String> responseBody =
            new AtomicReference<>(response(
                    NODE_ID, 2, 41, RUNNING_ID, EXITED_ID));

    private final AtomicReference<String> responseContentType =
            new AtomicReference<>("application/json");

    @BeforeEach
    void setUp() throws IOException {

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/agents/", this::handle);
        server.start();

        URI url = URI.create(
                "http://127.0.0.1:" + server.getAddress().getPort());

        client = new ControlPlaneClient(
                new AgentConfig(
                        url,
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5)
                ),
                AgentJson.createMapper()
        );

        identity = new AgentIdentity(
                AgentIdentity.CURRENT_SCHEMA_VERSION,
                url,
                NODE_ID,
                "status-node",
                2,
                CREDENTIAL,
                10,
                Instant.parse("2026-12-15T10:00:00Z")
        );
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    // ========================================================
    // A. Accepted report
    // ========================================================

    @Test
    void shouldSendAuthenticatedReport() throws Exception {

        AgentWorkloadStatusResponse response =
                client.reportWorkloadStatus(identity, request);

        assertEquals(1, requestCount.get());
        assertEquals(
                "/api/v1/agents/" + NODE_ID + "/workloads/status",
                receivedPath.get()
        );
        assertEquals("Bearer " + CREDENTIAL, receivedAuthorization.get());

        JsonNode body = AgentJson.createMapper()
                .readTree(receivedBody.get());

        assertEquals(3, body.size());
        assertEquals(2, body.get("registrationEpoch").asLong());
        assertEquals(41, body.get("sequence").asLong());

        JsonNode running = body.get("observations").get(0);

        assertEquals(5, running.size());
        assertEquals(RUNNING_ID.toString(),
                running.get("workloadId").asText());
        assertEquals(3, running.get("generation").asLong());
        assertEquals("RUNNING", running.get("state").asText());
        assertEquals(CONTAINER_ID, running.get("runtimeId").asText());
        assertTrue(running.get("exitCode").isNull());
        assertEquals(137, body.get("observations").get(1)
                .get("exitCode").asInt());
        assertFalse(receivedBody.get().contains(CREDENTIAL));

        assertEquals(41, response.acceptedSequence());
        assertEquals(
                List.of(RUNNING_ID, EXITED_ID),
                response.results()
                        .stream()
                        .map(AgentWorkloadStatusResponse.Result::workloadId)
                        .toList()
        );
    }

    // ========================================================
    // B. Refused report
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "400, REQUEST_REJECTED, false",
            "401, AUTHENTICATION_FAILED, false",
            "403, ACCESS_DENIED, false",
            "404, UNEXPECTED_HTTP_STATUS, false",
            "408, REQUEST_TIMEOUT, true",
            "409, REPORT_CONFLICT, true",
            "429, RATE_LIMITED, true",
            "500, SERVER_ERROR, true",
            "503, SERVER_ERROR, true",
            "201, UNEXPECTED_HTTP_STATUS, false",
            "307, UNEXPECTED_HTTP_STATUS, false"
    })
    void shouldClassifyHttpFailures(
            int status,
            WorkloadReportFailureReason reason,
            boolean temporary
    ) {
        responseStatus.set(status);
        responseBody.set("sensitive-server-data");

        WorkloadReportException failure = assertFailure(reason);

        assertEquals(temporary, failure.isTemporary());
        assertFalse(failure.getMessage().contains("sensitive"));
        assertEquals(1, requestCount.get());
    }

    @Test
    void shouldRejectResponseForOtherReport() {

        for (String body : List.of(
                response(UUID.randomUUID(), 2, 41, RUNNING_ID, EXITED_ID),
                response(NODE_ID, 3, 41, RUNNING_ID, EXITED_ID),
                response(NODE_ID, 2, 40, RUNNING_ID, EXITED_ID),
                response(NODE_ID, 2, 41, EXITED_ID, RUNNING_ID),
                response(NODE_ID, 2, 41, RUNNING_ID))) {

            responseBody.set(body);

            assertFailure(
                    WorkloadReportFailureReason.RESPONSE_IDENTITY_MISMATCH);
        }
    }

    @Test
    void shouldRejectUnreadableOrOversizedResponse() {

        responseBody.set("{\"nodeId\":\"" + NODE_ID + "\"}");
        assertFailure(WorkloadReportFailureReason.INVALID_RESPONSE);

        responseBody.set("x".repeat(40 * 1024));
        assertThrows(
                WorkloadReportException.class,
                () -> client.reportWorkloadStatus(identity, request)
        );

        responseBody.set(response(
                NODE_ID, 2, 41, RUNNING_ID, EXITED_ID));
        responseContentType.set("text/plain");
        assertFailure(WorkloadReportFailureReason.INVALID_CONTENT_TYPE);
    }

    @Test
    void shouldNotSendReportOfOtherEpoch() {

        AgentWorkloadStatusRequest other = new AgentWorkloadStatusRequest(
                3, 41, request.observations());

        WorkloadReportException failure = assertThrows(
                WorkloadReportException.class,
                () -> client.reportWorkloadStatus(identity, other)
        );

        assertEquals(
                WorkloadReportFailureReason.REQUEST_PREPARATION_FAILED,
                failure.reason()
        );
        assertEquals(0, requestCount.get());
    }

    @Test
    void shouldReportUnreachableControlPlaneAsTemporary()
            throws IOException {

        int unusedPort;

        try (ServerSocket socket = new ServerSocket(
                0, 1, InetAddress.getLoopbackAddress())) {
            unusedPort = socket.getLocalPort();
        }

        URI unreachable = URI.create("http://127.0.0.1:" + unusedPort);
        ControlPlaneClient unreachableClient = new ControlPlaneClient(
                new AgentConfig(
                        unreachable,
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5)
                ),
                AgentJson.createMapper()
        );
        AgentIdentity unreachableIdentity = new AgentIdentity(
                AgentIdentity.CURRENT_SCHEMA_VERSION,
                unreachable,
                NODE_ID,
                "status-node",
                2,
                CREDENTIAL,
                10,
                Instant.parse("2026-12-15T10:00:00Z")
        );

        WorkloadReportException failure = assertThrows(
                WorkloadReportException.class,
                () -> unreachableClient.reportWorkloadStatus(
                        unreachableIdentity, request)
        );

        assertEquals(
                WorkloadReportFailureReason.TRANSPORT_FAILURE,
                failure.reason()
        );
        assertTrue(failure.isTemporary());
    }

    // ========================================================
    // Helpers
    // ========================================================

    private WorkloadReportException assertFailure(
            WorkloadReportFailureReason reason
    ) {
        WorkloadReportException failure = assertThrows(
                WorkloadReportException.class,
                () -> client.reportWorkloadStatus(identity, request)
        );

        assertEquals(reason, failure.reason());

        return failure;
    }

    private static String response(
            UUID nodeId,
            long epoch,
            long sequence,
            UUID... workloadIds
    ) {
        StringBuilder results = new StringBuilder();

        for (UUID workloadId : workloadIds) {
            if (!results.isEmpty()) {
                results.append(',');
            }
            results.append("{\"workloadId\":\"")
                    .append(workloadId)
                    .append("\",\"outcome\":\"RECORDED\"}");
        }

        return "{\"nodeId\":\"" + nodeId + "\""
                + ",\"registrationEpoch\":" + epoch
                + ",\"acceptedSequence\":" + sequence
                + ",\"results\":[" + results + "]}";
    }

    private void handle(HttpExchange exchange) throws IOException {

        try {
            requestCount.incrementAndGet();
            receivedPath.set(exchange.getRequestURI().getPath());
            receivedAuthorization.set(exchange.getRequestHeaders()
                    .getFirst("Authorization"));
            receivedBody.set(new String(
                    exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8
            ));

            exchange.getResponseHeaders().set(
                    "Content-Type", responseContentType.get());

            byte[] bytes = responseBody.get()
                    .getBytes(StandardCharsets.UTF_8);

            exchange.sendResponseHeaders(responseStatus.get(), bytes.length);
            exchange.getResponseBody().write(bytes);
        } finally {
            exchange.close();
        }
    }
}
