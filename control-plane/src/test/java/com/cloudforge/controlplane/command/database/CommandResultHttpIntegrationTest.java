package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandStatus;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import java.nio.charset.StandardCharsets;

import java.time.Duration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment =
                SpringBootTest.WebEnvironment.RANDOM_PORT
)
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
class CommandResultHttpIntegrationTest
        extends CommandResultDatabaseTestSupport {

    // ========================================================
    // A. HTTP configuration
    // ========================================================

    @LocalServerPort
    private int serverPort;

    private static final Duration CONNECT_TIMEOUT =
            Duration.ofSeconds(5);

    private static final Duration REQUEST_TIMEOUT =
            Duration.ofSeconds(30);


    private static final Set<String> RESPONSE_FIELDS =
            Set.of(
                    "commandId",
                    "attemptId",
                    "nodeId",
                    "registrationEpoch",
                    "commandStatus",
                    "attemptStatus",
                    "attemptNumber",
                    "finishedAt",
                    "idempotentReplay"
            );

    private final HttpClient httpClient =
            HttpClient.newBuilder()

                    .connectTimeout(CONNECT_TIMEOUT)

                    .followRedirects(
                            HttpClient.Redirect.NEVER
                    )

                    .version(
                            HttpClient.Version.HTTP_1_1
                    )

                    .build();

    // ========================================================
    // B. Request construction
    // ========================================================

    private CommandResultRequest outcomeRequest(
            ClaimedFixture fixture,
            boolean successful
    ) {

        return successful

                ? successRequest(fixture)

                : failedRequest(fixture);
    }

    private ObjectNode requestBody(
            CommandResultRequest request
    ) {

        ObjectNode body =
                objectMapper.createObjectNode();

        body.put(
                "attemptId",
                request.attemptId().toString()
        );

        body.put(
                "registrationEpoch",
                request.registrationEpoch()
        );

        body.put(
                "leaseToken",
                request.leaseToken()
        );

        body.put(
                "status",
                request.status().name()
        );

        if (request.result() == null) {

            body.putNull("result");

        } else {

            body.set(
                    "result",
                    request.result()
            );
        }

        body.put(
                "errorCode",
                request.errorCode()
        );

        body.put(
                "errorMessage",
                request.errorMessage()
        );

        return body;
    }

    private byte[] bytes(String value) {

        return value.getBytes(
                StandardCharsets.UTF_8
        );
    }

    private URI endpoint(
            UUID nodeId,
            UUID commandId
    ) {

        return URI.create(

                "http://127.0.0.1:"
                        + serverPort

                        + "/api/v1/agents/"
                        + nodeId

                        + "/commands/"
                        + commandId

                        + "/result"
        );
    }

    // ========================================================
    // C. Actual HTTP submission
    // ========================================================

    private HttpResponse<String> submit(
            UUID nodeId,
            UUID commandId,
            String credential,
            byte[] body,
            String contentType,
            String accept
    ) throws Exception {

        HttpRequest.Builder builder =
                HttpRequest.newBuilder()

                        .uri(
                                endpoint(
                                        nodeId,
                                        commandId
                                )
                        )

                        .timeout(REQUEST_TIMEOUT)

                        .header(
                                "Content-Type",
                                contentType
                        )

                        .header(
                                "Accept",
                                accept
                        );

        if (credential != null) {

            builder.header(
                    "Authorization",
                    "Bearer " + credential
            );
        }

        HttpRequest request =
                builder.POST(
                        HttpRequest.BodyPublishers
                                .ofByteArray(body)
                ).build();

        return httpClient.send(

                request,

                HttpResponse.BodyHandlers.ofString(
                        StandardCharsets.UTF_8
                )
        );
    }

    private HttpResponse<String> submit(
            ClaimedFixture fixture,
            ObjectNode body
    ) throws Exception {

        return submit(
                fixture.node().nodeId(),
                fixture.commandId(),
                fixture.node().rawCredential(),
                bytes(body.toString()),
                "application/json",
                "application/json"
        );
    }

    private HttpResponse<String> submit(
            ClaimedFixture fixture,
            CommandResultRequest request
    ) throws Exception {

        return submit(
                fixture,
                requestBody(request)
        );
    }

    // ========================================================
    // D. HTTP response assertions
    // ========================================================

    private void assertNoStore(
            HttpResponse<String> response
    ) {

        assertEquals(
                "no-store",

                response.headers()
                        .firstValue("Cache-Control")
                        .orElseThrow()
        );
    }

    private JsonNode assertAcknowledgement(
            HttpResponse<String> response,
            ClaimedFixture fixture,
            boolean successful,
            boolean replay
    ) throws Exception {

        assertEquals(
                200,
                response.statusCode()
        );

        assertNoStore(response);

        assertTrue(
                response.headers()
                        .firstValue("Content-Type")
                        .orElseThrow()
                        .startsWith("application/json")
        );

        JsonNode json =
                objectMapper.readTree(
                        response.body()
                );

        assertAll(
                () -> assertEquals(
                        fixture.commandId().toString(),
                        json.get("commandId").asText()
                ),

                () -> assertEquals(
                        fixture.attemptId().toString(),
                        json.get("attemptId").asText()
                ),

                () -> assertEquals(
                        fixture.node().nodeId().toString(),
                        json.get("nodeId").asText()
                ),

                () -> assertEquals(
                        fixture.node().registrationEpoch(),
                        json.get("registrationEpoch").longValue()
                ),

                () -> assertEquals(
                        successful ? "SUCCEEDED" : "FAILED",
                        json.get("commandStatus").asText()
                ),

                () -> assertEquals(
                        successful ? "SUCCEEDED" : "FAILED",
                        json.get("attemptStatus").asText()
                ),

                () -> assertEquals(
                        fixture.attemptNumber(),
                        json.get("attemptNumber").intValue()
                ),

                () -> assertTrue(
                        json.get("idempotentReplay").isBoolean()
                ),

                () -> assertEquals(
                        replay,
                        json.get("idempotentReplay").booleanValue()
                )
        );

        assertTrue(
                json.get("finishedAt").isTextual()
        );

        assertFalse(
                response.body()
                        .contains(fixture.leaseToken())
        );

        assertFalse(
                response.body()
                        .contains(
                                fixture.node().rawCredential()
                        )
        );

        return json;
    }

    private JsonNode assertError(
            HttpResponse<String> response,
            int expectedStatus,
            String expectedCode
    ) throws Exception {

        assertEquals(
                expectedStatus,
                response.statusCode()
        );

        assertNoStore(response);

        JsonNode body =
                objectMapper.readTree(
                        response.body()
                );

        assertEquals(
                expectedStatus,
                body.get("status").intValue()
        );

        assertEquals(
                expectedCode,
                body.get("code").asText()
        );

        return body;
    }

    private void assertAuthenticationFailure(
            HttpResponse<String> response
    ) throws Exception {

        assertError(
                response,
                401,
                "AUTHENTICATION_FAILED"
        );

        assertEquals(
                "Bearer",

                response.headers()
                        .firstValue("WWW-Authenticate")
                        .orElseThrow()
        );
    }

    // ========================================================
    // E. Database assertions
    // ========================================================

    private void assertPersistedOutcome(
            ClaimedFixture fixture,
            CommandResultRequest request
    ) {

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        boolean successful =
                request.isSucceeded();

        assertAll(
                () -> assertEquals(
                        successful
                                ? CommandStatus.SUCCEEDED
                                : CommandStatus.FAILED,
                        command.getStatus()
                ),

                () -> assertEquals(
                        request.status(),
                        attempt.getStatus()
                ),

                () -> assertNotNull(
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        command.getCompletedAt(),
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        request.result(),
                        attempt.getResult()
                ),

                () -> assertEquals(
                        request.errorCode(),
                        attempt.getErrorCode()
                ),

                () -> assertEquals(
                        request.errorMessage(),
                        attempt.getErrorMessage()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())
                )
        );
    }

    private void assertUnchanged(
            ClaimedFixture fixture,
            Command originalCommand,
            CommandAttempt originalAttempt
    ) {

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        originalCommand.getStatus(),
                        command.getStatus()
                ),

                () -> assertEquals(
                        originalAttempt.getStatus(),
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        originalCommand.getVersion(),
                        command.getVersion()
                ),

                () -> assertEquals(
                        originalAttempt.getVersion(),
                        attempt.getVersion()
                ),

                () -> assertEquals(
                        originalCommand.getCompletedAt(),
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getFinishedAt(),
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        originalCommand.getUpdatedAt(),
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getUpdatedAt(),
                        attempt.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getResult(),
                        attempt.getResult()
                ),

                () -> assertEquals(
                        originalAttempt.getErrorCode(),
                        attempt.getErrorCode()
                ),

                () -> assertEquals(
                        originalAttempt.getErrorMessage(),
                        attempt.getErrorMessage()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())
                )
        );
    }

    @FunctionalInterface
    private interface HttpOperation {

        HttpResponse<String> execute()
                throws Exception;
    }

    private void assertRejectedWithoutMutation(
            ClaimedFixture fixture,
            int expectedStatus,
            String expectedCode,
            HttpOperation operation
    ) throws Exception {

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        HttpResponse<String> response =
                operation.execute();

        JsonNode error =
                assertError(
                        response,
                        expectedStatus,
                        expectedCode
                );

        assertFalse(
                response.body()
                        .contains(fixture.leaseToken())
        );

        assertFalse(
                response.body()
                        .contains(
                                fixture.node().rawCredential()
                        )
        );

        if (error.has("path")) {

            assertFalse(
                    error.get("path").asText()
                            .contains(
                                    fixture.commandId().toString()
                            )
            );
        }

        assertUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    // ========================================================
    // F. HTTP result persistence — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldPersistResultThroughActualHttpEndpoint(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        long commandVersion =
                loadCommand(fixture.commandId())
                        .getVersion();

        long attemptVersion =
                loadAttempt(fixture.attemptId())
                        .getVersion();

        clock.advance(Duration.ofSeconds(5));

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        HttpResponse<String> response =
                submit(fixture, request);

        assertAcknowledgement(
                response,
                fixture,
                successful,
                false
        );

        assertPersistedOutcome(
                fixture,
                request
        );

        assertEquals(
                commandVersion + 1,

                loadCommand(fixture.commandId())
                        .getVersion()
        );

        assertEquals(
                attemptVersion + 1,

                loadAttempt(fixture.attemptId())
                        .getVersion()
        );
    }

    // ========================================================
    // G. Exact response contract — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnExactAcknowledgementFields(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.advance(Duration.ofSeconds(5));

        JsonNode json =
                assertAcknowledgement(
                        submit(
                                fixture,
                                outcomeRequest(
                                        fixture,
                                        successful
                                )
                        ),

                        fixture,
                        successful,
                        false
                );

        Set<String> actualFields =
                new HashSet<>();

        json.fieldNames()
                .forEachRemaining(actualFields::add);

        assertEquals(
                RESPONSE_FIELDS,
                actualFields
        );

        assertEquals(
                now(),

                java.time.Instant.parse(
                        json.get("finishedAt").asText()
                )
        );
    }

    // ========================================================
    // H. Durable HTTP replay — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReplayIdenticalResultWithoutMutation(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.advance(Duration.ofSeconds(5));

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        JsonNode first =
                assertAcknowledgement(
                        submit(fixture, request),
                        fixture,
                        successful,
                        false
                );

        Command committedCommand =
                loadCommand(fixture.commandId());

        CommandAttempt committedAttempt =
                loadAttempt(fixture.attemptId());

        clock.advance(Duration.ofSeconds(2));

        JsonNode replay =
                assertAcknowledgement(
                        submit(fixture, request),
                        fixture,
                        successful,
                        true
                );

        ObjectNode expected =
                (ObjectNode) first.deepCopy();

        expected.put("idempotentReplay", true);

        assertEquals(expected, replay);

        assertUnchanged(
                fixture,
                committedCommand,
                committedAttempt
        );
    }

    // ========================================================
    // I. Replay after expiration — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReplayCommittedResultAfterExpiration(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.advance(Duration.ofSeconds(5));

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        JsonNode first =
                assertAcknowledgement(
                        submit(fixture, request),
                        fixture,
                        successful,
                        false
                );

        Command committedCommand =
                loadCommand(fixture.commandId());

        CommandAttempt committedAttempt =
                loadAttempt(fixture.attemptId());

        clock.setTime(
                fixture.commandExpiresAt()
                        .plusSeconds(1)
        );

        JsonNode replay =
                assertAcknowledgement(
                        submit(fixture, request),
                        fixture,
                        successful,
                        true
                );

        assertEquals(
                first.get("finishedAt"),
                replay.get("finishedAt")
        );

        assertUnchanged(
                fixture,
                committedCommand,
                committedAttempt
        );
    }

    // ========================================================
    // J. Conflicting terminal results — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectConflictingCommittedResult(
            boolean firstSuccessful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.advance(Duration.ofSeconds(5));

        CommandResultRequest original =
                outcomeRequest(
                        fixture,
                        firstSuccessful
                );

        assertAcknowledgement(
                submit(fixture, original),
                fixture,
                firstSuccessful,
                false
        );

        assertRejectedWithoutMutation(
                fixture,
                409,
                "RESULT_MISMATCH",

                () -> submit(
                        fixture,

                        outcomeRequest(
                                fixture,
                                !firstSuccessful
                        )
                )
        );
    }

    // ========================================================
    // K. Authentication failures — 3 tests
    // ========================================================

    @Test
    void shouldRejectMissingCredential()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        HttpResponse<String> response =
                submit(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        null,

                        bytes(
                                requestBody(
                                        successRequest(fixture)
                                ).toString()
                        ),

                        "application/json",
                        "application/json"
                );

        assertAuthenticationFailure(response);

        assertUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    @Test
    void shouldRejectMalformedCredential()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        assertRejectedWithoutMutation(
                fixture,
                401,
                "AUTHENTICATION_FAILED",

                () -> submit(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        "invalid-credential",

                        bytes(
                                requestBody(
                                        successRequest(fixture)
                                ).toString()
                        ),

                        "application/json",
                        "application/json"
                )
        );
    }

    @Test
    void shouldRejectUnknownCanonicalCredential()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        String unknownCredential =
                "A".repeat(43);

        assertNotEquals(
                unknownCredential,
                fixture.node().rawCredential()
        );

        assertRejectedWithoutMutation(
                fixture,
                401,
                "AUTHENTICATION_FAILED",

                () -> submit(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        unknownCredential,

                        bytes(
                                requestBody(
                                        successRequest(fixture)
                                ).toString()
                        ),

                        "application/json",
                        "application/json"
                )
        );
    }

    // ========================================================
    // L. Resource authorization — 4 tests
    // ========================================================

    @Test
    void shouldRejectForeignNodeCredential()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        NodeFixture otherNode =
                createNode(true);

        assertRejectedWithoutMutation(
                fixture,
                403,
                "ACCESS_DENIED",

                () -> submit(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        otherNode.rawCredential(),

                        bytes(
                                requestBody(
                                        successRequest(fixture)
                                ).toString()
                        ),

                        "application/json",
                        "application/json"
                )
        );
    }

    @Test
    void shouldRejectForeignCommandOwnership()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        NodeFixture otherNode =
                createNode(true);

        ObjectNode body =
                requestBody(successRequest(fixture));

        body.put(
                "registrationEpoch",
                otherNode.registrationEpoch()
        );

        assertRejectedWithoutMutation(
                fixture,
                403,
                "ACCESS_DENIED",

                () -> submit(
                        otherNode.nodeId(),
                        fixture.commandId(),
                        otherNode.rawCredential(),
                        bytes(body.toString()),
                        "application/json",
                        "application/json"
                )
        );
    }

    @Test
    void shouldRejectUnknownAttempt()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        ObjectNode body =
                requestBody(successRequest(fixture));

        body.put(
                "attemptId",
                UUID.randomUUID().toString()
        );

        assertRejectedWithoutMutation(
                fixture,
                403,
                "ACCESS_DENIED",

                () -> submit(fixture, body)
        );
    }

    @Test
    void shouldRejectWrongExecutionLeaseToken()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        ObjectNode body =
                requestBody(successRequest(fixture));

        String wrongToken =
                "A".repeat(43);

        assertNotEquals(
                wrongToken,
                fixture.leaseToken()
        );

        body.put("leaseToken", wrongToken);

        assertRejectedWithoutMutation(
                fixture,
                403,
                "ACCESS_DENIED",

                () -> submit(fixture, body)
        );
    }

    // ========================================================
    // M. Registration epoch — 1 test
    // ========================================================

    @Test
    void shouldRejectRegistrationEpochMismatch()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        ObjectNode body =
                requestBody(successRequest(fixture));

        body.put(
                "registrationEpoch",

                fixture.node().registrationEpoch() + 1
        );

        assertRejectedWithoutMutation(
                fixture,
                409,
                "REGISTRATION_EPOCH_MISMATCH",

                () -> submit(fixture, body)
        );
    }

    // ========================================================
    // N. Expiration boundaries — 2 tests
    // ========================================================

    @Test
    void shouldRejectResultAtLeaseExpiration()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.setTime(
                fixture.leaseExpiresAt()
        );

        assertRejectedWithoutMutation(
                fixture,
                409,
                "LEASE_EXPIRED",

                () -> submit(
                        fixture,
                        successRequest(fixture)
                )
        );
    }

    @Test
    void shouldRejectResultAtCommandExpiration()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.setTime(
                fixture.commandExpiresAt()
        );

        assertRejectedWithoutMutation(
                fixture,
                409,
                "COMMAND_EXPIRED",

                () -> submit(
                        fixture,
                        successRequest(fixture)
                )
        );
    }

    // ========================================================
    // O. Malformed HTTP request bodies — 4 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "{}",
            "[]",
            "{\"status\":}"
    })
    void shouldRejectMalformedRequestBody(
            String body
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        assertRejectedWithoutMutation(
                fixture,
                400,
                "INVALID_REQUEST",

                () -> submit(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        fixture.node().rawCredential(),
                        bytes(body),
                        "application/json",
                        "application/json"
                )
        );
    }

    // ========================================================
    // P. Invalid command-specific results — 3 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"acknowledged\":false}",
            "{\"acknowledged\":\"true\"}"
    })
    void shouldRejectInvalidNoOpResult(
            String result
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        ObjectNode body =
                requestBody(successRequest(fixture));

        body.set(
                "result",
                objectMapper.readTree(result)
        );

        assertRejectedWithoutMutation(
                fixture,
                400,
                "INVALID_REQUEST",

                () -> submit(fixture, body)
        );
    }

    // ========================================================
    // Q. Actual HTTP body size boundaries — 3 tests
    // ========================================================

    private byte[] paddedBody(
            ClaimedFixture fixture,
            int targetSize
    ) {

        byte[] original =
                bytes(
                        requestBody(
                                successRequest(fixture)
                        ).toString()
                );

        assertTrue(
                targetSize >= original.length
        );

        byte[] padded =
                Arrays.copyOf(
                        original,
                        targetSize
                );

        Arrays.fill(
                padded,
                original.length,
                padded.length,
                (byte) ' '
        );

        return padded;
    }

    @ParameterizedTest
    @ValueSource(ints = {32767, 32768})
    void shouldAcceptBodyWithinMaximumSize(
            int size
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        clock.advance(Duration.ofSeconds(5));

        HttpResponse<String> response =
                submit(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        fixture.node().rawCredential(),
                        paddedBody(fixture, size),
                        "application/json",
                        "application/json"
                );

        assertAcknowledgement(
                response,
                fixture,
                true,
                false
        );

        assertPersistedOutcome(
                fixture,
                successRequest(fixture)
        );
    }

    @Test
    void shouldRejectOversizedHttpBody()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        assertRejectedWithoutMutation(
                fixture,
                413,
                "PAYLOAD_TOO_LARGE",

                () -> submit(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        fixture.node().rawCredential(),

                        paddedBody(
                                fixture,

                                CommandLimits
                                        .MAX_RESULT_REQUEST_BYTES
                                        + 1
                        ),

                        "application/json",
                        "application/json"
                )
        );
    }

    // ========================================================
    // R. Content negotiation — 2 tests
    // ========================================================

    @Test
    void shouldRejectUnsupportedRequestContentType()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        assertRejectedWithoutMutation(
                fixture,
                415,
                "UNSUPPORTED_MEDIA_TYPE",

                () -> submit(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        fixture.node().rawCredential(),

                        bytes(
                                requestBody(
                                        successRequest(fixture)
                                ).toString()
                        ),

                        "text/plain",
                        "application/json"
                )
        );
    }

    @Test
    void shouldRejectUnsupportedResponseContentType()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        Command originalCommand =
                loadCommand(fixture.commandId());

        CommandAttempt originalAttempt =
                loadAttempt(fixture.attemptId());

        HttpResponse<String> response =
                submit(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        fixture.node().rawCredential(),

                        bytes(
                                requestBody(
                                        successRequest(fixture)
                                ).toString()
                        ),

                        "application/json",
                        "application/xml"
                );

        assertEquals(
                406,
                response.statusCode()
        );

        assertNoStore(response);

        assertEquals(
                "",
                response.body()
        );

        assertUnchanged(
                fixture,
                originalCommand,
                originalAttempt
        );
    }

    // ========================================================
    // S. Concurrent HTTP submission helper
    // ========================================================

    private List<HttpResponse<String>> submitConcurrently(
            ClaimedFixture fixture,
            List<CommandResultRequest> requests
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(
                        requests.size()
                );

        CyclicBarrier barrier =
                new CyclicBarrier(
                        requests.size()
                );

        List<Future<HttpResponse<String>>> futures =
                new ArrayList<>();

        try {

            for (CommandResultRequest request
                    : requests) {

                futures.add(

                        executor.submit(() -> {

                            barrier.await(
                                    15,
                                    TimeUnit.SECONDS
                            );

                            return submit(
                                    fixture,
                                    request
                            );
                        })
                );
            }

            List<HttpResponse<String>> responses =
                    new ArrayList<>();

            long deadline =
                    System.nanoTime()

                            + TimeUnit.SECONDS
                                    .toNanos(60);

            for (Future<HttpResponse<String>> future
                    : futures) {

                long remaining =
                        deadline - System.nanoTime();

                assertTrue(remaining > 0);

                responses.add(
                        future.get(
                                remaining,
                                TimeUnit.NANOSECONDS
                        )
                );
            }

            return List.copyOf(responses);

        } finally {

            for (Future<HttpResponse<String>> future
                    : futures) {

                if (!future.isDone()) {

                    future.cancel(true);
                }
            }

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),

                    "Concurrent HTTP workers did not terminate"
            );
        }
    }

    // ========================================================
    // T. Concurrent identical HTTP results — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldAcceptOneConcurrentIdenticalHttpResult(
            boolean successful
    ) throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        long commandVersion =
                loadCommand(fixture.commandId())
                        .getVersion();

        long attemptVersion =
                loadAttempt(fixture.attemptId())
                        .getVersion();

        clock.advance(Duration.ofSeconds(5));

        CommandResultRequest request =
                outcomeRequest(fixture, successful);

        List<HttpResponse<String>> responses =
                submitConcurrently(
                        fixture,
                        List.of(request, request)
                );

        int newCount = 0;

        int replayCount = 0;

        String finishedAt = null;

        for (HttpResponse<String> response
                : responses) {

            assertEquals(
                    200,
                    response.statusCode()
            );

            JsonNode body =
                    objectMapper.readTree(
                            response.body()
                    );

            boolean replay =
                    body.get("idempotentReplay")
                            .booleanValue();

            assertAcknowledgement(
                    response,
                    fixture,
                    successful,
                    replay
            );

            if (replay) {

                replayCount++;

            } else {

                newCount++;
            }

            if (finishedAt == null) {

                finishedAt =
                        body.get("finishedAt")
                                .asText();

            } else {

                assertEquals(
                        finishedAt,

                        body.get("finishedAt")
                                .asText()
                );
            }
        }

        assertEquals(1, newCount);

        assertEquals(1, replayCount);

        assertPersistedOutcome(
                fixture,
                request
        );

        assertEquals(
                commandVersion + 1,

                loadCommand(fixture.commandId())
                        .getVersion()
        );

        assertEquals(
                attemptVersion + 1,

                loadAttempt(fixture.attemptId())
                        .getVersion()
        );
    }

    // ========================================================
    // U. Concurrent conflicting HTTP results — 1 test
    // ========================================================

    @Test
    void shouldAcceptOnlyOneConflictingHttpResult()
            throws Exception {

        ClaimedFixture fixture =
                createClaimedCommand();

        long commandVersion =
                loadCommand(fixture.commandId())
                        .getVersion();

        long attemptVersion =
                loadAttempt(fixture.attemptId())
                        .getVersion();

        clock.advance(Duration.ofSeconds(5));

        List<CommandResultRequest> requests =
                List.of(
                        successRequest(fixture),
                        failedRequest(fixture)
                );

        List<HttpResponse<String>> responses =
                submitConcurrently(
                        fixture,
                        requests
                );

        int acceptedCount = 0;

        int conflictCount = 0;

        CommandResultRequest winner = null;

        for (int index = 0;
             index < responses.size();
             index++) {

            HttpResponse<String> response =
                    responses.get(index);

            if (response.statusCode() == 200) {

                acceptedCount++;

                winner = requests.get(index);

                assertAcknowledgement(
                        response,
                        fixture,
                        winner.isSucceeded(),
                        false
                );

            } else {

                assertError(
                        response,
                        409,
                        "RESULT_MISMATCH"
                );

                conflictCount++;
            }
        }

        assertEquals(1, acceptedCount);

        assertEquals(1, conflictCount);

        assertNotNull(winner);

        assertPersistedOutcome(
                fixture,
                winner
        );

        assertEquals(
                commandVersion + 1,

                loadCommand(fixture.commandId())
                        .getVersion()
        );

        assertEquals(
                attemptVersion + 1,

                loadAttempt(fixture.attemptId())
                        .getVersion()
        );
    }
}