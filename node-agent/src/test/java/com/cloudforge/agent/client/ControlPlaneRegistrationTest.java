package com.cloudforge.agent.client;

import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentRegistrationRequest;
import com.cloudforge.agent.dto.AgentRegistrationResponse;
import com.cloudforge.agent.enrollment.RegistrationException;
import com.cloudforge.agent.enrollment.RegistrationFailureReason;
import com.cloudforge.agent.enrollment.RegistrationOutcome;
import com.cloudforge.agent.json.AgentJson;
import com.cloudforge.common.enums.NodeStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.core.JsonGenerator;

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
import java.util.OptionalInt;
import java.util.UUID;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ControlPlaneRegistrationTest {

    private static final String ENDPOINT =
            "/api/v1/agents/register";

    private static final String NODE_NAME =
            "cloudforge-node-01";

    private static final String TOKEN =
            "A".repeat(43);

    private static final String CREDENTIAL =
            "B".repeat(42) + "A";

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final Instant REGISTERED_AT =
            Instant.parse("2026-12-07T10:00:00Z");

    private static final int MAXIMUM_BYTES =
            16 * 1024;

    private HttpServer server;

    private ExecutorService workers;

    private AtomicInteger requests;

    private CountDownLatch releaseServer;

    private ObjectMapper mapper;

    private record CapturedRequest(
            String method,
            String path,
            String accept,
            String contentType,
            String authorization,
            byte[] body
    ) {
    }

    private AtomicReference<CapturedRequest> captured;

    // Test lifecycle

    @BeforeEach
    void setUp() throws IOException {

        mapper = AgentJson.createMapper();

        requests = new AtomicInteger();

        captured = new AtomicReference<>();

        releaseServer = new CountDownLatch(1);

        workers = Executors.newCachedThreadPool();

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.setExecutor(workers);

        server.start();
    }

    @AfterEach
    void tearDown() throws InterruptedException {

        releaseServer.countDown();

        try {

            server.stop(0);

        } finally {

            workers.shutdownNow();

            assertTrue(
                    workers.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    // Reusable fixtures

    private ControlPlaneClient client() {

        return client(Duration.ofSeconds(3), mapper);
    }

    private ControlPlaneClient client(
            Duration timeout
    ) {

        return client(timeout, mapper);
    }

    private ControlPlaneClient client(
            Duration timeout,
            ObjectMapper objectMapper
    ) {

        AgentConfig config = new AgentConfig(

                URI.create(
                        "http://127.0.0.1:"
                                + server.getAddress().getPort()
                ),

                Duration.ofSeconds(2),

                timeout
        );

        return new ControlPlaneClient(
                config,
                objectMapper
        );
    }

    private static AgentRegistrationRequest request() {

        return new AgentRegistrationRequest(

                TOKEN,

                NODE_NAME,

                "cloudforge-host",

                "Linux",

                "amd64",

                "6.8.0",

                "0.1.0-SNAPSHOT",

                4000,

                8192L,

                102400L
        );
    }

    private ObjectNode validResponse() {

        ObjectNode response =
                mapper.createObjectNode();

        response.put(
                "nodeId",
                NODE_ID.toString()
        );

        response.put("nodeName", NODE_NAME);

        response.put("status", "REGISTERING");

        response.put("registrationEpoch", 1);

        response.put("credential", CREDENTIAL);

        response.put("heartbeatIntervalSeconds", 10);

        response.put(
                "registeredAt",
                REGISTERED_AT.toString()
        );

        return response;
    }

    private static byte[] utf8(String value) {

        return value.getBytes(StandardCharsets.UTF_8);
    }

    private void captureRequest(
            HttpExchange exchange
    ) throws IOException {

        requests.incrementAndGet();

        captured.set(
                new CapturedRequest(

                        exchange.getRequestMethod(),

                        exchange.getRequestURI().getPath(),

                        exchange.getRequestHeaders()
                                .getFirst("Accept"),

                        exchange.getRequestHeaders()
                                .getFirst("Content-Type"),

                        exchange.getRequestHeaders()
                                .getFirst("Authorization"),

                        exchange.getRequestBody()
                                .readAllBytes()
                )
        );
    }

    private static void respond(
            HttpExchange exchange,
            int status,
            List<String> contentTypes,
            byte[] body,
            boolean chunked
    ) throws IOException {

        try {

            for (String contentType : contentTypes) {

                exchange.getResponseHeaders()
                        .add("Content-Type", contentType);
            }

            long length = body.length == 0
                    ? -1
                    : chunked ? 0 : body.length;

            exchange.sendResponseHeaders(
                    status,
                    length
            );

            if (body.length > 0) {

                exchange.getResponseBody()
                        .write(body);
            }

        } finally {

            exchange.close();
        }
    }

    private void configureResponse(
            int status,
            List<String> contentTypes,
            byte[] body,
            boolean chunked
    ) {

        server.createContext(

                ENDPOINT,

                exchange -> {

                    captureRequest(exchange);

                    respond(
                            exchange,
                            status,
                            contentTypes,
                            body,
                            chunked
                    );
                }
        );
    }

    private void configureJsonResponse(
            int status,
            String body
    ) {

        configureResponse(
                status,
                List.of("application/json"),
                utf8(body),
                false
        );
    }

    private static void assertFailure(
            RegistrationException exception,
            RegistrationFailureReason reason,
            RegistrationOutcome outcome,
            OptionalInt status
    ) {

        assertSame(reason, exception.reason());

        assertSame(outcome, exception.outcome());

        assertEquals(status, exception.httpStatusCode());

        assertNull(exception.getCause());

        assertEquals(
                0,
                exception.getSuppressed().length
        );

        assertFalse(
                exception.toString().contains(TOKEN)
        );

        assertFalse(
                exception.toString().contains(CREDENTIAL)
        );
    }

    // Successful registration and outbound request contract

    @Test
    void shouldSendCorrectRegistrationRequest()
            throws Exception {

        configureJsonResponse(
                201,
                validResponse().toString()
        );

        AgentRegistrationResponse response =
                client().register(request());

        assertEquals(NODE_ID, response.nodeId());

        assertEquals(NODE_NAME, response.nodeName());

        assertEquals(
                NodeStatus.REGISTERING,
                response.status()
        );

        assertEquals(1L, response.registrationEpoch());

        assertEquals(CREDENTIAL, response.credential());

        assertEquals(
                10,
                response.heartbeatIntervalSeconds()
        );

        assertEquals(
                REGISTERED_AT,
                response.registeredAt()
        );

        assertEquals(1, requests.get());

        CapturedRequest actual = captured.get();

        assertNotNull(actual);

        assertEquals("POST", actual.method());

        assertEquals(ENDPOINT, actual.path());

        assertEquals("application/json", actual.accept());

        assertEquals(
                "application/json",
                actual.contentType()
        );

        assertNull(actual.authorization());

        JsonNode json = mapper.readTree(actual.body());

        assertEquals(10, json.size());

        assertEquals(
                TOKEN,
                json.path("enrollmentToken").asText()
        );

        assertEquals(
                NODE_NAME,
                json.path("nodeName").asText()
        );

        assertEquals(
                "cloudforge-host",
                json.path("hostname").asText()
        );

        assertEquals(
                "Linux",
                json.path("platform").asText()
        );

        assertEquals(
                "amd64",
                json.path("architecture").asText()
        );

        assertEquals(
                "6.8.0",
                json.path("osVersion").asText()
        );

        assertEquals(
                "0.1.0-SNAPSHOT",
                json.path("agentVersion").asText()
        );

        assertTrue(
                json.path("cpuCapacityMillicores")
                        .isIntegralNumber()
        );

        assertEquals(
                4000,
                json.path("cpuCapacityMillicores")
                        .asInt()
        );

        assertEquals(
                8192L,
                json.path("memoryCapacityMib")
                        .asLong()
        );

        assertEquals(
                102400L,
                json.path("diskCapacityMib")
                        .asLong()
        );
    }

    @Test
    void shouldAcceptNormalizedNodeName()
            throws Exception {

        configureJsonResponse(
                201,
                validResponse().toString()
        );

        AgentRegistrationRequest normalized =
                new AgentRegistrationRequest(
                        TOKEN,
                        "  " + NODE_NAME + "  ",
                        "host",
                        "Linux",
                        "amd64",
                        null,
                        "0.1.0-SNAPSHOT",
                        1000,
                        1024L,
                        null
                );

        AgentRegistrationResponse response =
                client().register(normalized);

        assertEquals(NODE_NAME, response.nodeName());

        JsonNode sent =
                mapper.readTree(captured.get().body());

        assertEquals(
                NODE_NAME,
                sent.path("nodeName").asText()
        );
    }

    @Test
    void shouldPreserveUnicodeRequestMetadata()
            throws Exception {

        configureJsonResponse(
                201,
                validResponse().toString()
        );

        String hostname =
                "cloud-\u0928\u094B\u0921";

        AgentRegistrationRequest unicodeRequest =
                new AgentRegistrationRequest(
                        TOKEN,
                        NODE_NAME,
                        hostname,
                        "Linux",
                        "amd64",
                        null,
                        "0.1.0-SNAPSHOT",
                        1000,
                        1024L,
                        null
                );

        client().register(unicodeRequest);

        JsonNode sent =
                mapper.readTree(captured.get().body());

        assertEquals(
                hostname,
                sent.path("hostname").asText()
        );
    }

    // Response Content-Type validation

    @ParameterizedTest
    @ValueSource(strings = {
            "application/json",
            "Application/JSON",
            "APPLICATION/JSON",
            "application/json; charset=UTF-8",
            "application/json;charset=utf-8",
            "application/json; charset=\"utf-8\"",
            "application/json ; charset = UTF-8"
    })
    void shouldAcceptSupportedContentTypes(
            String contentType
    ) throws Exception {

        configureResponse(
                201,
                List.of(contentType),
                utf8(validResponse().toString()),
                false
        );

        assertEquals(
                NODE_ID,
                client().register(request()).nodeId()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "text/html",
            "text/plain",
            "application/xml",
            "application/problem+json",
            "application/jsonp",
            "application/json; charset=UTF-16",
            "application/json; charset=ISO-8859-1",
            "application/json; charset=",
            "application/json; charset=\"utf-8",
            "application/json; version=1",
            "application/json; charset=utf-8; version=1",
            "application/json; charset=utf-8; charset=utf-8",
            "application/json, application/json",
            "application/json; charset=utf-8, text/plain"
    })
    void shouldRejectUnsupportedContentTypes(
            String contentType
    ) {

        configureResponse(
                201,
                List.of(contentType),
                utf8(validResponse().toString()),
                false
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_CONTENT_TYPE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @Test
    void shouldRejectMissingContentType() {

        configureResponse(
                201,
                List.of(),
                utf8(validResponse().toString()),
                false
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_CONTENT_TYPE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @Test
    void shouldRejectDuplicateContentTypeHeaders() {

        configureResponse(
                201,
                List.of(
                        "application/json",
                        "application/json"
                ),
                utf8(validResponse().toString()),
                false
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_CONTENT_TYPE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    // HTTP status classification

    private static Stream<Arguments> failureStatuses() {

        return Stream.of(

                Arguments.of(
                        200,
                        RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                        RegistrationOutcome.UNKNOWN
                ),

                Arguments.of(
                        202,
                        RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                        RegistrationOutcome.UNKNOWN
                ),

                Arguments.of(
                        400,
                        RegistrationFailureReason.REQUEST_REJECTED,
                        RegistrationOutcome.REJECTED
                ),

                Arguments.of(
                        401,
                        RegistrationFailureReason.ENROLLMENT_TOKEN_REJECTED,
                        RegistrationOutcome.REJECTED
                ),

                Arguments.of(
                        403,
                        RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                        RegistrationOutcome.UNKNOWN
                ),

                Arguments.of(
                        404,
                        RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                        RegistrationOutcome.UNKNOWN
                ),

                Arguments.of(
                        409,
                        RegistrationFailureReason.NODE_NAME_CONFLICT,
                        RegistrationOutcome.REJECTED
                ),

                Arguments.of(
                        422,
                        RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                        RegistrationOutcome.UNKNOWN
                ),

                Arguments.of(
                        429,
                        RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                        RegistrationOutcome.UNKNOWN
                ),

                Arguments.of(
                        500,
                        RegistrationFailureReason.SERVER_ERROR,
                        RegistrationOutcome.UNKNOWN
                ),

                Arguments.of(
                        502,
                        RegistrationFailureReason.SERVER_ERROR,
                        RegistrationOutcome.UNKNOWN
                ),

                Arguments.of(
                        503,
                        RegistrationFailureReason.SERVER_ERROR,
                        RegistrationOutcome.UNKNOWN
                ),

                Arguments.of(
                        504,
                        RegistrationFailureReason.SERVER_ERROR,
                        RegistrationOutcome.UNKNOWN
                )
        );
    }

    @ParameterizedTest
    @MethodSource("failureStatuses")
    void shouldClassifyHttpFailures(
            int status,
            RegistrationFailureReason reason,
            RegistrationOutcome outcome
    ) {

        configureJsonResponse(
                status,
                "{\"message\":\"fictional-sensitive-error\"}"
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                reason,
                outcome,
                OptionalInt.of(status)
        );

        assertFalse(
                exception.toString()
                        .contains("fictional-sensitive-error")
        );

        assertEquals(1, requests.get());
    }

    @Test
    void shouldClassifyStatusBeforeContentType() {

        configureResponse(
                401,
                List.of("text/html"),
                utf8("<html>Rejected</html>"),
                false
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.ENROLLMENT_TOKEN_REJECTED,
                RegistrationOutcome.REJECTED,
                OptionalInt.of(401)
        );
    }

    // Redirect protection

    @ParameterizedTest
    @ValueSource(ints = {
            301, 302, 303, 307, 308
    })
    void shouldNeverFollowRegistrationRedirect(
            int status
    ) {

        AtomicInteger forwarded =
                new AtomicInteger();

        server.createContext(
                "/redirect-target",
                exchange -> {

                    forwarded.incrementAndGet();

                    respond(
                            exchange,
                            201,
                            List.of("application/json"),
                            utf8(validResponse().toString()),
                            false
                    );
                }
        );

        server.createContext(
                ENDPOINT,
                exchange -> {

                    captureRequest(exchange);

                    exchange.getResponseHeaders()
                            .set(
                                    "Location",
                                    "/redirect-target"
                            );

                    respond(
                            exchange,
                            status,
                            List.of(),
                            new byte[0],
                            false
                    );
                }
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.UNEXPECTED_REDIRECT,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(status)
        );

        assertEquals(1, requests.get());

        assertEquals(0, forwarded.get());
    }

    // Invalid registration response bodies

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "{",
            "null",
            "[]",
            "{}",
            "not-json",
            "{\"status\":\"REGISTERING\",}"
    })
    void shouldRejectMalformedOrIncompleteResponse(
            String body
    ) {

        configureJsonResponse(201, body);

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "nodeName",
            "status",
            "registrationEpoch",
            "credential",
            "heartbeatIntervalSeconds",
            "registeredAt"
    })
    void shouldRejectMissingRequiredResponseField(
            String field
    ) {

        ObjectNode body = validResponse();

        body.remove(field);

        configureJsonResponse(201, body.toString());

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "invalid",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA!",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB"
    })
    void shouldRejectInvalidCredential(
            String credential
    ) {

        ObjectNode body = validResponse();

        body.put("credential", credential);

        configureJsonResponse(201, body.toString());

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "another-node",
            "CloudForge-node-01",
            "cloudforge-node-01 ",
            " cloudforge-node-01"
    })
    void shouldRejectReturnedNodeNameMismatch(
            String nodeName
    ) {

        ObjectNode body = validResponse();

        body.put("nodeName", nodeName);

        configureJsonResponse(201, body.toString());

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.NODE_NAME_MISMATCH,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @Test
    void shouldRejectDuplicateCredentialProperty() {

        String body =
                validResponse().toString()
                        .replaceFirst(
                                "\\}$",
                                ",\"credential\":\""
                                        + CREDENTIAL + "\"}"
                        );

        configureJsonResponse(201, body);

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @Test
    void shouldRejectTrailingJsonContent() {

        configureJsonResponse(
                201,
                validResponse() + " {}"
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @Test
    void shouldRejectUnexpectedResponseField() {

        ObjectNode body = validResponse();

        body.put("unexpectedField", true);

        configureJsonResponse(201, body.toString());

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    // Encoding security

    @Test
    void shouldRejectMalformedUtf8() {

        byte[] valid =
                utf8(validResponse().toString());

        byte[] malformed =
                Arrays.copyOf(valid, valid.length + 1);

        malformed[malformed.length - 1] =
                (byte) 0xFF;

        configureResponse(
                201,
                List.of("application/json"),
                malformed,
                false
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    @Test
    void shouldRejectLeadingUtf8Bom() {

        configureJsonResponse(
                201,
                "\uFEFF" + validResponse()
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    // Response size enforcement

    private byte[] sizedResponse(int bytes) {

        String json = validResponse().toString();

        int padding = bytes - utf8(json).length;

        assertTrue(padding >= 0);

        byte[] body =
                utf8(json + " ".repeat(padding));

        assertEquals(bytes, body.length);

        return body;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldAcceptExactMaximumResponseSize(
            boolean chunked
    ) throws Exception {

        configureResponse(
                201,
                List.of("application/json"),
                sizedResponse(MAXIMUM_BYTES),
                chunked
        );

        assertEquals(
                NODE_ID,
                client().register(request()).nodeId()
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectOversizedRegistrationResponse(
            boolean chunked
    ) {

        configureResponse(
                201,
                List.of("application/json"),
                sizedResponse(MAXIMUM_BYTES + 1),
                chunked
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.TRANSPORT_FAILURE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.empty()
        );
    }

    @Test
    void shouldRejectOversizedErrorResponse() {

        configureResponse(
                400,
                List.of("application/json"),
                sizedResponse(MAXIMUM_BYTES + 1),
                false
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.TRANSPORT_FAILURE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.empty()
        );
    }

    // Execution deadlines

    @Test
    void shouldRejectDelayedResponseHeaders() {

        CountDownLatch entered =
                new CountDownLatch(1);

        server.createContext(
                ENDPOINT,
                exchange -> {

                    try {

                        captureRequest(exchange);

                        entered.countDown();

                        releaseServer.await(
                                10,
                                TimeUnit.SECONDS
                        );

                    } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                    } finally {

                        exchange.close();
                    }
                }
        );

        ControlPlaneClient client =
                client(Duration.ofMillis(1500));

        long start = System.nanoTime();

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client.register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.EXECUTION_TIMEOUT,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.empty()
        );

        assertEquals(0L, entered.getCount());

        assertTrue(
                System.nanoTime() - start
                        < Duration.ofSeconds(5).toNanos()
        );

        assertEquals(1, requests.get());
    }

    @Test
    void shouldRejectStalledRegistrationResponseBody() {

        CountDownLatch partialSent =
                new CountDownLatch(1);

        server.createContext(
                ENDPOINT,
                exchange -> {

                    try {

                        captureRequest(exchange);

                        exchange.getResponseHeaders()
                                .set(
                                        "Content-Type",
                                        "application/json"
                                );

                        exchange.sendResponseHeaders(
                                201,
                                1000
                        );

                        exchange.getResponseBody()
                                .write(utf8("{\"nodeId\":"));

                        exchange.getResponseBody()
                                .flush();

                        partialSent.countDown();

                        releaseServer.await(
                                10,
                                TimeUnit.SECONDS
                        );

                    } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                    } finally {

                        exchange.close();
                    }
                }
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client(
                                Duration.ofMillis(1500)
                        ).register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.EXECUTION_TIMEOUT,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.empty()
        );

        assertEquals(0L, partialSent.getCount());

        assertEquals(1, requests.get());
    }

    // Local request preparation

    @Test
    void shouldRejectNullRequestWithoutSubmitting() {

        configureJsonResponse(
                201,
                validResponse().toString()
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(null)
                );

        assertFailure(
                exception,
                RegistrationFailureReason.REQUEST_PREPARATION_FAILED,
                RegistrationOutcome.NOT_SUBMITTED,
                OptionalInt.empty()
        );

        assertEquals(0, requests.get());
    }

    @Test
    void shouldSanitizeSerializationFailure() {

        configureJsonResponse(
                201,
                validResponse().toString()
        );

        ObjectMapper failingMapper =
                AgentJson.createMapper();

        SimpleModule module = new SimpleModule();

        module.addSerializer(

                AgentRegistrationRequest.class,

                new JsonSerializer<AgentRegistrationRequest>() {

                    @Override
                    public void serialize(
                            AgentRegistrationRequest value,
                            JsonGenerator generator,
                            SerializerProvider provider
                    ) throws IOException {

                        throw new IOException(
                                "fictional-sensitive-serialization"
                        );
                    }
                }
        );

        failingMapper.registerModule(module);

        RegistrationException exception =
                assertThrows(

                        RegistrationException.class,

                        () -> client(
                                Duration.ofSeconds(3),
                                failingMapper
                        ).register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.REQUEST_PREPARATION_FAILED,
                RegistrationOutcome.NOT_SUBMITTED,
                OptionalInt.empty()
        );

        assertFalse(
                exception.toString().contains(
                        "fictional-sensitive-serialization"
                )
        );

        assertEquals(0, requests.get());
    }

    // Interruption

    @Test
    void shouldPropagatePreExistingInterruption() {

        configureJsonResponse(
                201,
                validResponse().toString()
        );

        ControlPlaneClient client = client();

        try {

            Thread.currentThread().interrupt();

            assertThrows(
                    InterruptedException.class,
                    () -> client.register(request())
            );

            assertEquals(0, requests.get());

        } finally {

            Thread.interrupted();
        }
    }

    // Sensitive diagnostic protection

    @Test
    void shouldNotExposeMalformedSensitiveResponse() {

        configureJsonResponse(
                201,
                "{\"credential\":\"" + CREDENTIAL
        );

        RegistrationException exception =
                assertThrows(
                        RegistrationException.class,
                        () -> client().register(request())
                );

        assertFailure(
                exception,
                RegistrationFailureReason.INVALID_RESPONSE,
                RegistrationOutcome.UNKNOWN,
                OptionalInt.of(201)
        );
    }

    // Recovery after rejection

    @Test
    void shouldRemainUsableAfterInvalidResponse()
            throws Exception {

        server.createContext(
                ENDPOINT,
                exchange -> {

                    captureRequest(exchange);

                    String body =
                            requests.get() == 1
                                    ? "{}"
                                    : validResponse().toString();

                    respond(
                            exchange,
                            201,
                            List.of("application/json"),
                            utf8(body),
                            false
                    );
                }
        );

        ControlPlaneClient client = client();

        assertThrows(
                RegistrationException.class,
                () -> client.register(request())
        );

        assertEquals(1, requests.get());

        AgentRegistrationResponse response =
                client.register(request());

        assertEquals(NODE_ID, response.nodeId());

        assertEquals(2, requests.get());
    }
}