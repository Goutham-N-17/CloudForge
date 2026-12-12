package com.cloudforge.agent.client;

import com.cloudforge.agent.command.CommandResultException;
import com.cloudforge.agent.command.CommandResultFailureReason;

import com.cloudforge.agent.command.execution.CommandDispatcher;
import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.command.execution.CommandPayloadValidator;
import com.cloudforge.agent.command.execution.executor.NoOpCommandExecutor;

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
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class CommandResultContractIntegrationTest {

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

    private static final UUID WRONG_ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440099"
            );

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

    private static final Instant FINISHED_AT =
            CLAIMED_AT.plusSeconds(5);

    private static final String EXPECTED_PATH =
            "/api/v1/agents/"
                    + NODE_ID
                    + "/commands/"
                    + COMMAND_ID
                    + "/result";

    private static final Set<String> REQUEST_FIELDS =
            Set.of(
                    "attemptId",
                    "registrationEpoch",
                    "leaseToken",
                    "status",
                    "result",
                    "errorCode",
                    "errorMessage"
            );

    private HttpServer server;

    private ControlPlaneClient client;

    private AgentIdentity identity;

    private CommandDispatcher dispatcher;

    private final AtomicInteger executionCount =
            new AtomicInteger();

    private final AtomicInteger requestCount =
            new AtomicInteger();

    private final AtomicReference<CapturedRequest>
            capturedRequest = new AtomicReference<>();

    private final AtomicReference<StubResponse>
            stubResponse = new AtomicReference<>();

    private record CapturedRequest(
            String method,
            String path,
            String authorization,
            String contentType,
            String accept,
            byte[] body
    ) {}

    private record StubResponse(
            int status,
            String body
    ) {}

    // ========================================================
    // B. Test environment
    // ========================================================

    @BeforeEach
    void setUp() throws Exception {

        dispatcher = new CommandDispatcher(
                List.of(
                        new NoOpCommandExecutor(
                                new CommandPayloadValidator()
                        )
                )
        );

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.createContext(
                "/",
                this::handleRequest
        );

        configureAcknowledgement(
                CommandAttemptStatus.SUCCEEDED,
                false
        );

        server.start();

        URI baseUri = URI.create(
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

        client = new ControlPlaneClient(
                new AgentConfig(
                        baseUri,
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5)
                ),
                AgentJson.createMapper()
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

            capturedRequest.set(
                    new CapturedRequest(
                            exchange.getRequestMethod(),

                            exchange.getRequestURI()
                                    .getPath(),

                            exchange.getRequestHeaders()
                                    .getFirst("Authorization"),

                            exchange.getRequestHeaders()
                                    .getFirst("Content-Type"),

                            exchange.getRequestHeaders()
                                    .getFirst("Accept"),

                            exchange.getRequestBody()
                                    .readAllBytes()
                    )
            );

            StubResponse configured =
                    stubResponse.get();

            byte[] responseBytes =
                    configured.body().getBytes(
                            StandardCharsets.UTF_8
                    );

            exchange.getResponseHeaders().set(
                    "Content-Type",
                    "application/json"
            );

            exchange.sendResponseHeaders(
                    configured.status(),
                    responseBytes.length
            );

            exchange.getResponseBody()
                    .write(responseBytes);

        } finally {

            exchange.close();
        }
    }

    // ========================================================
    // C. Command assignment and execution
    // ========================================================

    private static AgentCommandAssignment assignment(
            JsonNode payload
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                CommandLimits.PAYLOAD_VERSION_1,
                payload,
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                CLAIMED_AT.plusSeconds(30),
                CLAIMED_AT.plusSeconds(300)
        );
    }

    private CommandExecutionOutcome execute(
            AgentCommandAssignment assignment
    ) throws InterruptedException {

        executionCount.incrementAndGet();

        return dispatcher.dispatch(assignment);
    }

    private AgentCommandResultResponse submit(
            AgentCommandAssignment assignment,
            AgentCommandResultRequest request
    ) throws Exception {

        return client.submitCommandResult(
                identity,
                assignment,
                request
        );
    }

    // ========================================================
    // D. Control Plane response fixtures
    // ========================================================

    private static ObjectNode acknowledgement(
            CommandAttemptStatus status,
            boolean replay
    ) {

        ObjectNode root = MAPPER.createObjectNode();

        root.put("commandId", COMMAND_ID.toString());

        root.put("attemptId", ATTEMPT_ID.toString());

        root.put("nodeId", NODE_ID.toString());

        root.put("registrationEpoch", 1L);

        root.put("commandStatus", status.name());

        root.put("attemptStatus", status.name());

        root.put("attemptNumber", 1);

        root.put(
                "finishedAt",
                FINISHED_AT.toString()
        );

        root.put("idempotentReplay", replay);

        return root;
    }

    private void configureAcknowledgement(
            CommandAttemptStatus status,
            boolean replay
    ) {

        stubResponse.set(
                new StubResponse(
                        200,
                        acknowledgement(
                                status,
                                replay
                        ).toString()
                )
        );
    }

    // ========================================================
    // E. Wire contract verification
    // ========================================================

    private void assertCapturedWireContract(
            AgentCommandResultRequest expected
    ) throws Exception {

        CapturedRequest captured =
                capturedRequest.get();

        assertNotNull(captured);

        JsonNode root =
                MAPPER.readTree(captured.body());

        Set<String> actualFields =
                new HashSet<>();

        root.fieldNames()
                .forEachRemaining(actualFields::add);

        assertAll(

                () -> assertEquals(
                        "POST",
                        captured.method()
                ),

                () -> assertEquals(
                        EXPECTED_PATH,
                        captured.path()
                ),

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
                ),

                () -> assertTrue(
                        root.isObject()
                ),

                () -> assertEquals(
                        REQUEST_FIELDS,
                        actualFields
                ),

                () -> assertEquals(
                        expected.attemptId().toString(),
                        root.get("attemptId").textValue()
                ),

                () -> assertTrue(
                        root.get("registrationEpoch")
                                .isIntegralNumber()
                ),

                () -> assertEquals(
                        expected.registrationEpoch(),
                        root.get("registrationEpoch")
                                .longValue()
                ),

                () -> assertEquals(
                        expected.leaseToken(),
                        root.get("leaseToken").textValue()
                ),

                () -> assertEquals(
                        expected.status().name(),
                        root.get("status").textValue()
                ),

                () -> assertEquals(
                        expected.result() == null
                                ? MAPPER.nullNode()
                                : expected.result(),
                        root.get("result")
                ),

                () -> assertEquals(
                        MAPPER.valueToTree(
                                expected.errorCode()
                        ),
                        root.get("errorCode")
                ),

                () -> assertEquals(
                        MAPPER.valueToTree(
                                expected.errorMessage()
                        ),
                        root.get("errorMessage")
                ),

                () -> assertFalse(
                        root.has("credential")
                ),

                () -> assertTrue(
                        CommandLimits.isValidResultRequestSize(
                                captured.body().length
                        )
                )
        );
    }

    // ========================================================
    // F. Successful execution and reporting — 3 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"message\":\"Hello CloudForge\"}",
            "{\"message\":\"CloudForge execution test\"}"
    })
    void shouldExecuteAndReportSuccessfulNoOp(
            String payloadJson
    ) throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.readTree(payloadJson)
                );

        CommandExecutionOutcome outcome =
                execute(assignment);

        assertAll(
                () -> assertTrue(
                        outcome.isSucceeded()
                ),
                () -> assertEquals(
                        MAPPER.createObjectNode()
                                .put("acknowledged", true),
                        outcome.result()
                ),
                () -> assertNull(
                        outcome.errorCode()
                ),
                () -> assertNull(
                        outcome.errorMessage()
                )
        );

        AgentCommandResultRequest request =
                AgentCommandResultRequest.from(
                        assignment,
                        outcome
                );

        AgentCommandResultResponse response =
                submit(
                        assignment,
                        request
                );

        assertCapturedWireContract(request);

        assertAll(
                () -> assertTrue(
                        response.isSucceeded()
                ),
                () -> assertTrue(
                        response.isNewlyAccepted()
                ),
                () -> assertTrue(
                        response.acknowledges(
                                assignment,
                                request
                        )
                ),
                () -> assertEquals(
                        1,
                        executionCount.get()
                ),
                () -> assertEquals(
                        1,
                        requestCount.get()
                )
        );
    }

    // ========================================================
    // G. Invalid execution and failure reporting — 4 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"message\":\"\"}",
            "{\"message\":\"   \"}",
            "{\"message\":123}",
            "{\"message\":true}"
    })
    void shouldExecuteAndReportInvalidPayloadFailure(
            String payloadJson
    ) throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.readTree(payloadJson)
                );

        CommandExecutionOutcome outcome =
                execute(assignment);

        assertAll(
                () -> assertTrue(
                        outcome.isFailed()
                ),
                () -> assertEquals(
                        "INVALID_PAYLOAD",
                        outcome.errorCode()
                ),
                () -> assertEquals(
                        "Command payload rejected",
                        outcome.errorMessage()
                ),
                () -> assertNull(
                        outcome.result()
                )
        );

        AgentCommandResultRequest request =
                AgentCommandResultRequest.from(
                        assignment,
                        outcome
                );

        configureAcknowledgement(
                CommandAttemptStatus.FAILED,
                false
        );

        AgentCommandResultResponse response =
                submit(
                        assignment,
                        request
                );

        assertCapturedWireContract(request);

        assertAll(
                () -> assertTrue(
                        response.isFailed()
                ),
                () -> assertTrue(
                        response.isNewlyAccepted()
                ),
                () -> assertTrue(
                        response.acknowledges(
                                assignment,
                                request
                        )
                ),
                () -> assertEquals(
                        1,
                        executionCount.get()
                ),
                () -> assertEquals(
                        1,
                        requestCount.get()
                )
        );
    }

    // ========================================================
    // H. Explicit replay without re-execution — 1 test
    // ========================================================

    @Test
    void shouldResubmitSameResultWithoutExecutingAgain()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                );

        CommandExecutionOutcome outcome =
                execute(assignment);

        AgentCommandResultRequest request =
                AgentCommandResultRequest.from(
                        assignment,
                        outcome
                );

        AgentCommandResultResponse first =
                submit(
                        assignment,
                        request
                );

        byte[] originalRequest =
                capturedRequest.get().body().clone();

        configureAcknowledgement(
                CommandAttemptStatus.SUCCEEDED,
                true
        );

        AgentCommandResultResponse replay =
                submit(
                        assignment,
                        request
                );

        assertCapturedWireContract(request);

        assertAll(
                () -> assertTrue(
                        first.isNewlyAccepted()
                ),
                () -> assertTrue(
                        replay.idempotentReplay()
                ),
                () -> assertFalse(
                        replay.isNewlyAccepted()
                ),
                () -> assertEquals(
                        first.finishedAt(),
                        replay.finishedAt()
                ),
                () -> assertArrayEquals(
                        originalRequest,
                        capturedRequest.get().body()
                ),
                () -> assertEquals(
                        1,
                        executionCount.get()
                ),
                () -> assertEquals(
                        2,
                        requestCount.get()
                )
        );
    }

    // ========================================================
    // I. Incorrect acknowledgement rejection — 1 test
    // ========================================================

    @Test
    void shouldRejectAcknowledgementForAnotherAttempt()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                );

        CommandExecutionOutcome outcome =
                execute(assignment);

        AgentCommandResultRequest request =
                AgentCommandResultRequest.from(
                        assignment,
                        outcome
                );

        ObjectNode incorrectAcknowledgement =
                acknowledgement(
                        CommandAttemptStatus.SUCCEEDED,
                        false
                );

        incorrectAcknowledgement.put(
                "attemptId",
                WRONG_ATTEMPT_ID.toString()
        );

        stubResponse.set(
                new StubResponse(
                        200,
                        incorrectAcknowledgement.toString()
                )
        );

        CommandResultException exception =
                assertThrows(
                        CommandResultException.class,
                        () -> submit(
                                assignment,
                                request
                        )
                );

        assertCapturedWireContract(request);

        assertAll(
                () -> assertTrue(
                        outcome.isSucceeded()
                ),
                () -> assertSame(
                        CommandResultFailureReason
                                .ACKNOWLEDGEMENT_MISMATCH,
                        exception.reason()
                ),
                () -> assertTrue(
                        exception
                                .isSubmissionOutcomeUncertain()
                ),
                () -> assertEquals(
                        200,
                        exception.httpStatus().orElseThrow()
                ),
                () -> assertEquals(
                        1,
                        executionCount.get()
                ),
                () -> assertEquals(
                        1,
                        requestCount.get()
                )
        );
    }

    // ========================================================
    // J. Execution success and reporting failure — 1 test
    // ========================================================

    @Test
    void shouldPreserveExecutionOutcomeWhenReportingFails()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                );

        CommandExecutionOutcome outcome =
                execute(assignment);

        AgentCommandResultRequest request =
                AgentCommandResultRequest.from(
                        assignment,
                        outcome
                );

        stubResponse.set(
                new StubResponse(
                        503,
                        "{\"error\":\"Service unavailable\"}"
                )
        );

        CommandResultException exception =
                assertThrows(
                        CommandResultException.class,
                        () -> submit(
                                assignment,
                                request
                        )
                );

        assertCapturedWireContract(request);

        assertAll(
                () -> assertTrue(
                        outcome.isSucceeded()
                ),
                () -> assertTrue(
                        request.isSucceeded()
                ),
                () -> assertEquals(
                        outcome.result(),
                        request.result()
                ),
                () -> assertSame(
                        CommandResultFailureReason.SERVER_ERROR,
                        exception.reason()
                ),
                () -> assertTrue(
                        exception
                                .isSubmissionOutcomeUncertain()
                ),
                () -> assertEquals(
                        503,
                        exception.httpStatus().orElseThrow()
                ),
                () -> assertEquals(
                        1,
                        executionCount.get()
                ),
                () -> assertEquals(
                        1,
                        requestCount.get()
                )
        );
    }
}