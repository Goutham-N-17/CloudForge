package com.cloudforge.agent.client;

import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandClaimFailureReason;
import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.dto.AgentCommandClaimRequest;
import com.cloudforge.agent.dto.AgentHeartbeatRequest;
import com.cloudforge.agent.dto.AgentHeartbeatResponse;
import com.cloudforge.agent.heartbeat.HeartbeatException;
import com.cloudforge.agent.heartbeat.HeartbeatFailureReason;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.common.enums.NodeStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ControlPlaneConcurrentCommunicationTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final Instant NOW =
            Instant.parse("2026-12-11T12:00:00Z");

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String CLAIM_ENDPOINT =
            "/api/v1/agents/"
                    + NODE_ID
                    + "/commands/claim";

    private static final String HEARTBEAT_ENDPOINT =
            "/api/v1/agents/"
                    + NODE_ID
                    + "/heartbeat";

    private static final String LEASE_TOKEN =
            Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(new byte[32]);

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    private HttpServer server;

    private ExecutorService serverExecutor;

    private ExecutorService workerExecutor;

    private ControlPlaneClient client;

    private AgentIdentity identity;

    private AgentCommandClaimRequest claimRequest;

    // ========================================================
    // B. Request coordination
    // ========================================================

    private final AtomicBoolean blockClaim =
            new AtomicBoolean();

    private final AtomicBoolean blockHeartbeat =
            new AtomicBoolean();

    private final AtomicBoolean invalidClaimResponse =
            new AtomicBoolean();

    private final AtomicBoolean invalidHeartbeatResponse =
            new AtomicBoolean();

    private final AtomicBoolean emptyClaimResponse =
            new AtomicBoolean();

    private final CountDownLatch claimReceived =
            new CountDownLatch(1);

    private final CountDownLatch heartbeatReceived =
            new CountDownLatch(1);

    private final CountDownLatch releaseClaim =
            new CountDownLatch(1);

    private final CountDownLatch releaseHeartbeat =
            new CountDownLatch(1);

    private final AtomicInteger claimCount =
            new AtomicInteger();

    private final AtomicInteger heartbeatCount =
            new AtomicInteger();

    private record CapturedRequest(
            String method,
            String path,
            List<String> authorization,
            String contentType,
            String accept,
            JsonNode body
    ) {
    }

    private final ConcurrentLinkedQueue<CapturedRequest>
            capturedRequests =
                    new ConcurrentLinkedQueue<>();

    // ========================================================
    // C. Server and executor lifecycle
    // ========================================================

    @BeforeEach
    void setUp() throws Exception {

        server = HttpServer.create(
                new InetSocketAddress(
                        "127.0.0.1",
                        0
                ),
                0
        );

        serverExecutor =
                Executors.newFixedThreadPool(8);

        workerExecutor =
                Executors.newFixedThreadPool(8);

        server.setExecutor(serverExecutor);

        server.createContext(
                CLAIM_ENDPOINT,
                this::handleClaim
        );

        server.createContext(
                HEARTBEAT_ENDPOINT,
                this::handleHeartbeat
        );

        server.start();

        URI serverUrl = URI.create(
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
        );

        AgentConfig config = new AgentConfig(
                serverUrl,
                Duration.ofSeconds(2),
                Duration.ofSeconds(15)
        );

        client = new ControlPlaneClient(
                config,
                mapper
        );

        identity = new AgentIdentity(
                AgentIdentity.CURRENT_SCHEMA_VERSION,
                serverUrl,
                NODE_ID,
                "concurrent-communication-test-node",
                1L,
                CREDENTIAL,
                10,
                NOW
        );

        claimRequest =
                new AgentCommandClaimRequest(1L);
    }

    @AfterEach
    void tearDown() throws InterruptedException {

        releaseClaim.countDown();

        releaseHeartbeat.countDown();

        if (workerExecutor != null) {

            workerExecutor.shutdownNow();
        }

        if (server != null) {

            server.stop(0);
        }

        if (serverExecutor != null) {

            serverExecutor.shutdownNow();
        }

        if (workerExecutor != null) {

            assertTrue(
                    workerExecutor.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    ),
                    "Client worker executor did not terminate"
            );
        }

        if (serverExecutor != null) {

            assertTrue(
                    serverExecutor.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    ),
                    "HTTP server executor did not terminate"
            );
        }
    }

    // ========================================================
    // D. Request construction and capture
    // ========================================================

    private AgentHeartbeatRequest heartbeatRequest(
            long sequence
    ) {

        return new AgentHeartbeatRequest(
                1L,
                sequence,
                25.5,
                1024L,
                null,
                0
        );
    }

    private CapturedRequest capture(
            HttpExchange exchange
    ) throws IOException {

        List<String> authorization =
                exchange.getRequestHeaders()
                        .get("Authorization");

        CapturedRequest captured =
                new CapturedRequest(
                        exchange.getRequestMethod(),
                        exchange.getRequestURI().getRawPath(),

                        authorization == null
                                ? List.of()
                                : List.copyOf(authorization),

                        exchange.getRequestHeaders()
                                .getFirst("Content-Type"),

                        exchange.getRequestHeaders()
                                .getFirst("Accept"),

                        mapper.readTree(
                                exchange.getRequestBody()
                                        .readAllBytes()
                        )
                );

        capturedRequests.add(captured);

        return captured;
    }

    // ========================================================
    // E. HTTP command claim handler
    // ========================================================

    private void handleClaim(
            HttpExchange exchange
    ) throws IOException {

        try {

            capture(exchange);

            claimCount.incrementAndGet();

            claimReceived.countDown();

            if (blockClaim.get()) {

                awaitRelease(releaseClaim);
            }

            if (emptyClaimResponse.get()) {

                exchange.sendResponseHeaders(
                        204,
                        -1
                );

                return;
            }

            if (invalidClaimResponse.get()) {

                writeJsonBytes(
                        exchange,
                        "{invalid-claim-response"
                                .getBytes(
                                        java.nio.charset
                                                .StandardCharsets.UTF_8
                                )
                );

                return;
            }

            ObjectNode response =
                    mapper.createObjectNode();

            response.put(
                    "commandId",
                    UUID.randomUUID().toString()
            );

            response.put(
                    "attemptId",
                    UUID.randomUUID().toString()
            );

            response.put(
                    "nodeId",
                    NODE_ID.toString()
            );

            response.put("registrationEpoch", 1L);

            response.put("commandType", "NO_OP");

            response.put("payloadVersion", 1);

            response.putObject("payload");

            response.put("attemptNumber", 1);

            response.put("maxAttempts", 3);

            response.put("leaseToken", LEASE_TOKEN);

            response.put(
                    "claimedAt",
                    NOW.toString()
            );

            response.put(
                    "leaseExpiresAt",
                    NOW.plusSeconds(30).toString()
            );

            response.put(
                    "commandExpiresAt",
                    NOW.plusSeconds(300).toString()
            );

            writeJsonBytes(
                    exchange,
                    mapper.writeValueAsBytes(response)
            );

        } finally {

            exchange.close();
        }
    }

    // ========================================================
    // F. HTTP heartbeat handler
    // ========================================================

    private void handleHeartbeat(
            HttpExchange exchange
    ) throws IOException {

        try {

            CapturedRequest captured =
                    capture(exchange);

            heartbeatCount.incrementAndGet();

            heartbeatReceived.countDown();

            if (blockHeartbeat.get()) {

                awaitRelease(releaseHeartbeat);
            }

            if (invalidHeartbeatResponse.get()) {

                writeJsonBytes(
                        exchange,
                        "{invalid-heartbeat-response"
                                .getBytes(
                                        java.nio.charset
                                                .StandardCharsets.UTF_8
                                )
                );

                return;
            }

            long sequence =
                    captured.body()
                            .get("sequence")
                            .longValue();

            ObjectNode response =
                    mapper.createObjectNode();

            response.put(
                    "nodeId",
                    NODE_ID.toString()
            );

            response.put(
                    "registrationEpoch",
                    1L
            );

            response.put(
                    "acceptedSequence",
                    sequence
            );

            response.put("status", "READY");

            response.put(
                    "reconciliationRequired",
                    false
            );

            response.put(
                    "heartbeatIntervalSeconds",
                    10
            );

            response.put(
                    "serverTime",
                    NOW.toString()
            );

            writeJsonBytes(
                    exchange,
                    mapper.writeValueAsBytes(response)
            );

        } finally {

            exchange.close();
        }
    }

    private static void writeJsonBytes(
            HttpExchange exchange,
            byte[] body
    ) throws IOException {

        exchange.getResponseHeaders()
                .set(
                        "Content-Type",
                        "application/json"
                );

        exchange.sendResponseHeaders(
                200,
                body.length
        );

        exchange.getResponseBody()
                .write(body);
    }

    private static void awaitRelease(
            CountDownLatch latch
    ) throws IOException {

        try {

            if (!latch.await(
                    15,
                    TimeUnit.SECONDS
            )) {

                throw new IOException(
                        "Test response release timed out"
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IOException(
                    "Test server handler interrupted"
            );
        }
    }

    // ========================================================
    // G. Worker submission helpers
    // ========================================================

    private Future<Optional<AgentCommandAssignment>>
            submitClaim() {

        return workerExecutor.submit(
                () -> client.claimCommand(
                        identity,
                        claimRequest
                )
        );
    }

    private Future<AgentHeartbeatResponse> submitHeartbeat(
            long sequence
    ) {

        return workerExecutor.submit(
                () -> client.heartbeat(
                        identity,
                        heartbeatRequest(sequence)
                )
        );
    }

    private static void awaitArrival(
            CountDownLatch latch
    ) throws InterruptedException {

        assertTrue(
                latch.await(
                        5,
                        TimeUnit.SECONDS
                ),
                "Expected HTTP request did not arrive"
        );
    }

    // ========================================================
    // H. Independent communication progress
    // ========================================================

    @Test
    void shouldCompleteHeartbeatWhileClaimIsBlocked()
            throws Exception {

        blockClaim.set(true);

        var claim = submitClaim();

        try {

            awaitArrival(claimReceived);

            assertFalse(claim.isDone());

            var heartbeat = submitHeartbeat(10L);

            AgentHeartbeatResponse response =
                    heartbeat.get(
                            5,
                            TimeUnit.SECONDS
                    );

            assertEquals(
                    10L,
                    response.acceptedSequence()
            );

            assertEquals(
                    NodeStatus.READY,
                    response.status()
            );

            assertFalse(claim.isDone());

            assertEquals(1, claimCount.get());

            assertEquals(1, heartbeatCount.get());

        } finally {

            releaseClaim.countDown();
        }

        assertTrue(
                claim.get(
                        5,
                        TimeUnit.SECONDS
                ).isPresent()
        );
    }

    @Test
    void shouldCompleteClaimWhileHeartbeatIsBlocked()
            throws Exception {

        blockHeartbeat.set(true);

        var heartbeat = submitHeartbeat(20L);

        try {

            awaitArrival(heartbeatReceived);

            assertFalse(heartbeat.isDone());

            AgentCommandAssignment assignment =
                    submitClaim()
                            .get(
                                    5,
                                    TimeUnit.SECONDS
                            )
                            .orElseThrow();

            assertEquals(
                    NODE_ID,
                    assignment.nodeId()
            );

            assertFalse(heartbeat.isDone());

            assertEquals(1, claimCount.get());

            assertEquals(1, heartbeatCount.get());

        } finally {

            releaseHeartbeat.countDown();
        }

        assertEquals(
                20L,
                heartbeat.get(
                        5,
                        TimeUnit.SECONDS
                ).acceptedSequence()
        );
    }

    @Test
    void shouldCompleteMultipleHeartbeatsDuringBlockedClaim()
            throws Exception {

        blockClaim.set(true);

        var claim = submitClaim();

        try {

            awaitArrival(claimReceived);

            for (long sequence = 1;
                    sequence <= 5;
                    sequence++) {

                AgentHeartbeatResponse response =
                        submitHeartbeat(sequence)
                                .get(
                                        5,
                                        TimeUnit.SECONDS
                                );

                assertEquals(
                        sequence,
                        response.acceptedSequence()
                );

                assertFalse(claim.isDone());
            }

            assertEquals(5, heartbeatCount.get());

            assertEquals(1, claimCount.get());

        } finally {

            releaseClaim.countDown();
        }

        assertTrue(
                claim.get(
                        5,
                        TimeUnit.SECONDS
                ).isPresent()
        );
    }

    // ========================================================
    // I. Independent failure handling
    // ========================================================

    @Test
    void shouldPreserveHeartbeatAfterMalformedClaimResponse()
            throws Exception {

        invalidClaimResponse.set(true);

        CommandClaimException exception =
                assertThrows(
                        CommandClaimException.class,
                        () -> client.claimCommand(
                                identity,
                                claimRequest
                        )
                );

        assertEquals(
                CommandClaimFailureReason.INVALID_RESPONSE,
                exception.reason()
        );

        assertTrue(
                exception.isAllocationOutcomeUncertain()
        );

        AgentHeartbeatResponse heartbeat =
                client.heartbeat(
                        identity,
                        heartbeatRequest(1L)
                );

        assertEquals(
                1L,
                heartbeat.acceptedSequence()
        );

        assertEquals(1, claimCount.get());

        assertEquals(1, heartbeatCount.get());
    }

    @Test
    void shouldPreserveClaimAfterMalformedHeartbeatResponse()
            throws Exception {

        invalidHeartbeatResponse.set(true);

        HeartbeatException exception =
                assertThrows(
                        HeartbeatException.class,
                        () -> client.heartbeat(
                                identity,
                                heartbeatRequest(1L)
                        )
                );

        assertEquals(
                HeartbeatFailureReason.INVALID_RESPONSE,
                exception.reason()
        );

        assertTrue(
                client.claimCommand(
                        identity,
                        claimRequest
                ).isPresent()
        );

        assertEquals(1, claimCount.get());

        assertEquals(1, heartbeatCount.get());
    }

    @Test
    void shouldPreserveHeartbeatAfterEmptyClaim()
            throws Exception {

        emptyClaimResponse.set(true);

        assertTrue(
                client.claimCommand(
                        identity,
                        claimRequest
                ).isEmpty()
        );

        assertEquals(
                5L,
                client.heartbeat(
                        identity,
                        heartbeatRequest(5L)
                ).acceptedSequence()
        );

        assertEquals(1, claimCount.get());

        assertEquals(1, heartbeatCount.get());
    }

    // ========================================================
    // J. Independent interruption handling
    // ========================================================

    @Test
    void shouldPreserveHeartbeatWhenClaimIsInterrupted()
            throws Exception {

        blockClaim.set(true);

        Future<Boolean> claim = workerExecutor.submit(
                () -> {

                    try {

                        client.claimCommand(
                                identity,
                                claimRequest
                        );

                        return false;

                    } catch (InterruptedException exception) {

                        return true;
                    }
                }
        );

        // Use a dedicated thread for observable interruption.

        CountDownLatch interrupted =
                new CountDownLatch(1);

        AtomicBoolean observedInterruption =
                new AtomicBoolean();

        // Finish the first blocked request before
        // starting the dedicated interruption scenario.

        try {

            awaitArrival(claimReceived);

            assertTrue(claim.cancel(true));

            releaseClaim.countDown();

            assertTrue(claim.isCancelled());

        } finally {

            releaseClaim.countDown();
        }

        // Verify that cancellation does not poison
        // the shared HTTP communication infrastructure.

        Thread worker = Thread.ofPlatform()
                .daemon(true)
                .name("claim-cancellation-isolation-test")
                .unstarted(() -> {

                    Thread.currentThread().interrupt();

                    try {

                        client.claimCommand(
                                identity,
                                claimRequest
                        );

                    } catch (InterruptedException exception) {

                        observedInterruption.set(true);

                    } catch (CommandClaimException exception) {

                        observedInterruption.set(false);

                    } finally {

                        interrupted.countDown();
                    }
                });

        worker.start();

        try {

            assertTrue(
                    interrupted.await(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            assertTrue(observedInterruption.get());

            AgentHeartbeatResponse response =
                    submitHeartbeat(30L)
                            .get(
                                    5,
                                    TimeUnit.SECONDS
                            );

            assertEquals(
                    30L,
                    response.acceptedSequence()
            );

            assertEquals(1, claimCount.get());

            assertEquals(1, heartbeatCount.get());

        } finally {

            worker.interrupt();

            worker.join(5000);

            assertFalse(worker.isAlive());
        }
    }

    @Test
    void shouldPreserveClaimWhenHeartbeatIsInterrupted()
            throws Exception {

        blockHeartbeat.set(true);

        var heartbeat = submitHeartbeat(40L);

        try {

            awaitArrival(heartbeatReceived);

            assertTrue(heartbeat.cancel(true));

            AgentCommandAssignment assignment =
                    submitClaim()
                            .get(
                                    5,
                                    TimeUnit.SECONDS
                            )
                            .orElseThrow();

            assertEquals(
                    NODE_ID,
                    assignment.nodeId()
            );

            assertTrue(heartbeat.isCancelled());

            assertEquals(1, heartbeatCount.get());

            assertEquals(1, claimCount.get());

        } finally {

            releaseHeartbeat.countDown();
        }
    }

    // ========================================================
    // K. Concurrent request and response isolation
    // ========================================================

    @Test
    void shouldIsolateConcurrentHeartbeatAndClaimResponses()
            throws Exception {

        List<Future<AgentHeartbeatResponse>>
                heartbeats = new ArrayList<>();

        List<Future<Optional<AgentCommandAssignment>>>
                claims = new ArrayList<>();

        for (int index = 0;
                index < 10;
                index++) {

            heartbeats.add(
                    submitHeartbeat(index + 1L)
            );

            claims.add(
                    submitClaim()
            );
        }

        for (int index = 0;
                index < heartbeats.size();
                index++) {

            AgentHeartbeatResponse response =
                    heartbeats.get(index)
                            .get(
                                    10,
                                    TimeUnit.SECONDS
                            );

            assertEquals(
                    index + 1L,
                    response.acceptedSequence()
            );

            assertEquals(
                    NODE_ID,
                    response.nodeId()
            );
        }

        List<UUID> commandIds =
                new ArrayList<>();

        List<UUID> attemptIds =
                new ArrayList<>();

        for (var future : claims) {

            AgentCommandAssignment assignment =
                    future.get(
                            10,
                            TimeUnit.SECONDS
                    ).orElseThrow();

            assertEquals(
                    NODE_ID,
                    assignment.nodeId()
            );

            commandIds.add(
                    assignment.commandId()
            );

            attemptIds.add(
                    assignment.attemptId()
            );
        }

        assertEquals(
                10L,
                commandIds.stream()
                        .distinct()
                        .count()
        );

        assertEquals(
                10L,
                attemptIds.stream()
                        .distinct()
                        .count()
        );

        assertEquals(10, claimCount.get());

        assertEquals(10, heartbeatCount.get());

        assertEquals(
                20,
                capturedRequests.size()
        );
    }

    @Test
    void shouldPreserveAuthenticationAcrossConcurrentRequests()
            throws Exception {

        var claim = submitClaim();

        var heartbeat = submitHeartbeat(50L);

        assertTrue(
                claim.get(
                        5,
                        TimeUnit.SECONDS
                ).isPresent()
        );

        assertEquals(
                50L,
                heartbeat.get(
                        5,
                        TimeUnit.SECONDS
                ).acceptedSequence()
        );

        assertEquals(
                2,
                capturedRequests.size()
        );

        for (CapturedRequest captured
                : capturedRequests) {

            assertEquals(
                    "POST",
                    captured.method()
            );

            assertEquals(
                    List.of("Bearer " + CREDENTIAL),
                    captured.authorization()
            );

            assertEquals(
                    "application/json",
                    captured.contentType()
            );

            assertEquals(
                    "application/json",
                    captured.accept()
            );

            assertEquals(
                    1L,
                    captured.body()
                            .get("registrationEpoch")
                            .longValue()
            );

            assertFalse(
                    captured.body()
                            .toString()
                            .contains(CREDENTIAL)
            );

            if (CLAIM_ENDPOINT.equals(
                    captured.path()
            )) {

                assertEquals(
                        1,
                        captured.body().size()
                );

                assertFalse(
                        captured.body()
                                .has("sequence")
                );

            } else {

                assertEquals(
                        HEARTBEAT_ENDPOINT,
                        captured.path()
                );

                assertEquals(
                        6,
                        captured.body().size()
                );

                assertEquals(
                        50L,
                        captured.body()
                                .get("sequence")
                                .longValue()
                );
            }
        }
    }

    @Test
    void shouldSupportConcurrentHeartbeatAndEmptyAllocation()
            throws Exception {

        emptyClaimResponse.set(true);

        var claim = submitClaim();

        var heartbeat = submitHeartbeat(60L);

        assertTrue(
                claim.get(
                        5,
                        TimeUnit.SECONDS
                ).isEmpty()
        );

        assertEquals(
                60L,
                heartbeat.get(
                        5,
                        TimeUnit.SECONDS
                ).acceptedSequence()
        );

        assertEquals(1, claimCount.get());

        assertEquals(1, heartbeatCount.get());
    }
}