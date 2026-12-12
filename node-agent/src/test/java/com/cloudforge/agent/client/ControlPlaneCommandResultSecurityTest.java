package com.cloudforge.agent.client;

import com.cloudforge.agent.command.CommandResultException;
import com.cloudforge.agent.command.CommandResultFailureReason;
import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.dto.AgentCommandResultRequest;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ControlPlaneCommandResultSecurityTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final UUID COMMAND_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String OTHER_TOKEN =
            "C".repeat(42) + "A";

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

    private static final int MAX_RESPONSE_BYTES =
            CommandLimits.MAX_RESULT_RESPONSE_BYTES;

    private HttpServer server;

    private HttpServer redirectTarget;

    private ExecutorService serverExecutor;

    private URI baseUri;

    private ControlPlaneClient client;

    private AgentIdentity identity;

    private final AtomicInteger requestCount =
            new AtomicInteger();

    private final AtomicInteger redirectTargetRequests =
            new AtomicInteger();

    private final AtomicReference<byte[]> capturedBody =
            new AtomicReference<>();

    private final AtomicReference<StubResponse> response =
            new AtomicReference<>();

    private final CountDownLatch requestReceived =
            new CountDownLatch(1);

    private final CountDownLatch releaseResponse =
            new CountDownLatch(1);

    private record StubResponse(
            int status,
            List<String> contentTypes,
            byte[] body,
            boolean chunked,
            String redirectLocation,
            boolean blockResponse,
            boolean disconnect
    ) {}

    // ========================================================
    // B. HTTP server lifecycle
    // ========================================================

    @BeforeEach
    void setUp() throws Exception {

        serverExecutor =
                Executors.newCachedThreadPool();

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.setExecutor(serverExecutor);

        server.createContext(
                "/",
                this::handleRequest
        );

        respond(
                200,
                List.of("application/json"),
                validResponseBytes(),
                false
        );

        server.start();

        baseUri = URI.create(
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
        );

        identity = new AgentIdentity(
                AgentIdentity.CURRENT_SCHEMA_VERSION,
                baseUri,
                NODE_ID,
                "cloudforge-test-node",
                1L,
                CREDENTIAL,
                10,
                CLAIMED_AT.minusSeconds(60)
        );

        client = createClient(
                Duration.ofSeconds(5)
        );
    }

    @AfterEach
    void tearDown() {

        releaseResponse.countDown();

        if (server != null) {
            server.stop(0);
        }

        if (redirectTarget != null) {
            redirectTarget.stop(0);
        }

        if (serverExecutor != null) {
            serverExecutor.shutdownNow();
        }
    }

    private ControlPlaneClient createClient(
            Duration timeout
    ) {

        return new ControlPlaneClient(
                new AgentConfig(
                        baseUri,
                        Duration.ofSeconds(2),
                        timeout
                ),
                AgentJson.createMapper()
        );
    }

    private void handleRequest(HttpExchange exchange)
            throws IOException {

        try {

            requestCount.incrementAndGet();

            capturedBody.set(
                    exchange.getRequestBody().readAllBytes()
            );

            StubResponse configured = response.get();

            requestReceived.countDown();

            if (configured.disconnect()) {
                return;
            }

            if (configured.blockResponse()) {

                try {

                    if (!releaseResponse.await(
                            15,
                            TimeUnit.SECONDS
                    )) {
                        return;
                    }

                } catch (InterruptedException exception) {

                    Thread.currentThread().interrupt();

                    return;
                }
            }

            for (String contentType
                    : configured.contentTypes()) {

                exchange.getResponseHeaders().add(
                        "Content-Type",
                        contentType
                );
            }

            if (configured.redirectLocation() != null) {

                exchange.getResponseHeaders().set(
                        "Location",
                        configured.redirectLocation()
                );
            }

            byte[] body = configured.body();

            if (body.length == 0) {

                exchange.sendResponseHeaders(
                        configured.status(),
                        -1
                );

                return;
            }

            long length =
                    configured.chunked()
                            ? 0
                            : body.length;

            exchange.sendResponseHeaders(
                    configured.status(),
                    length
            );

            exchange.getResponseBody().write(body);

        } finally {

            exchange.close();
        }
    }

    private void respond(
            int status,
            List<String> contentTypes,
            byte[] body,
            boolean chunked
    ) {

        response.set(
                new StubResponse(
                        status,
                        contentTypes,
                        body,
                        chunked,
                        null,
                        false,
                        false
                )
        );
    }

    private void configureBlockedResponse() {

        response.set(
                new StubResponse(
                        200,
                        List.of("application/json"),
                        validResponseBytes(),
                        false,
                        null,
                        true,
                        false
                )
        );
    }

    // ========================================================
    // C. Command fixtures
    // ========================================================

    private static AgentCommandAssignment assignment() {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                CommandLimits.PAYLOAD_VERSION_1,
                MAPPER.createObjectNode(),
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                CLAIMED_AT.plusSeconds(30),
                CLAIMED_AT.plusSeconds(300)
        );
    }

    private static AgentCommandResultRequest request() {

        return AgentCommandResultRequest.from(
                assignment(),
                CommandExecutionOutcome.succeeded(
                        MAPPER.createObjectNode()
                                .put("acknowledged", true)
                )
        );
    }

    private static ObjectNode validResponse() {

        ObjectNode root = MAPPER.createObjectNode();

        root.put("commandId", COMMAND_ID.toString());
        root.put("attemptId", ATTEMPT_ID.toString());
        root.put("nodeId", NODE_ID.toString());
        root.put("registrationEpoch", 1L);
        root.put("commandStatus", "SUCCEEDED");
        root.put("attemptStatus", "SUCCEEDED");
        root.put("attemptNumber", 1);

        root.put(
                "finishedAt",
                CLAIMED_AT.plusSeconds(5).toString()
        );

        root.put("idempotentReplay", false);

        return root;
    }

    private static byte[] validResponseBytes() {

        return validResponse().toString()
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] responseWithExactSize(
            int size
    ) {

        byte[] valid = validResponseBytes();

        if (size < valid.length) {

            throw new IllegalArgumentException(
                    "Requested size is too small"
            );
        }

        byte[] padded = Arrays.copyOf(valid, size);

        Arrays.fill(
                padded,
                valid.length,
                padded.length,
                (byte) ' '
        );

        return padded;
    }

    private CommandResultException submitExpectingFailure(
            CommandResultFailureReason expectedReason
    ) {

        CommandResultException exception =
                assertThrows(
                        CommandResultException.class,
                        () -> client.submitCommandResult(
                                identity,
                                assignment(),
                                request()
                        )
                );

        assertAll(
                () -> assertSame(
                        expectedReason,
                        exception.reason()
                ),
                () -> assertEquals(
                        expectedReason
                                .isSubmissionOutcomeUncertain(),
                        exception
                                .isSubmissionOutcomeUncertain()
                ),
                () -> assertNull(exception.getCause())
        );

        return exception;
    }

    // ========================================================
    // D. Malformed UTF-8 — 8 tests
    // ========================================================

    static Stream<byte[]> malformedUtf8Sequences() {

        return Stream.of(

                // Isolated continuation byte
                new byte[] {
                        (byte) 0x80
                },

                // Invalid leading byte
                new byte[] {
                        (byte) 0xFF
                },

                // Truncated two-byte sequence
                new byte[] {
                        (byte) 0xC2
                },

                // Invalid continuation byte
                new byte[] {
                        (byte) 0xC3,
                        (byte) 0x28
                },

                // Overlong encoding
                new byte[] {
                        (byte) 0xC0,
                        (byte) 0xAF
                },

                // UTF-8 encoded surrogate
                new byte[] {
                        (byte) 0xED,
                        (byte) 0xA0,
                        (byte) 0x80
                },

                // Code point beyond Unicode range
                new byte[] {
                        (byte) 0xF4,
                        (byte) 0x90,
                        (byte) 0x80,
                        (byte) 0x80
                },

                // Truncated four-byte sequence
                new byte[] {
                        (byte) 0xF0,
                        (byte) 0x9F,
                        (byte) 0x98
                }
        );
    }

    @ParameterizedTest
    @MethodSource("malformedUtf8Sequences")
    void shouldRejectMalformedUtf8(byte[] invalidBytes) {

        byte[] valid = validResponseBytes();

        byte[] body = Arrays.copyOf(
                valid,
                valid.length + invalidBytes.length
        );

        System.arraycopy(
                invalidBytes,
                0,
                body,
                valid.length,
                invalidBytes.length
        );

        respond(
                200,
                List.of("application/json"),
                body,
                false
        );

        CommandResultException exception =
                submitExpectingFailure(
                        CommandResultFailureReason.INVALID_RESPONSE
                );

        assertAll(
                () -> assertEquals(
                        200,
                        exception.httpStatus().orElseThrow()
                ),
                () -> assertEquals(
                        1,
                        requestCount.get()
                )
        );
    }

    // ========================================================
    // E. UTF-8 byte order mark — 1 test
    // ========================================================

    @Test
    void shouldRejectUtf8ByteOrderMark() {

        byte[] valid = validResponseBytes();

        byte[] body = new byte[valid.length + 3];

        body[0] = (byte) 0xEF;
        body[1] = (byte) 0xBB;
        body[2] = (byte) 0xBF;

        System.arraycopy(
                valid,
                0,
                body,
                3,
                valid.length
        );

        respond(
                200,
                List.of("application/json"),
                body,
                false
        );

        submitExpectingFailure(
                CommandResultFailureReason.INVALID_RESPONSE
        );
    }

    // ========================================================
    // F. Oversized responses — 6 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            32768,
            65536
    })
    void shouldRejectOversizedFixedLengthResponse(
            int size
    ) {

        respond(
                200,
                List.of("application/json"),
                responseWithExactSize(size),
                false
        );

        CommandResultException exception =
                submitExpectingFailure(
                        CommandResultFailureReason.TRANSPORT_FAILURE
                );

        assertAll(
                () -> assertTrue(
                        exception.httpStatus().isEmpty()
                ),
                () -> assertTrue(
                        exception
                                .isSubmissionOutcomeUncertain()
                ),
                () -> assertEquals(
                        1,
                        requestCount.get()
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            32768,
            65536
    })
    void shouldRejectOversizedChunkedResponse(
            int size
    ) {

        respond(
                200,
                List.of("application/json"),
                responseWithExactSize(size),
                true
        );

        submitExpectingFailure(
                CommandResultFailureReason.TRANSPORT_FAILURE
        );

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // G. Exact response boundaries — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            16383,
            16384
    })
    void shouldAcceptValidResponseWithinByteLimit(
            int size
    ) throws Exception {

        assertTrue(
                size <= MAX_RESPONSE_BYTES
        );

        respond(
                200,
                List.of("application/json"),
                responseWithExactSize(size),
                false
        );

        assertTrue(
                client.submitCommandResult(
                        identity,
                        assignment(),
                        request()
                ).isSucceeded()
        );

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // H. Duplicate Content-Type headers — 3 tests
    // ========================================================

    static Stream<Arguments> duplicateContentTypes() {

        return Stream.of(

                Arguments.of(
                        List.of(
                                "application/json",
                                "application/json"
                        )
                ),

                Arguments.of(
                        List.of(
                                "application/json",
                                "text/plain"
                        )
                ),

                Arguments.of(
                        List.of(
                                "text/html",
                                "application/json"
                        )
                )
        );
    }

    @ParameterizedTest
    @MethodSource("duplicateContentTypes")
    void shouldRejectDuplicateContentTypeHeaders(
            List<String> contentTypes
    ) {

        respond(
                200,
                contentTypes,
                validResponseBytes(),
                false
        );

        submitExpectingFailure(
                CommandResultFailureReason.INVALID_CONTENT_TYPE
        );
    }

    // ========================================================
    // I. Invalid Content-Type parameters — 5 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "application/json; charset=UTF-16",
            "application/json; charset=US-ASCII",
            "application/json; charset=",
            "application/json; charset=utf-8; charset=utf-8",
            "application/json, text/html"
    })
    void shouldRejectInvalidContentTypeParameters(
            String contentType
    ) {

        respond(
                200,
                List.of(contentType),
                validResponseBytes(),
                false
        );

        submitExpectingFailure(
                CommandResultFailureReason.INVALID_CONTENT_TYPE
        );
    }

    // ========================================================
    // J. Redirect protection — 5 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            301,
            302,
            303,
            307,
            308
    })
    void shouldNotFollowRedirectOrForwardCredentials(
            int status
    ) throws Exception {

        redirectTarget = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        redirectTarget.createContext(
                "/redirected",
                exchange -> {

                    try {

                        redirectTargetRequests
                                .incrementAndGet();

                        exchange.sendResponseHeaders(
                                200,
                                -1
                        );

                    } finally {

                        exchange.close();
                    }
                }
        );

        redirectTarget.start();

        String redirectLocation =
                "http://127.0.0.1:"
                        + redirectTarget
                                .getAddress().getPort()
                        + "/redirected";

        response.set(
                new StubResponse(
                        status,
                        List.of("application/json"),
                        new byte[0],
                        false,
                        redirectLocation,
                        false,
                        false
                )
        );

        CommandResultException exception =
                submitExpectingFailure(
                        CommandResultFailureReason
                                .UNEXPECTED_HTTP_STATUS
                );

        assertAll(
                () -> assertEquals(
                        status,
                        exception.httpStatus().orElseThrow()
                ),
                () -> assertEquals(
                        1,
                        requestCount.get()
                ),
                () -> assertEquals(
                        0,
                        redirectTargetRequests.get()
                )
        );
    }

    // ========================================================
    // K. Malformed and ambiguous JSON — 8 tests
    // ========================================================

    static Stream<String> maliciousJsonResponses() {

        String valid = validResponse().toString();

        String withoutClosingBrace =
                valid.substring(0, valid.length() - 1);

        return Stream.of(
                valid + "{}",

                valid + " null",

                valid + " invalid",

                withoutClosingBrace
                        + ",\"attemptStatus\":\"FAILED\"}",

                withoutClosingBrace
                        + ",\"registrationEpoch\":1}",

                withoutClosingBrace
                        + ",\"leaseToken\":\"unexpected\"}",

                withoutClosingBrace
                        + ",\"succeeded\":true}",

                "["
                        + valid
                        + "]"
        );
    }

    @ParameterizedTest
    @MethodSource("maliciousJsonResponses")
    void shouldRejectMalformedOrAmbiguousJson(
            String body
    ) {

        respond(
                200,
                List.of("application/json"),
                body.getBytes(StandardCharsets.UTF_8),
                false
        );

        submitExpectingFailure(
                CommandResultFailureReason.INVALID_RESPONSE
        );

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // L. Transport failure — 1 test
    // ========================================================

    @Test
    void shouldClassifyDisconnectedResponseAsUncertain() {

        response.set(
                new StubResponse(
                        200,
                        List.of(),
                        new byte[0],
                        false,
                        null,
                        false,
                        true
                )
        );

        CommandResultException exception =
                submitExpectingFailure(
                        CommandResultFailureReason.TRANSPORT_FAILURE
                );

        assertAll(
                () -> assertTrue(
                        exception
                                .isSubmissionOutcomeUncertain()
                ),
                () -> assertTrue(
                        exception.httpStatus().isEmpty()
                ),
                () -> assertTrue(
                        requestCount.get() >= 1
                )
        );
    }

    // ========================================================
    // M. Request timeout — 1 test
    // ========================================================

    @Test
    void shouldClassifyRequestTimeoutAsUncertain() {

        configureBlockedResponse();

        client = createClient(
                Duration.ofSeconds(2)
        );

        try {

            CommandResultException exception =
                    submitExpectingFailure(
                            CommandResultFailureReason.REQUEST_TIMEOUT
                    );

            assertAll(
                    () -> assertTrue(
                            exception
                                    .isSubmissionOutcomeUncertain()
                    ),
                    () -> assertTrue(
                            exception.httpStatus().isEmpty()
                    )
            );

        } finally {

            releaseResponse.countDown();
        }
    }

    // ========================================================
    // N. Thread interruption — 2 tests
    // ========================================================

    @Test
    void shouldHonorInterruptionBeforeNetworkCall() {

        Thread.currentThread().interrupt();

        try {

            assertThrows(
                    InterruptedException.class,
                    () -> client.submitCommandResult(
                            identity,
                            assignment(),
                            request()
                    )
            );

            assertEquals(0, requestCount.get());

        } finally {

            // Prevent interrupted status from leaking
            // into subsequent JUnit tests.
            Thread.interrupted();
        }
    }

    @Test
    void shouldPropagateInterruptionDuringSubmission()
            throws Exception {

        configureBlockedResponse();

        ExecutorService worker =
                Executors.newSingleThreadExecutor();

        AtomicReference<Thread> workerThread =
                new AtomicReference<>();

        try {

            Future<Boolean> result =
                    worker.submit(() -> {

                        workerThread.set(
                                Thread.currentThread()
                        );

                        try {

                            client.submitCommandResult(
                                    identity,
                                    assignment(),
                                    request()
                            );

                            return false;

                        } catch (InterruptedException expected) {

                            return true;
                        }
                    });

            assertTrue(
                    requestReceived.await(
                            3,
                            TimeUnit.SECONDS
                    ),
                    "Server did not receive the request"
            );

            Thread thread = workerThread.get();

            assertNotNull(thread);

            thread.interrupt();

            assertTrue(
                    result.get(
                            3,
                            TimeUnit.SECONDS
                    ),
                    "Submission did not propagate interruption"
            );

            assertEquals(1, requestCount.get());

        } finally {

            releaseResponse.countDown();

            worker.shutdownNow();
        }
    }

    // ========================================================
    // O. Lease token mismatch — 1 test
    // ========================================================

    @Test
    void shouldRejectMismatchedLeaseBeforeTransmission() {

        AgentCommandResultRequest wrongRequest =
                new AgentCommandResultRequest(
                        ATTEMPT_ID,
                        1L,
                        OTHER_TOKEN,
                        CommandAttemptStatus.SUCCEEDED,
                        MAPPER.createObjectNode()
                                .put("acknowledged", true),
                        null,
                        null
                );

        CommandResultException exception =
                assertThrows(
                        CommandResultException.class,
                        () -> client.submitCommandResult(
                                identity,
                                assignment(),
                                wrongRequest
                        )
                );

        assertAll(
                () -> assertSame(
                        CommandResultFailureReason
                                .REQUEST_PREPARATION_FAILED,
                        exception.reason()
                ),
                () -> assertFalse(
                        exception
                                .isSubmissionOutcomeUncertain()
                ),
                () -> assertEquals(
                        0,
                        requestCount.get()
                ),
                () -> assertNull(
                        capturedBody.get()
                )
        );
    }

    // ========================================================
    // P. Compact serialization — 1 test
    // ========================================================

    @Test
    void shouldSerializeCompactRequestWithoutMutatingMapper()
            throws Exception {

        ObjectMapper prettyMapper =
                AgentJson.createMapper()
                        .enable(
                                SerializationFeature.INDENT_OUTPUT
                        );

        ControlPlaneClient prettyClient =
                new ControlPlaneClient(
                        new AgentConfig(
                                baseUri,
                                Duration.ofSeconds(2),
                                Duration.ofSeconds(5)
                        ),
                        prettyMapper
                );

        assertTrue(
                prettyClient.submitCommandResult(
                        identity,
                        assignment(),
                        request()
                ).isSucceeded()
        );

        byte[] bytes = capturedBody.get();

        assertNotNull(bytes);

        String body = new String(
                bytes,
                StandardCharsets.UTF_8
        );

        assertAll(
                () -> assertFalse(
                        body.contains("\n")
                ),
                () -> assertFalse(
                        body.contains("\r")
                ),
                () -> assertEquals(
                        7,
                        MAPPER.readTree(body).size()
                ),
                () -> assertTrue(
                        prettyMapper.isEnabled(
                                SerializationFeature.INDENT_OUTPUT
                        )
                )
        );
    }

    // ========================================================
    // Q. Diagnostic redaction — 1 test
    // ========================================================

    @Test
    void shouldNotExposeSensitiveMalformedResponse() {

        String marker =
                "PRIVATE_RESPONSE_SECRET_MARKER";

        String body =
                "{\""
                        + marker
                        + "\":\""
                        + CREDENTIAL
                        + LEASE_TOKEN;

        respond(
                200,
                List.of("application/json"),
                body.getBytes(StandardCharsets.UTF_8),
                false
        );

        CommandResultException exception =
                submitExpectingFailure(
                        CommandResultFailureReason.INVALID_RESPONSE
                );

        assertAll(
                () -> assertFalse(
                        exception.toString().contains(marker)
                ),
                () -> assertFalse(
                        exception.toString().contains(CREDENTIAL)
                ),
                () -> assertFalse(
                        exception.toString().contains(LEASE_TOKEN)
                ),
                () -> assertNull(
                        exception.getCause()
                )
        );
    }
}