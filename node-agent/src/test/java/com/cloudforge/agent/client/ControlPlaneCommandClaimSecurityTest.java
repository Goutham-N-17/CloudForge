package com.cloudforge.agent.client;

import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandClaimFailureReason;

import com.cloudforge.agent.config.AgentConfig;

import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.dto.AgentCommandClaimRequest;

import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.json.AgentJson;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;

import java.net.InetSocketAddress;
import java.net.URI;

import java.nio.charset.StandardCharsets;

import java.time.Duration;
import java.time.Instant;

import java.util.Base64;
import java.util.List;
import java.util.UUID;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ControlPlaneCommandClaimSecurityTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final UUID COMMAND_ID =
            UUID.fromString(
                    "10000000-0000-4000-8000-000000000001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "20000000-0000-4000-8000-000000000001"
            );

    private static final Instant NOW =
            Instant.parse("2026-12-11T12:00:00Z");

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            createLeaseToken();

    private static final String SENSITIVE_PAYLOAD =
            "PRIVATE_COMMAND_SECURITY_TEST";

    private static final int MAXIMUM_RESPONSE_BYTES =
            32 * 1024;

    private static final String CLAIM_ENDPOINT =
            "/api/v1/agents/"
                    + NODE_ID
                    + "/commands/claim";

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    private HttpServer server;

    private ExecutorService serverExecutor;

    private URI serverUrl;

    private ControlPlaneClient client;

    private AgentIdentity identity;

    private AgentCommandClaimRequest request;

    // ========================================================
    // B. Configurable HTTP response
    // ========================================================

    private enum ResponseMode {

        NORMAL,

        CHUNKED,

        DELAY_HEADERS,

        DELAY_BODY
    }

    private final AtomicInteger requestCount =
            new AtomicInteger();

    private final AtomicInteger responseStatus =
            new AtomicInteger(200);

    private final AtomicReference<byte[]> responseBody =
            new AtomicReference<>();

    private final AtomicReference<List<String>>
            responseContentTypes =
                    new AtomicReference<>(
                            List.of("application/json")
                    );

    private final AtomicReference<ResponseMode> responseMode =
            new AtomicReference<>(
                    ResponseMode.NORMAL
            );

    private final CountDownLatch requestReceived =
            new CountDownLatch(1);

    private final CountDownLatch headersSent =
            new CountDownLatch(1);

    private final CountDownLatch releaseResponse =
            new CountDownLatch(1);

    private static String createLeaseToken() {

        byte[] bytes = new byte[32];

        for (int index = 0;
                index < bytes.length;
                index++) {

            bytes[index] = (byte) (index + 1);
        }

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    // ========================================================
    // C. Server lifecycle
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
                Executors.newCachedThreadPool();

        server.setExecutor(serverExecutor);

        server.createContext(

                CLAIM_ENDPOINT,

                this::handleRequest
        );

        server.start();

        serverUrl = URI.create(

                "http://127.0.0.1:"

                        + server.getAddress().getPort()
        );

        client = createClient(
                Duration.ofSeconds(5)
        );

        identity = new AgentIdentity(

                AgentIdentity.CURRENT_SCHEMA_VERSION,

                serverUrl,

                NODE_ID,

                "command-security-test-node",

                1L,

                CREDENTIAL,

                10,

                NOW
        );

        request = new AgentCommandClaimRequest(1L);

        setJsonResponse(
                validResponse()
        );
    }

    @AfterEach
    void tearDown() throws InterruptedException {

        releaseResponse.countDown();

        if (server != null) {

            server.stop(0);
        }

        if (serverExecutor != null) {

            serverExecutor.shutdownNow();

            assertTrue(

                    serverExecutor.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    ),

                    "HTTP test server executor did not terminate"
            );
        }
    }

    private ControlPlaneClient createClient(
            Duration requestTimeout
    ) {

        AgentConfig config =
                new AgentConfig(

                        serverUrl,

                        Duration.ofSeconds(2),

                        requestTimeout
                );

        return new ControlPlaneClient(
                config,
                mapper
        );
    }

    // ========================================================
    // D. Valid response construction
    // ========================================================

    private ObjectNode validResponse() {

        ObjectNode root =
                mapper.createObjectNode();

        root.put(
                "commandId",
                COMMAND_ID.toString()
        );

        root.put(
                "attemptId",
                ATTEMPT_ID.toString()
        );

        root.put(
                "nodeId",
                NODE_ID.toString()
        );

        root.put("registrationEpoch", 1L);

        root.put("commandType", "NO_OP");

        root.put("payloadVersion", 1);

        root.putObject("payload")
                .put("message", SENSITIVE_PAYLOAD);

        root.put("attemptNumber", 1);

        root.put("maxAttempts", 3);

        root.put("leaseToken", LEASE_TOKEN);

        root.put(
                "claimedAt",
                NOW.toString()
        );

        root.put(
                "leaseExpiresAt",
                NOW.plusSeconds(30).toString()
        );

        root.put(
                "commandExpiresAt",
                NOW.plusSeconds(300).toString()
        );

        return root;
    }

    private void setJsonResponse(
            ObjectNode root
    ) throws IOException {

        responseBody.set(

                mapper.writeValueAsBytes(root)
        );
    }

    private void setTextResponse(
            String response
    ) {

        responseBody.set(

                response.getBytes(
                        StandardCharsets.UTF_8
                )
        );
    }

    // ========================================================
    // E. HTTP request handler
    // ========================================================

    private void handleRequest(
            HttpExchange exchange
    ) throws IOException {

        try {

            requestCount.incrementAndGet();

            exchange.getRequestBody()
                    .readAllBytes();

            requestReceived.countDown();

            ResponseMode mode =
                    responseMode.get();

            if (mode == ResponseMode.DELAY_HEADERS) {

                awaitResponseRelease();
            }

            for (String contentType
                    : responseContentTypes.get()) {

                exchange.getResponseHeaders()
                        .add(

                                "Content-Type",

                                contentType
                        );
            }

            byte[] bytes =
                    responseBody.get();

            int status =
                    responseStatus.get();

            if (mode == ResponseMode.CHUNKED) {

                exchange.sendResponseHeaders(
                        status,
                        0
                );

            } else {

                exchange.sendResponseHeaders(
                        status,
                        bytes.length
                );
            }

            headersSent.countDown();

            if (mode == ResponseMode.DELAY_BODY) {

                // Deliver part of the response before
                // withholding the remaining bytes.

                if (bytes.length > 1) {

                    exchange.getResponseBody()
                            .write(bytes, 0, 1);

                    exchange.getResponseBody()
                            .flush();

                    awaitResponseRelease();

                    exchange.getResponseBody()
                            .write(
                                    bytes,
                                    1,
                                    bytes.length - 1
                            );

                    return;
                }

                awaitResponseRelease();
            }

            if (mode == ResponseMode.CHUNKED) {

                int offset = 0;

                while (offset < bytes.length) {

                    int length = Math.min(

                            1024,

                            bytes.length - offset
                    );

                    exchange.getResponseBody()
                            .write(
                                    bytes,
                                    offset,
                                    length
                            );

                    exchange.getResponseBody()
                            .flush();

                    offset += length;
                }

            } else {

                exchange.getResponseBody()
                        .write(bytes);
            }

        } finally {

            exchange.close();
        }
    }

    private void awaitResponseRelease()
            throws IOException {

        try {

            if (!releaseResponse.await(
                    10,
                    TimeUnit.SECONDS
            )) {

                throw new IOException(
                        "Test response release timed out"
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IOException(
                    "Test HTTP handler interrupted"
            );
        }
    }

    // ========================================================
    // F. Common failure assertions
    // ========================================================

    private CommandClaimException assertFailure(

            ControlPlaneClient selectedClient,

            CommandClaimFailureReason expectedReason

    ) {

        CommandClaimException exception =
                assertThrows(

                        CommandClaimException.class,

                        () -> selectedClient.claimCommand(

                                identity,

                                request
                        )
                );

        assertEquals(

                expectedReason,

                exception.reason()
        );

        assertTrue(

                exception.isAllocationOutcomeUncertain()
        );

        assertSanitized(exception);

        return exception;
    }

    private void assertResponseFailure(
            CommandClaimFailureReason reason
    ) {

        CommandClaimException exception =
                assertFailure(
                        client,
                        reason
                );

        assertEquals(

                200,

                exception.httpStatus().orElseThrow()
        );

        assertEquals(1, requestCount.get());
    }

    private void assertSanitized(
            CommandClaimException exception
    ) {

        assertNull(exception.getCause());

        assertEquals(

                "Command claim failed: "
                        + exception.reason().name(),

                exception.getMessage()
        );

        String diagnostic =
                exception.toString();

        assertFalse(
                diagnostic.contains(CREDENTIAL)
        );

        assertFalse(
                diagnostic.contains(LEASE_TOKEN)
        );

        assertFalse(
                diagnostic.contains(SENSITIVE_PAYLOAD)
        );
    }

    // ========================================================
    // G. Content-Type validation
    // ========================================================

    @Test
    void shouldRejectMissingContentType() {

        responseContentTypes.set(
                List.of()
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_CONTENT_TYPE
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {

            "text/plain",

            "text/html",

            "application/xml",

            "application/octet-stream",

            "application/problem+json",

            "application/jsonp",

            "application/json; charset=UTF-16",

            "application/json; charset=ISO-8859-1",

            "application/json; charset=ASCII",

            "application/json; version=1",

            "application/json; charset=UTF-8; version=1",

            "application/json; charset=UTF-8; charset=UTF-8"
    })
    void shouldRejectUnsupportedContentTypes(
            String contentType
    ) {

        responseContentTypes.set(

                List.of(contentType)
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_CONTENT_TYPE
        );
    }

    @Test
    void shouldRejectDuplicateIdenticalContentTypes() {

        responseContentTypes.set(

                List.of(

                        "application/json",

                        "application/json"
                )
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_CONTENT_TYPE
        );
    }

    @Test
    void shouldRejectConflictingContentTypes() {

        responseContentTypes.set(

                List.of(

                        "application/json",

                        "text/plain"
                )
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_CONTENT_TYPE
        );
    }

    // ========================================================
    // H. Malformed JSON responses
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {

            "",

            " ",

            "\n\t",

            "null",

            "{}",

            "[]",

            "true",

            "123",

            "\"assignment\"",

            "{",

            "{\"commandId\":}",

            "<html>Invalid response</html>"
    })
    void shouldRejectInvalidJsonResponses(
            String response
    ) {

        setTextResponse(response);

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectTruncatedAssignment()
            throws Exception {

        String json =
                mapper.writeValueAsString(
                        validResponse()
                );

        setTextResponse(

                json.substring(
                        0,
                        json.length() - 1
                )
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectTrailingJsonDocuments()
            throws Exception {

        String json =
                mapper.writeValueAsString(
                        validResponse()
                );

        setTextResponse(
                json + " {}"
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectDuplicateRegistrationEpoch()
            throws Exception {

        String json =
                mapper.writeValueAsString(
                        validResponse()
                );

        setTextResponse(

                json.substring(
                        0,
                        json.length() - 1
                )

                        + ",\"registrationEpoch\":1}"
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectUnexpectedLeaseTokenHash()
            throws Exception {

        ObjectNode root =
                validResponse();

        root.put(

                "leaseTokenHash",

                "a".repeat(64)
        );

        setJsonResponse(root);

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectUnsupportedCommandType()
            throws Exception {

        ObjectNode root =
                validResponse();

        root.put(
                "commandType",
                "UNKNOWN_COMMAND"
        );

        setJsonResponse(root);

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    // ========================================================
    // I. UTF-8 response security
    // ========================================================

    @Test
    void shouldRejectMalformedUtf8() {

        responseBody.set(

                new byte[] {

                        (byte) 0xC3,

                        (byte) 0x28
                }
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectTruncatedUtf8Sequence() {

        responseBody.set(

                new byte[] {

                        (byte) 0xE2,

                        (byte) 0x82
                }
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectOverlongUtf8Encoding() {

        responseBody.set(

                new byte[] {

                        (byte) 0xC0,

                        (byte) 0xAF
                }
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectUtf8EncodedSurrogate() {

        responseBody.set(

                new byte[] {

                        (byte) 0xED,

                        (byte) 0xA0,

                        (byte) 0x80
                }
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldRejectUtf8ByteOrderMark()
            throws Exception {

        String json =
                mapper.writeValueAsString(
                        validResponse()
                );

        setTextResponse(

                "\uFEFF" + json
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldPreserveValidUnicodePayload()
            throws Exception {

        ObjectNode root =
                validResponse();

        String message =
                "CloudForge \u00E9 \u4E2D \uD83D\uDE00";

        root.putObject("payload")
                .put("message", message);

        setJsonResponse(root);

        AgentCommandAssignment assignment =
                client.claimCommand(

                        identity,

                        request

                ).orElseThrow();

        assertEquals(

                message,

                assignment.payload()
                        .get("message")
                        .textValue()
        );
    }

    // ========================================================
    // J. HTTP response byte boundaries
    // ========================================================

    private byte[] responseWithExactSize(
            int targetBytes
    ) throws IOException {

        String json =
                mapper.writeValueAsString(
                        validResponse()
                );

        int originalBytes =
                json.getBytes(
                        StandardCharsets.UTF_8
                ).length;

        assertTrue(
                targetBytes >= originalBytes
        );

        // Legal trailing JSON whitespace lets us
        // exercise the transport limit independently
        // from the command payload limit.

        String padded = json

                + " ".repeat(
                        targetBytes - originalBytes
                );

        byte[] bytes =
                padded.getBytes(
                        StandardCharsets.UTF_8
                );

        assertEquals(
                targetBytes,
                bytes.length
        );

        return bytes;
    }

    @ParameterizedTest
    @ValueSource(ints = {

            1024,

            4096,

            16384,

            32767,

            32768
    })
    void shouldAcceptBoundedFixedLengthResponses(
            int targetBytes
    ) throws Exception {

        responseBody.set(

                responseWithExactSize(
                        targetBytes
                )
        );

        assertTrue(

                client.claimCommand(

                        identity,

                        request

                ).isPresent()
        );

        assertEquals(1, requestCount.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {

            32769,

            65536,

            1048576
    })
    void shouldRejectOversizedFixedLengthResponses(
            int targetBytes
    ) throws Exception {

        responseBody.set(

                responseWithExactSize(
                        targetBytes
                )
        );

        CommandClaimException exception =
                assertFailure(

                        client,

                        CommandClaimFailureReason
                                .TRANSPORT_FAILURE
                );

        assertTrue(
                exception.httpStatus().isEmpty()
        );

        assertEquals(1, requestCount.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {

            1024,

            16384,

            32768
    })
    void shouldAcceptBoundedChunkedResponses(
            int targetBytes
    ) throws Exception {

        responseMode.set(
                ResponseMode.CHUNKED
        );

        responseBody.set(

                responseWithExactSize(
                        targetBytes
                )
        );

        assertTrue(

                client.claimCommand(

                        identity,

                        request

                ).isPresent()
        );

        assertEquals(1, requestCount.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {

            32769,

            65536,

            1048576
    })
    void shouldRejectOversizedChunkedResponses(
            int targetBytes
    ) throws Exception {

        responseMode.set(
                ResponseMode.CHUNKED
        );

        responseBody.set(

                responseWithExactSize(
                        targetBytes
                )
        );

        CommandClaimException exception =
                assertFailure(

                        client,

                        CommandClaimFailureReason
                                .TRANSPORT_FAILURE
                );

        assertTrue(
                exception.httpStatus().isEmpty()
        );

        assertEquals(1, requestCount.get());
    }

    @Test
    void shouldRejectOversizedErrorResponse()
            throws Exception {

        responseStatus.set(500);

        responseBody.set(

                responseWithExactSize(
                        MAXIMUM_RESPONSE_BYTES + 1
                )
        );

        CommandClaimException exception =
                assertFailure(

                        client,

                        CommandClaimFailureReason
                                .TRANSPORT_FAILURE
                );

        assertTrue(
                exception.httpStatus().isEmpty()
        );

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // K. Independent payload and transport limits
    // ========================================================

    @Test
    void shouldRejectOversizedPayloadWithinTransportLimit()
            throws Exception {

        ObjectNode root =
                validResponse();

        root.putObject("payload")
                .put(
                        "data",
                        "a".repeat(17000)
                );

        setJsonResponse(root);

        assertTrue(

                responseBody.get().length

                        < MAXIMUM_RESPONSE_BYTES
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    // ========================================================
    // L. Network availability
    // ========================================================

    @Test
    void shouldHandleUnavailableServer() {

        server.stop(0);

        server = null;

        CommandClaimException exception =
                assertFailure(

                        client,

                        CommandClaimFailureReason
                                .TRANSPORT_FAILURE
                );

        assertTrue(
                exception.httpStatus().isEmpty()
        );

        assertEquals(0, requestCount.get());
    }

    // ========================================================
    // M. Request deadline enforcement
    // ========================================================

    @Test
    void shouldTimeoutWhileWaitingForResponseHeaders() {

        responseMode.set(
                ResponseMode.DELAY_HEADERS
        );

        ControlPlaneClient timedClient =
                createClient(
                        Duration.ofSeconds(2)
                );

        try {

            CommandClaimException exception =
                    assertFailure(

                            timedClient,

                            CommandClaimFailureReason
                                    .REQUEST_TIMEOUT
                    );

            assertTrue(
                    exception.httpStatus().isEmpty()
            );

            assertEquals(
                    0L,
                    requestReceived.getCount()
            );

            assertEquals(1, requestCount.get());

        } finally {

            releaseResponse.countDown();
        }
    }

    @Test
    void shouldTimeoutWhileWaitingForResponseBody() {

        responseMode.set(
                ResponseMode.DELAY_BODY
        );

        ControlPlaneClient timedClient =
                createClient(
                        Duration.ofSeconds(2)
                );

        try {

            CommandClaimException exception =
                    assertFailure(

                            timedClient,

                            CommandClaimFailureReason
                                    .REQUEST_TIMEOUT
                    );

            assertTrue(
                    exception.httpStatus().isEmpty()
            );

            assertEquals(
                    0L,
                    headersSent.getCount()
            );

            assertEquals(1, requestCount.get());

        } finally {

            releaseResponse.countDown();
        }
    }

    // ========================================================
    // N. Thread interruption
    // ========================================================

    @Test
    void shouldNotTransmitWhenAlreadyInterrupted()
            throws Exception {

        FutureTask<Boolean> task =
                new FutureTask<>(() -> {

                    Thread.currentThread()
                            .interrupt();

                    try {

                        client.claimCommand(
                                identity,
                                request
                        );

                        return false;

                    } catch (InterruptedException exception) {

                        return true;

                    } finally {

                        Thread.interrupted();
                    }
                });

        Thread worker = Thread.ofPlatform()
                .daemon(true)
                .name("pre-interrupted-claim-test")
                .start(task);

        try {

            assertTrue(

                    task.get(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            assertEquals(0, requestCount.get());

        } finally {

            worker.interrupt();

            worker.join(5000);

            assertFalse(worker.isAlive());
        }
    }

    @Test
    void shouldPropagateInterruptionDuringClaim()
            throws Exception {

        responseMode.set(
                ResponseMode.DELAY_HEADERS
        );

        ControlPlaneClient slowClient =
                createClient(
                        Duration.ofSeconds(10)
                );

        FutureTask<Boolean> task =
                new FutureTask<>(() -> {

                    try {

                        slowClient.claimCommand(
                                identity,
                                request
                        );

                        return false;

                    } catch (InterruptedException exception) {

                        return true;
                    }
                });

        Thread worker = Thread.ofPlatform()
                .daemon(true)
                .name("interrupted-claim-test")
                .start(task);

        try {

            assertTrue(

                    requestReceived.await(
                            5,
                            TimeUnit.SECONDS
                    ),

                    "Claim request did not reach test server"
            );

            worker.interrupt();

            assertTrue(

                    task.get(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            assertEquals(1, requestCount.get());

        } finally {

            releaseResponse.countDown();

            worker.interrupt();

            worker.join(5000);

            assertFalse(worker.isAlive());
        }
    }

    // ========================================================
    // O. Sensitive response protection
    // ========================================================

    @Test
    void shouldSanitizeMalformedSensitiveResponse() {

        setTextResponse(

                "{\"leaseToken\":\""

                        + LEASE_TOKEN

                        + "\",\"credential\":\""

                        + CREDENTIAL

                        + "\",\"payload\":\""

                        + SENSITIVE_PAYLOAD
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );
    }

    @Test
    void shouldSanitizeServerErrorContainingSecrets() {

        responseStatus.set(500);

        setTextResponse(

                CREDENTIAL

                        + " "

                        + LEASE_TOKEN

                        + " "

                        + SENSITIVE_PAYLOAD
        );

        CommandClaimException exception =
                assertFailure(

                        client,

                        CommandClaimFailureReason
                                .SERVER_ERROR
                );

        assertEquals(

                500,

                exception.httpStatus().orElseThrow()
        );

        assertEquals(1, requestCount.get());
    }

    @Test
    void shouldNotAutomaticallyRetryUncertainResponse() {

        setTextResponse(
                "{malformed-response"
        );

        assertResponseFailure(

                CommandClaimFailureReason
                        .INVALID_RESPONSE
        );

        assertEquals(1, requestCount.get());
    }
}