package com.cloudforge.agent.client;

import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandClaimFailureReason;

import com.cloudforge.agent.config.AgentConfig;

import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.dto.AgentCommandClaimRequest;

import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;

import java.net.InetSocketAddress;
import java.net.URI;

import java.nio.charset.StandardCharsets;

import java.time.Duration;
import java.time.Instant;

import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ControlPlaneCommandClaimTest {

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

    // Synthetic test credential only.

    private static final String CREDENTIAL =
            "A".repeat(43);

    // Distinct synthetic execution lease token.

    private static final String LEASE_TOKEN =
            createTestLeaseToken();

    private static final String SENSITIVE_PAYLOAD =
            "PRIVATE_TEST_COMMAND_PAYLOAD";

    private static final String CLAIM_ENDPOINT =
            "/api/v1/agents/"
                    + NODE_ID
                    + "/commands/claim";

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    private HttpServer server;

    private URI serverUrl;

    private ControlPlaneClient client;

    private AgentIdentity identity;

    private AgentCommandClaimRequest request;

    // ========================================================
    // B. Request capture state
    // ========================================================

    private final AtomicInteger requestCount =
            new AtomicInteger();

    private final AtomicReference<String> receivedMethod =
            new AtomicReference<>();

    private final AtomicReference<String> receivedPath =
            new AtomicReference<>();

    private final AtomicReference<String> receivedQuery =
            new AtomicReference<>();

    private final AtomicReference<String> receivedBody =
            new AtomicReference<>();

    private final AtomicReference<List<String>>
            receivedAuthorization =
                    new AtomicReference<>();

    private final AtomicReference<String>
            receivedContentType =
                    new AtomicReference<>();

    private final AtomicReference<String> receivedAccept =
            new AtomicReference<>();

    // ========================================================
    // C. Configurable response state
    // ========================================================

    private final AtomicInteger responseStatus =
            new AtomicInteger(200);

    private final AtomicReference<String> responseBody =
            new AtomicReference<>();

    private final AtomicReference<String>
            responseContentType =
                    new AtomicReference<>("application/json");

    private static String createTestLeaseToken() {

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
    // D. HTTP server lifecycle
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

        server.createContext(
                "/api/v1/agents/",
                this::handleRequest
        );

        server.start();

        serverUrl = URI.create(

                "http://127.0.0.1:"

                        + server.getAddress().getPort()
        );

        AgentConfig config =
                new AgentConfig(

                        serverUrl,

                        Duration.ofSeconds(2),

                        Duration.ofSeconds(5)
                );

        client = new ControlPlaneClient(
                config,
                mapper
        );

        identity = createIdentity(
                serverUrl,
                1L
        );

        request = new AgentCommandClaimRequest(
                1L
        );

        responseBody.set(
                validResponse()
        );
    }

    @AfterEach
    void tearDown() {

        if (server != null) {

            server.stop(0);
        }
    }

    // ========================================================
    // E. Test identity and response helpers
    // ========================================================

    private AgentIdentity createIdentity(
            URI url,
            long epoch
    ) {

        return new AgentIdentity(

                AgentIdentity.CURRENT_SCHEMA_VERSION,

                url,

                NODE_ID,

                "command-claim-test-node",

                epoch,

                CREDENTIAL,

                10,

                NOW
        );
    }

    private String validResponse()
            throws IOException {

        var root = mapper.createObjectNode();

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

        return mapper.writeValueAsString(root);
    }

    // ========================================================
    // F. Local HTTP request handler
    // ========================================================

    private void handleRequest(
            HttpExchange exchange
    ) throws IOException {

        try {

            requestCount.incrementAndGet();

            receivedMethod.set(
                    exchange.getRequestMethod()
            );

            receivedPath.set(
                    exchange.getRequestURI().getRawPath()
            );

            receivedQuery.set(
                    exchange.getRequestURI().getRawQuery()
            );

            List<String> authorizationHeaders =
                    exchange.getRequestHeaders()
                            .get("Authorization");

            receivedAuthorization.set(

                    authorizationHeaders == null

                            ? List.of()

                            : List.copyOf(
                                    authorizationHeaders
                            )
            );

            receivedContentType.set(
                    exchange.getRequestHeaders()
                            .getFirst("Content-Type")
            );

            receivedAccept.set(
                    exchange.getRequestHeaders()
                            .getFirst("Accept")
            );

            receivedBody.set(
                    new String(

                            exchange.getRequestBody()
                                    .readAllBytes(),

                            StandardCharsets.UTF_8
                    )
            );

            String contentType =
                    responseContentType.get();

            if (contentType != null) {

                exchange.getResponseHeaders()
                        .set(
                                "Content-Type",
                                contentType
                        );
            }

            int status = responseStatus.get();

            if (status == 301
                    || status == 302
                    || status == 303
                    || status == 307
                    || status == 308) {

                exchange.getResponseHeaders()
                        .set(

                                "Location",

                                "/api/v1/agents/redirected"
                        );
            }

            if (status == 204 || status == 304) {

                // These HTTP responses must not
                // contain a response body.

                exchange.sendResponseHeaders(
                        status,
                        -1
                );

                return;
            }

            byte[] bytes = responseBody.get()
                    .getBytes(
                            StandardCharsets.UTF_8
                    );

            exchange.sendResponseHeaders(
                    status,
                    bytes.length
            );

            exchange.getResponseBody()
                    .write(bytes);

        } finally {

            exchange.close();
        }
    }

    // ========================================================
    // G. Authenticated request contract
    // ========================================================

    @Test
    void shouldSendCorrectHttpMethod()
            throws Exception {

        client.claimCommand(identity, request);

        assertEquals(
                "POST",
                receivedMethod.get()
        );

        assertEquals(1, requestCount.get());
    }

    @Test
    void shouldSendCorrectNodeSpecificEndpoint()
            throws Exception {

        client.claimCommand(identity, request);

        assertEquals(
                CLAIM_ENDPOINT,
                receivedPath.get()
        );

        assertNull(receivedQuery.get());
    }

    @Test
    void shouldSendExactlyOneAuthorizationHeader()
            throws Exception {

        client.claimCommand(identity, request);

        assertEquals(

                List.of("Bearer " + CREDENTIAL),

                receivedAuthorization.get()
        );
    }

    @Test
    void shouldSendJsonContentType()
            throws Exception {

        client.claimCommand(identity, request);

        assertEquals(

                "application/json",

                receivedContentType.get()
        );
    }

    @Test
    void shouldRequestJsonResponse()
            throws Exception {

        client.claimCommand(identity, request);

        assertEquals(

                "application/json",

                receivedAccept.get()
        );
    }

    @Test
    void shouldSendExactClaimRequestJson()
            throws Exception {

        client.claimCommand(identity, request);

        JsonNode root =
                mapper.readTree(receivedBody.get());

        assertTrue(root.isObject());

        assertEquals(1, root.size());

        assertTrue(
                root.get("registrationEpoch")
                        .isIntegralNumber()
        );

        assertEquals(

                1L,

                root.get("registrationEpoch")
                        .longValue()
        );
    }

    @Test
    void shouldNotExposeSecretsInRequestBody()
            throws Exception {

        client.claimCommand(identity, request);

        String body = receivedBody.get();

        JsonNode root = mapper.readTree(body);

        assertFalse(body.contains(CREDENTIAL));

        assertFalse(body.contains(LEASE_TOKEN));

        assertFalse(root.has("credential"));

        assertFalse(root.has("leaseToken"));

        assertFalse(root.has("nodeId"));

        assertFalse(root.has("commandId"));
    }

    @Test
    void shouldNotExposeCredentialInRequestUrl()
            throws Exception {

        client.claimCommand(identity, request);

        assertFalse(
                receivedPath.get()
                        .contains(CREDENTIAL)
        );

        assertNull(receivedQuery.get());
    }

    @Test
    void shouldPreserveMaximumRegistrationEpoch()
            throws Exception {

        AgentIdentity maximumEpochIdentity =
                createIdentity(
                        serverUrl,
                        Long.MAX_VALUE
                );

        AgentCommandClaimRequest maximumEpochRequest =
                new AgentCommandClaimRequest(
                        Long.MAX_VALUE
                );

        var response = mapper.readTree(
                validResponse()
        );

        ((com.fasterxml.jackson.databind.node.ObjectNode)
                response).put(
                        "registrationEpoch",
                        Long.MAX_VALUE
                );

        responseBody.set(
                mapper.writeValueAsString(response)
        );

        AgentCommandAssignment assignment =
                client.claimCommand(

                        maximumEpochIdentity,

                        maximumEpochRequest

                ).orElseThrow();

        assertEquals(

                Long.MAX_VALUE,

                assignment.registrationEpoch()
        );

        assertEquals(

                Long.MAX_VALUE,

                mapper.readTree(receivedBody.get())
                        .get("registrationEpoch")
                        .longValue()
        );
    }

    // ========================================================
    // H. Successful command allocation
    // ========================================================

    @Test
    void shouldReturnCompleteCommandAssignment()
            throws Exception {

        Optional<AgentCommandAssignment> result =
                client.claimCommand(
                        identity,
                        request
                );

        assertTrue(result.isPresent());

        AgentCommandAssignment assignment =
                result.orElseThrow();

        assertEquals(
                COMMAND_ID,
                assignment.commandId()
        );

        assertEquals(
                ATTEMPT_ID,
                assignment.attemptId()
        );

        assertEquals(
                NODE_ID,
                assignment.nodeId()
        );

        assertEquals(
                1L,
                assignment.registrationEpoch()
        );

        assertEquals(
                CommandType.NO_OP,
                assignment.commandType()
        );

        assertEquals(
                1,
                assignment.payloadVersion()
        );

        assertEquals(

                SENSITIVE_PAYLOAD,

                assignment.payload()
                        .get("message")
                        .textValue()
        );

        assertEquals(
                1,
                assignment.attemptNumber()
        );

        assertEquals(
                3,
                assignment.maxAttempts()
        );

        assertTrue(
                LEASE_TOKEN.equals(
                        assignment.leaseToken()
                )
        );

        assertEquals(
                NOW,
                assignment.claimedAt()
        );

        assertEquals(
                NOW.plusSeconds(30),
                assignment.leaseExpiresAt()
        );

        assertEquals(
                NOW.plusSeconds(300),
                assignment.commandExpiresAt()
        );

        assertEquals(1, requestCount.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {

            "application/json",

            "Application/JSON",

            "application/json; charset=UTF-8",

            "application/json;charset=utf-8",

            "application/json; charset=\"UTF-8\"",

            "application/json ; charset = UTF-8"
    })
    void shouldAcceptSupportedJsonContentTypes(
            String contentType
    ) throws Exception {

        responseContentType.set(contentType);

        assertTrue(

                client.claimCommand(
                        identity,
                        request
                ).isPresent()
        );

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // I. Successful empty allocation
    // ========================================================

    @Test
    void shouldReturnEmptyOptionalForHttp204()
            throws Exception {

        responseStatus.set(204);

        responseBody.set("");

        Optional<AgentCommandAssignment> result =
                client.claimCommand(
                        identity,
                        request
                );

        assertTrue(result.isEmpty());

        assertEquals(1, requestCount.get());
    }

    @Test
    void shouldAcceptHttp204WithoutContentType()
            throws Exception {

        responseStatus.set(204);

        responseBody.set("");

        responseContentType.set(null);

        assertTrue(

                client.claimCommand(
                        identity,
                        request
                ).isEmpty()
        );
    }

    @Test
    void shouldNotTreatHttp200AsEmptyAllocation() {

        responseStatus.set(200);

        responseBody.set("");

        CommandClaimException exception =
                assertThrows(

                        CommandClaimException.class,

                        () -> client.claimCommand(
                                identity,
                                request
                        )
                );

        assertEquals(

                CommandClaimFailureReason
                        .INVALID_RESPONSE,

                exception.reason()
        );

        assertTrue(
                exception.isAllocationOutcomeUncertain()
        );

        assertEquals(

                200,

                exception.httpStatus().orElseThrow()
        );
    }

    // ========================================================
    // J. Response identity verification
    // ========================================================

    @Test
    void shouldRejectDifferentResponseNodeId()
            throws Exception {

        responseBody.set(

                validResponse().replace(

                        NODE_ID.toString(),

                        "660e8400-e29b-41d4-a716-446655440000"
                )
        );

        assertRemoteFailure(

                CommandClaimFailureReason
                        .RESPONSE_IDENTITY_MISMATCH,

                200,

                true
        );
    }

    @Test
    void shouldRejectDifferentResponseEpoch()
            throws Exception {

        var root =
                (com.fasterxml.jackson.databind.node.ObjectNode)
                        mapper.readTree(validResponse());

        root.put("registrationEpoch", 2L);

        responseBody.set(
                mapper.writeValueAsString(root)
        );

        assertRemoteFailure(

                CommandClaimFailureReason
                        .RESPONSE_IDENTITY_MISMATCH,

                200,

                true
        );
    }

    // ========================================================
    // K. Local request preparation validation
    // ========================================================

    @Test
    void shouldRejectMissingIdentity() {

        assertPreparationFailure(
                null,
                request
        );
    }

    @Test
    void shouldRejectMissingRequest() {

        assertPreparationFailure(
                identity,
                null
        );
    }

    @Test
    void shouldRejectMismatchedRequestEpoch() {

        assertPreparationFailure(

                identity,

                new AgentCommandClaimRequest(2L)
        );
    }

    @Test
    void shouldRejectDifferentControlPlane() {

        AgentIdentity differentIdentity =
                createIdentity(

                        URI.create(
                                "https://example.invalid"
                        ),

                        1L
                );

        assertPreparationFailure(

                differentIdentity,

                request
        );
    }

    private void assertPreparationFailure(

            AgentIdentity suppliedIdentity,

            AgentCommandClaimRequest suppliedRequest

    ) {

        CommandClaimException exception =
                assertThrows(

                        CommandClaimException.class,

                        () -> client.claimCommand(

                                suppliedIdentity,

                                suppliedRequest
                        )
                );

        assertEquals(

                CommandClaimFailureReason
                        .REQUEST_PREPARATION_FAILED,

                exception.reason()
        );

        assertTrue(
                exception.httpStatus().isEmpty()
        );

        assertFalse(
                exception.isAllocationOutcomeUncertain()
        );

        assertEquals(0, requestCount.get());

        assertSanitized(exception);
    }

    // ========================================================
    // L. HTTP failure classification
    // ========================================================

    @ParameterizedTest
    @CsvSource({

            "400,REQUEST_REJECTED,false",

            "401,AUTHENTICATION_FAILED,false",

            "403,ACCESS_DENIED,false",

            "408,REQUEST_TIMEOUT,true",

            "409,CLAIM_CONFLICT,false",

            "429,RATE_LIMITED,true",

            "500,SERVER_ERROR,true",

            "501,SERVER_ERROR,true",

            "502,SERVER_ERROR,true",

            "503,SERVER_ERROR,true",

            "504,SERVER_ERROR,true",

            "599,SERVER_ERROR,true",

            "201,UNEXPECTED_HTTP_STATUS,true",

            "202,UNEXPECTED_HTTP_STATUS,true",

            "206,UNEXPECTED_HTTP_STATUS,true",

            "301,UNEXPECTED_HTTP_STATUS,true",

            "302,UNEXPECTED_HTTP_STATUS,true",

            "303,UNEXPECTED_HTTP_STATUS,true",

            "304,UNEXPECTED_HTTP_STATUS,true",

            "307,UNEXPECTED_HTTP_STATUS,true",

            "308,UNEXPECTED_HTTP_STATUS,true",

            "404,UNEXPECTED_HTTP_STATUS,true",

            "405,UNEXPECTED_HTTP_STATUS,true",

            "406,UNEXPECTED_HTTP_STATUS,true",

            "413,UNEXPECTED_HTTP_STATUS,true",

            "415,UNEXPECTED_HTTP_STATUS,true",

            "422,UNEXPECTED_HTTP_STATUS,true"
    })
    void shouldClassifyHttpFailures(

            int status,

            CommandClaimFailureReason reason,

            boolean uncertain

    ) {

        responseStatus.set(status);

        responseBody.set(

                SENSITIVE_PAYLOAD

                        + " "

                        + CREDENTIAL

                        + " "

                        + LEASE_TOKEN
        );

        assertRemoteFailure(
                reason,
                status,
                uncertain
        );
    }

    private void assertRemoteFailure(

            CommandClaimFailureReason expectedReason,

            int expectedStatus,

            boolean expectedUncertainty

    ) {

        CommandClaimException exception =
                assertThrows(

                        CommandClaimException.class,

                        () -> client.claimCommand(
                                identity,
                                request
                        )
                );

        assertEquals(

                expectedReason,

                exception.reason()
        );

        assertEquals(

                expectedStatus,

                exception.httpStatus().orElseThrow()
        );

        assertEquals(

                expectedUncertainty,

                exception.isAllocationOutcomeUncertain()
        );

        assertEquals(1, requestCount.get());

        assertSanitized(exception);
    }

    // ========================================================
    // M. Redirect protection
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            301,
            302,
            303,
            307,
            308
    })
    void shouldNotFollowRedirects(
            int status
    ) {

        responseStatus.set(status);

        assertRemoteFailure(

                CommandClaimFailureReason
                        .UNEXPECTED_HTTP_STATUS,

                status,

                true
        );

        assertEquals(

                CLAIM_ENDPOINT,

                receivedPath.get()
        );

        assertEquals(1, requestCount.get());
    }

    // ========================================================
    // N. Independent request behavior
    // ========================================================

    @Test
    void shouldSupportSuccessFollowedByEmptyAllocation()
            throws Exception {

        assertTrue(

                client.claimCommand(
                        identity,
                        request
                ).isPresent()
        );

        responseStatus.set(204);

        responseBody.set("");

        assertTrue(

                client.claimCommand(
                        identity,
                        request
                ).isEmpty()
        );

        assertEquals(2, requestCount.get());
    }

    @Test
    void shouldSupportEmptyAllocationFollowedBySuccess()
            throws Exception {

        responseStatus.set(204);

        responseBody.set("");

        assertTrue(

                client.claimCommand(
                        identity,
                        request
                ).isEmpty()
        );

        responseStatus.set(200);

        responseBody.set(validResponse());

        assertTrue(

                client.claimCommand(
                        identity,
                        request
                ).isPresent()
        );

        assertEquals(2, requestCount.get());
    }

    @Test
    void shouldReturnDistinctAssignmentsAcrossRequests()
            throws Exception {

        AgentCommandAssignment first =
                client.claimCommand(

                        identity,

                        request

                ).orElseThrow();

        UUID secondCommandId =
                UUID.randomUUID();

        UUID secondAttemptId =
                UUID.randomUUID();

        var root =
                (com.fasterxml.jackson.databind.node.ObjectNode)
                        mapper.readTree(validResponse());

        root.put(
                "commandId",
                secondCommandId.toString()
        );

        root.put(
                "attemptId",
                secondAttemptId.toString()
        );

        responseBody.set(
                mapper.writeValueAsString(root)
        );

        AgentCommandAssignment second =
                client.claimCommand(

                        identity,

                        request

                ).orElseThrow();

        assertNotEquals(

                first.commandId(),

                second.commandId()
        );

        assertNotEquals(

                first.attemptId(),

                second.attemptId()
        );

        assertEquals(

                secondCommandId,

                second.commandId()
        );

        assertEquals(

                secondAttemptId,

                second.attemptId()
        );

        assertEquals(2, requestCount.get());
    }

    @Test
    void shouldSupportExplicitRequestAfterDefiniteRejection()
            throws Exception {

        responseStatus.set(401);

        assertRemoteFailure(

                CommandClaimFailureReason
                        .AUTHENTICATION_FAILED,

                401,

                false
        );

        responseStatus.set(200);

        responseBody.set(validResponse());

        assertTrue(

                client.claimCommand(
                        identity,
                        request
                ).isPresent()
        );

        assertEquals(2, requestCount.get());
    }

    // ========================================================
    // O. Sensitive diagnostic protection
    // ========================================================

    private void assertSanitized(
            CommandClaimException exception
    ) {

        assertNull(exception.getCause());

        assertFalse(

                exception.toString()
                        .contains(CREDENTIAL)
        );

        assertFalse(

                exception.toString()
                        .contains(LEASE_TOKEN)
        );

        assertFalse(

                exception.toString()
                        .contains(SENSITIVE_PAYLOAD)
        );

        assertEquals(

                "Command claim failed: "
                        + exception.reason().name(),

                exception.getMessage()
        );
    }

    @Test
    void shouldRedactSuccessfulAssignmentDiagnostics()
            throws Exception {

        AgentCommandAssignment assignment =
                client.claimCommand(

                        identity,

                        request

                ).orElseThrow();

        String diagnostic =
                assignment.toString();

        assertFalse(
                diagnostic.contains(CREDENTIAL)
        );

        assertFalse(
                diagnostic.contains(LEASE_TOKEN)
        );

        assertFalse(
                diagnostic.contains(SENSITIVE_PAYLOAD)
        );

        assertTrue(
                diagnostic.contains(
                        "leaseToken=[REDACTED]"
                )
        );

        assertTrue(
                diagnostic.contains(
                        "payload=[REDACTED]"
                )
        );
    }
}