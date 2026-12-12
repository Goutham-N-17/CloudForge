package com.cloudforge.agent.client;

import com.cloudforge.agent.command.CommandResultException;
import com.cloudforge.agent.command.CommandResultFailureReason;
import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.config.AgentConfig;
import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.dto.AgentCommandResultRequest;
import com.cloudforge.agent.dto.AgentCommandResultResponse;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.HashSet;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ControlPlaneCommandResultTest {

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

    private static final UUID OTHER_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440099"
            );

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String OTHER_TOKEN =
            "C".repeat(42) + "A";

    private static final String ERROR_CODE =
            "EXECUTION_FAILED";

    private static final String ERROR_MESSAGE =
            "Command execution failed";

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

    private static final Instant FINISHED_AT =
            CLAIMED_AT.plusSeconds(5);

    private static final Instant LEASE_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(30);

    private static final Instant COMMAND_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(300);

    private static final String EXPECTED_PATH =
            "/api/v1/agents/"
                    + NODE_ID
                    + "/commands/"
                    + COMMAND_ID
                    + "/result";

    private HttpServer server;

    private URI baseUri;

    private ControlPlaneClient client;

    private AgentIdentity identity;

    private final AtomicInteger requestCount =
            new AtomicInteger();

    private final AtomicReference<CapturedRequest>
            capturedRequest = new AtomicReference<>();

    private final AtomicReference<StubResponse>
            stubResponse = new AtomicReference<>();

    // ========================================================
    // B. HTTP test server lifecycle
    // ========================================================

    @BeforeEach
    void setUp() throws Exception {

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.createContext(
                "/",
                this::handleRequest
        );

        stubResponse.set(
                new StubResponse(
                        200,
                        "application/json",
                        successAcknowledgement(false).toString()
                )
        );

        server.start();

        baseUri = URI.create(
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
        );

        client = new ControlPlaneClient(
                new AgentConfig(
                        baseUri,
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5)
                ),
                AgentJson.createMapper()
        );

        identity = identityFor(
                baseUri,
                NODE_ID,
                1L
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

            byte[] requestBytes =
                    exchange.getRequestBody().readAllBytes();

            capturedRequest.set(
                    new CapturedRequest(
                            exchange.getRequestMethod(),
                            exchange.getRequestURI().getPath(),
                            exchange.getRequestURI().getRawQuery(),
                            exchange.getRequestHeaders()
                                    .getFirst("Authorization"),
                            exchange.getRequestHeaders()
                                    .getFirst("Content-Type"),
                            exchange.getRequestHeaders()
                                    .getFirst("Accept"),
                            requestBytes
                    )
            );

            StubResponse response = stubResponse.get();

            if (response.contentType() != null) {

                exchange.getResponseHeaders().set(
                        "Content-Type",
                        response.contentType()
                );
            }

            byte[] responseBytes =
                    response.body().getBytes(
                            StandardCharsets.UTF_8
                    );

            if (response.status() == 204
                    || response.status() == 304
                    || responseBytes.length == 0) {

                exchange.sendResponseHeaders(
                        response.status(),
                        -1
                );

            } else {

                exchange.sendResponseHeaders(
                        response.status(),
                        responseBytes.length
                );

                exchange.getResponseBody()
                        .write(responseBytes);
            }

        } finally {

            exchange.close();
        }
    }

    private record CapturedRequest(
            String method,
            String path,
            String query,
            String authorization,
            String contentType,
            String accept,
            byte[] body
    ) {}

    private record StubResponse(
            int status,
            String contentType,
            String body
    ) {}

    // ========================================================
    // C. Assignment and request construction
    // ========================================================

    private static AgentIdentity identityFor(
            URI uri,
            UUID nodeId,
            long epoch
    ) {

        return new AgentIdentity(
                AgentIdentity.CURRENT_SCHEMA_VERSION,
                uri,
                nodeId,
                "cloudforge-test-node",
                epoch,
                CREDENTIAL,
                10,
                CLAIMED_AT.minusSeconds(60)
        );
    }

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
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private static AgentCommandResultRequest successRequest() {

        return AgentCommandResultRequest.from(
                assignment(),
                CommandExecutionOutcome.succeeded(
                        MAPPER.createObjectNode()
                                .put("acknowledged", true)
                )
        );
    }

    private static AgentCommandResultRequest failureRequest() {

        return AgentCommandResultRequest.from(
                assignment(),
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE
                )
        );
    }

    private static AgentCommandResultRequest requestWithIdentity(
            UUID attemptId,
            long epoch,
            String token
    ) {

        return new AgentCommandResultRequest(
                attemptId,
                epoch,
                token,
                CommandAttemptStatus.SUCCEEDED,
                MAPPER.createObjectNode()
                        .put("acknowledged", true),
                null,
                null
        );
    }

    // ========================================================
    // D. Response fixtures
    // ========================================================

    private static ObjectNode successAcknowledgement(
            boolean replay
    ) {

        ObjectNode root = MAPPER.createObjectNode();

        root.put("commandId", COMMAND_ID.toString());
        root.put("attemptId", ATTEMPT_ID.toString());
        root.put("nodeId", NODE_ID.toString());
        root.put("registrationEpoch", 1L);
        root.put("commandStatus", "SUCCEEDED");
        root.put("attemptStatus", "SUCCEEDED");
        root.put("attemptNumber", 1);
        root.put("finishedAt", FINISHED_AT.toString());
        root.put("idempotentReplay", replay);

        return root;
    }

    private static ObjectNode failureAcknowledgement(
            boolean replay
    ) {

        ObjectNode root =
                successAcknowledgement(replay);

        root.put("commandStatus", "FAILED");
        root.put("attemptStatus", "FAILED");

        return root;
    }

    private void respond(
            int status,
            String contentType,
            String body
    ) {

        stubResponse.set(
                new StubResponse(
                        status,
                        contentType,
                        body
                )
        );
    }

    private AgentCommandResultResponse submitSuccess()
            throws Exception {

        return client.submitCommandResult(
                identity,
                assignment(),
                successRequest()
        );
    }

    private JsonNode capturedJson() throws Exception {

        CapturedRequest captured =
                capturedRequest.get();

        assertNotNull(captured);

        return MAPPER.readTree(captured.body());
    }

    private CommandResultException assertFailure(
            CommandResultFailureReason expectedReason,
            Integer expectedHttpStatus
    ) {

        CommandResultException exception =
                assertThrows(
                        CommandResultException.class,
                        this::submitSuccess
                );

        OptionalInt expectedStatus =
                expectedHttpStatus == null
                        ? OptionalInt.empty()
                        : OptionalInt.of(expectedHttpStatus);

        assertAll(
                () -> assertSame(
                        expectedReason,
                        exception.reason()
                ),
                () -> assertEquals(
                        expectedStatus,
                        exception.httpStatus()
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

    private void assertPreparationFailure(
            AgentIdentity suppliedIdentity,
            AgentCommandAssignment suppliedAssignment,
            AgentCommandResultRequest suppliedRequest
    ) {

        CommandResultException exception =
                assertThrows(
                        CommandResultException.class,
                        () -> client.submitCommandResult(
                                suppliedIdentity,
                                suppliedAssignment,
                                suppliedRequest
                        )
                );

        assertAll(
                () -> assertSame(
                        CommandResultFailureReason
                                .REQUEST_PREPARATION_FAILED,
                        exception.reason()
                ),
                () -> assertTrue(
                        exception.httpStatus().isEmpty()
                ),
                () -> assertFalse(
                        exception
                                .isSubmissionOutcomeUncertain()
                ),
                () -> assertNull(exception.getCause()),
                () -> assertEquals(0, requestCount.get()),
                () -> assertNull(capturedRequest.get())
        );
    }

    // ========================================================
    // E. Successful and failed submissions — 4 tests
    // ========================================================

    @Test
    void shouldSubmitSuccessfulExecutionResult()
            throws Exception {

        AgentCommandResultResponse response =
                submitSuccess();

        assertAll(
                () -> assertTrue(response.isSucceeded()),
                () -> assertFalse(response.isFailed()),
                () -> assertTrue(response.isNewlyAccepted()),
                () -> assertEquals(
                        FINISHED_AT,
                        response.finishedAt()
                ),
                () -> assertTrue(
                        response.acknowledges(
                                assignment(),
                                successRequest()
                        )
                ),
                () -> assertEquals(1, requestCount.get())
        );
    }

    @Test
    void shouldSubmitFailedExecutionResult()
            throws Exception {

        respond(
                200,
                "application/json",
                failureAcknowledgement(false).toString()
        );

        AgentCommandResultResponse response =
                client.submitCommandResult(
                        identity,
                        assignment(),
                        failureRequest()
                );

        assertAll(
                () -> assertTrue(response.isFailed()),
                () -> assertFalse(response.isSucceeded()),
                () -> assertTrue(response.isNewlyAccepted()),
                () -> assertEquals(1, requestCount.get())
        );
    }

    @Test
    void shouldAcceptSuccessfulReplay()
            throws Exception {

        respond(
                200,
                "application/json",
                successAcknowledgement(true).toString()
        );

        AgentCommandResultResponse response =
                submitSuccess();

        assertAll(
                () -> assertTrue(response.isSucceeded()),
                () -> assertTrue(response.idempotentReplay()),
                () -> assertFalse(response.isNewlyAccepted()),
                () -> assertEquals(
                        FINISHED_AT,
                        response.finishedAt()
                )
        );
    }

    @Test
    void shouldAcceptFailedReplay() throws Exception {

        respond(
                200,
                "application/json",
                failureAcknowledgement(true).toString()
        );

        AgentCommandResultResponse response =
                client.submitCommandResult(
                        identity,
                        assignment(),
                        failureRequest()
                );

        assertAll(
                () -> assertTrue(response.isFailed()),
                () -> assertTrue(response.idempotentReplay()),
                () -> assertFalse(response.isNewlyAccepted())
        );
    }

    // ========================================================
    // F. HTTP wire contract — 4 tests
    // ========================================================

    @Test
    void shouldUseExpectedHttpMethodAndEndpoint()
            throws Exception {

        submitSuccess();

        CapturedRequest captured =
                capturedRequest.get();

        assertNotNull(captured);

        assertAll(
                () -> assertEquals(
                        "POST",
                        captured.method()
                ),
                () -> assertEquals(
                        EXPECTED_PATH,
                        captured.path()
                ),
                () -> assertNull(captured.query())
        );
    }

    @Test
    void shouldSendExpectedAuthenticationAndJsonHeaders()
            throws Exception {

        submitSuccess();

        CapturedRequest captured =
                capturedRequest.get();

        assertAll(
                () -> assertEquals(
                        "Bearer " + CREDENTIAL,
                        captured.authorization()
                ),
                () -> assertEquals(
                        "application/json",
                        captured.contentType()
                ),
                () -> assertEquals(
                        "application/json",
                        captured.accept()
                )
        );
    }

    @Test
    void shouldSendExactlySevenSuccessfulRequestFields()
            throws Exception {

        submitSuccess();

        JsonNode root = capturedJson();

        Set<String> actualFields = new HashSet<>();

        root.fieldNames()
                .forEachRemaining(actualFields::add);

        Set<String> expectedFields = Set.of(
                "attemptId",
                "registrationEpoch",
                "leaseToken",
                "status",
                "result",
                "errorCode",
                "errorMessage"
        );

        assertAll(
                () -> assertTrue(root.isObject()),
                () -> assertEquals(7, root.size()),
                () -> assertEquals(
                        expectedFields,
                        actualFields
                ),
                () -> assertEquals(
                        ATTEMPT_ID.toString(),
                        root.get("attemptId").textValue()
                ),
                () -> assertTrue(
                        root.get("registrationEpoch")
                                .isIntegralNumber()
                ),
                () -> assertEquals(
                        1L,
                        root.get("registrationEpoch").longValue()
                ),
                () -> assertEquals(
                        LEASE_TOKEN,
                        root.get("leaseToken").textValue()
                ),
                () -> assertEquals(
                        "SUCCEEDED",
                        root.get("status").textValue()
                ),
                () -> assertEquals(
                        successRequest().result(),
                        root.get("result")
                ),
                () -> assertTrue(
                        root.get("errorCode").isNull()
                ),
                () -> assertTrue(
                        root.get("errorMessage").isNull()
                ),
                () -> assertFalse(root.has("credential")),
                () -> assertTrue(
                        CommandLimits.isValidResultRequestSize(
                                capturedRequest.get().body().length
                        )
                )
        );
    }

    @Test
    void shouldPreserveFailedRequestNullAndErrorFields()
            throws Exception {

        respond(
                200,
                "application/json",
                failureAcknowledgement(false).toString()
        );

        client.submitCommandResult(
                identity,
                assignment(),
                failureRequest()
        );

        JsonNode root = capturedJson();

        assertAll(
                () -> assertEquals(7, root.size()),
                () -> assertEquals(
                        "FAILED",
                        root.get("status").textValue()
                ),
                () -> assertTrue(
                        root.get("result").isNull()
                ),
                () -> assertEquals(
                        ERROR_CODE,
                        root.get("errorCode").textValue()
                ),
                () -> assertEquals(
                        ERROR_MESSAGE,
                        root.get("errorMessage").textValue()
                )
        );
    }

    // ========================================================
    // G. Local preparation rejection — 8 tests
    // ========================================================

    @Test
    void shouldRejectNullIdentityBeforeNetworkCall() {

        assertPreparationFailure(
                null,
                assignment(),
                successRequest()
        );
    }

    @Test
    void shouldRejectNullAssignmentBeforeNetworkCall() {

        assertPreparationFailure(
                identity,
                null,
                successRequest()
        );
    }

    @Test
    void shouldRejectNullRequestBeforeNetworkCall() {

        assertPreparationFailure(
                identity,
                assignment(),
                null
        );
    }

    @Test
    void shouldRejectDifferentControlPlaneIdentity() {

        AgentIdentity wrongIdentity =
                identityFor(
                        URI.create("http://127.0.0.1:1"),
                        NODE_ID,
                        1L
                );

        assertPreparationFailure(
                wrongIdentity,
                assignment(),
                successRequest()
        );
    }

    @Test
    void shouldRejectAssignmentForDifferentNode() {

        AgentIdentity wrongIdentity =
                identityFor(
                        baseUri,
                        OTHER_ID,
                        1L
                );

        assertPreparationFailure(
                wrongIdentity,
                assignment(),
                successRequest()
        );
    }

    @Test
    void shouldRejectAssignmentForDifferentEpoch() {

        AgentIdentity wrongIdentity =
                identityFor(
                        baseUri,
                        NODE_ID,
                        2L
                );

        assertPreparationFailure(
                wrongIdentity,
                assignment(),
                successRequest()
        );
    }

    @Test
    void shouldRejectDifferentSubmittedAttempt() {

        assertPreparationFailure(
                identity,
                assignment(),
                requestWithIdentity(
                        OTHER_ID,
                        1L,
                        LEASE_TOKEN
                )
        );
    }

    @Test
    void shouldRejectDifferentSubmittedEpoch() {

        assertPreparationFailure(
                identity,
                assignment(),
                requestWithIdentity(
                        ATTEMPT_ID,
                        2L,
                        LEASE_TOKEN
                )
        );
    }

    // ========================================================
    // H. HTTP failure classification — 19 tests
    // ========================================================

    static Stream<Arguments> failureStatuses() {

        return Stream.of(
                Arguments.of(
                        400,
                        CommandResultFailureReason.REQUEST_REJECTED
                ),
                Arguments.of(
                        401,
                        CommandResultFailureReason.AUTHENTICATION_FAILED
                ),
                Arguments.of(
                        403,
                        CommandResultFailureReason.ACCESS_DENIED
                ),
                Arguments.of(
                        408,
                        CommandResultFailureReason.REQUEST_TIMEOUT
                ),
                Arguments.of(
                        409,
                        CommandResultFailureReason.RESULT_CONFLICT
                ),
                Arguments.of(
                        413,
                        CommandResultFailureReason.REQUEST_TOO_LARGE
                ),
                Arguments.of(
                        415,
                        CommandResultFailureReason.UNSUPPORTED_MEDIA_TYPE
                ),
                Arguments.of(
                        429,
                        CommandResultFailureReason.RATE_LIMITED
                ),
                Arguments.of(
                        500,
                        CommandResultFailureReason.SERVER_ERROR
                ),
                Arguments.of(
                        502,
                        CommandResultFailureReason.SERVER_ERROR
                ),
                Arguments.of(
                        503,
                        CommandResultFailureReason.SERVER_ERROR
                ),
                Arguments.of(
                        504,
                        CommandResultFailureReason.SERVER_ERROR
                ),
                Arguments.of(
                        599,
                        CommandResultFailureReason.SERVER_ERROR
                ),
                Arguments.of(
                        201,
                        CommandResultFailureReason.UNEXPECTED_HTTP_STATUS
                ),
                Arguments.of(
                        202,
                        CommandResultFailureReason.UNEXPECTED_HTTP_STATUS
                ),
                Arguments.of(
                        204,
                        CommandResultFailureReason.UNEXPECTED_HTTP_STATUS
                ),
                Arguments.of(
                        302,
                        CommandResultFailureReason.UNEXPECTED_HTTP_STATUS
                ),
                Arguments.of(
                        404,
                        CommandResultFailureReason.UNEXPECTED_HTTP_STATUS
                ),
                Arguments.of(
                        422,
                        CommandResultFailureReason.UNEXPECTED_HTTP_STATUS
                )
        );
    }

    @ParameterizedTest(name = "HTTP {0} -> {1}")
    @MethodSource("failureStatuses")
    void shouldClassifyHttpFailure(
            int status,
            CommandResultFailureReason reason
    ) {

        respond(
                status,
                "application/json",
                "{\"error\":\"test failure\"}"
        );

        assertFailure(reason, status);

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // I. Supported content types — 4 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "application/json",
            "Application/JSON",
            "application/json; charset=utf-8",
            "application/json; charset=UTF-8"
    })
    void shouldAcceptSupportedJsonContentType(
            String contentType
    ) throws Exception {

        respond(
                200,
                contentType,
                successAcknowledgement(false).toString()
        );

        assertTrue(submitSuccess().isSucceeded());

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // J. Unsupported content types — 6 tests
    // ========================================================

    static Stream<String> unsupportedContentTypes() {

        return Stream.of(
                null,
                "text/plain",
                "text/html",
                "application/xml",
                "application/problem+json",
                "application/json; charset=iso-8859-1"
        );
    }

    @ParameterizedTest
    @MethodSource("unsupportedContentTypes")
    void shouldRejectUnsupportedContentType(
            String contentType
    ) {

        respond(
                200,
                contentType,
                successAcknowledgement(false).toString()
        );

        assertFailure(
                CommandResultFailureReason.INVALID_CONTENT_TYPE,
                200
        );

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // K. Invalid response bodies — 5 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "null",
            "{}",
            "{invalid-json"
    })
    void shouldRejectInvalidAcknowledgementBody(
            String body
    ) {

        respond(
                200,
                "application/json",
                body
        );

        assertFailure(
                CommandResultFailureReason.INVALID_RESPONSE,
                200
        );

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // L. Acknowledgement mismatches — 9 tests
    // ========================================================

    static Stream<Arguments> mismatchedAcknowledgements() {

        return Stream.of(
                Arguments.of(
                        "commandId",
                        OTHER_ID.toString()
                ),
                Arguments.of(
                        "attemptId",
                        OTHER_ID.toString()
                ),
                Arguments.of(
                        "nodeId",
                        OTHER_ID.toString()
                ),
                Arguments.of(
                        "registrationEpoch",
                        2
                ),
                Arguments.of(
                        "attemptNumber",
                        2
                ),
                Arguments.of(
                        "finishedAt",
                        CLAIMED_AT.minusNanos(1000).toString()
                ),
                Arguments.of(
                        "finishedAt",
                        LEASE_EXPIRES_AT.toString()
                ),
                Arguments.of(
                        "finishedAt",
                        COMMAND_EXPIRES_AT.toString()
                )
        );
    }

    @ParameterizedTest
    @MethodSource("mismatchedAcknowledgements")
    void shouldRejectMismatchedAcknowledgement(
            String field,
            Object value
    ) {

        ObjectNode response =
                successAcknowledgement(false);

        response.set(
                field,
                MAPPER.valueToTree(value)
        );

        respond(
                200,
                "application/json",
                response.toString()
        );

        assertFailure(
                CommandResultFailureReason
                        .ACKNOWLEDGEMENT_MISMATCH,
                200
        );

        assertEquals(1, requestCount.get());
    }

    @Test
    void shouldRejectDifferentAcknowledgedOutcome() {

        respond(
                200,
                "application/json",
                failureAcknowledgement(false).toString()
        );

        assertFailure(
                CommandResultFailureReason
                        .ACKNOWLEDGEMENT_MISMATCH,
                200
        );
    }

    // ========================================================
    // M. Explicit resubmission and recovery — 3 tests
    // ========================================================

    @Test
    void shouldSupportExplicitResultResubmission()
            throws Exception {

        AgentCommandResultResponse first =
                submitSuccess();

        byte[] firstBody =
                capturedRequest.get().body().clone();

        respond(
                200,
                "application/json",
                successAcknowledgement(true).toString()
        );

        AgentCommandResultResponse second =
                submitSuccess();

        byte[] secondBody =
                capturedRequest.get().body();

        assertAll(
                () -> assertTrue(first.isNewlyAccepted()),
                () -> assertTrue(second.idempotentReplay()),
                () -> assertEquals(
                        first.finishedAt(),
                        second.finishedAt()
                ),
                () -> assertArrayEquals(
                        firstBody,
                        secondBody
                ),
                () -> assertEquals(2, requestCount.get())
        );
    }

    @Test
    void shouldRemainUsableAfterInvalidAcknowledgement()
            throws Exception {

        respond(
                200,
                "application/json",
                "{}"
        );

        assertFailure(
                CommandResultFailureReason.INVALID_RESPONSE,
                200
        );

        respond(
                200,
                "application/json",
                successAcknowledgement(true).toString()
        );

        assertTrue(
                submitSuccess().idempotentReplay()
        );

        assertEquals(2, requestCount.get());
    }

    @Test
    void shouldNotAutomaticallyRetryServerFailure() {

        respond(
                503,
                "application/json",
                "{\"error\":\"unavailable\"}"
        );

        assertFailure(
                CommandResultFailureReason.SERVER_ERROR,
                503
        );

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // N. Diagnostic redaction — 2 tests
    // ========================================================

    @Test
    void shouldNotExposeSensitiveHttpErrorBody() {

        String marker = "PRIVATE_HTTP_ERROR_MARKER";

        respond(
                500,
                "application/json",
                "{\"error\":\""
                        + marker
                        + " "
                        + LEASE_TOKEN
                        + "\"}"
        );

        CommandResultException exception =
                assertFailure(
                        CommandResultFailureReason.SERVER_ERROR,
                        500
                );

        assertAll(
                () -> assertFalse(
                        exception.toString().contains(marker)
                ),
                () -> assertFalse(
                        exception.toString().contains(LEASE_TOKEN)
                ),
                () -> assertFalse(
                        exception.toString().contains(CREDENTIAL)
                ),
                () -> assertNull(exception.getCause())
        );
    }

    @Test
    void shouldRedactPreparationFailureDiagnostics() {

        CommandResultException exception =
                assertThrows(
                        CommandResultException.class,
                        () -> client.submitCommandResult(
                                identity,
                                assignment(),
                                requestWithIdentity(
                                        ATTEMPT_ID,
                                        1L,
                                        OTHER_TOKEN
                                )
                        )
                );

        assertAll(
                () -> assertSame(
                        CommandResultFailureReason
                                .REQUEST_PREPARATION_FAILED,
                        exception.reason()
                ),
                () -> assertFalse(
                        exception.toString().contains(OTHER_TOKEN)
                ),
                () -> assertFalse(
                        exception.toString().contains(LEASE_TOKEN)
                ),
                () -> assertFalse(
                        exception.toString().contains(CREDENTIAL)
                ),
                () -> assertNull(exception.getCause()),
                () -> assertEquals(0, requestCount.get())
        );
    }
}