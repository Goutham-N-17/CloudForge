package com.cloudforge.controlplane.command.controller;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.web.BearerCredentialExtractor;

import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectionReason;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.service.CommandResultService;

import com.cloudforge.controlplane.command.validation.CommandResultValidationException;
import com.cloudforge.controlplane.command.web.CommandResultRequestReader;

import com.cloudforge.controlplane.exception.GlobalExceptionHandler;
import com.cloudforge.controlplane.security.SecretHasher;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;

import org.mockito.ArgumentCaptor;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.MvcResult;

import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.Arrays;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CommandResultControllerTest {

    // ========================================================
    // A. Test constants
    // ========================================================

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

    private static final long EPOCH = 1L;

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String AUTHORIZATION =
            "Bearer " + CREDENTIAL;

    private static final Instant FIXED_TIME =
            Instant.parse(
                    "2026-12-12T15:00:05Z"
            );

    private static final String ROUTE_TEMPLATE =
            "/api/v1/agents/{nodeId}/commands/{commandId}/result";

    private static final String ENDPOINT =
            "/api/v1/agents/"
                    + NODE_ID
                    + "/commands/"
                    + COMMAND_ID
                    + "/result";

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

    // ========================================================
    // B. Dependencies
    // ========================================================

    private ObjectMapper mapper;

    private CommandResultService resultService;

    private MockMvc mockMvc;

    // ========================================================
    // C. Test setup
    // ========================================================

    @BeforeEach
    void setUp() {

        mapper = new ObjectMapper()
                .findAndRegisterModules();

        mapper.disable(
                com.fasterxml.jackson.databind
                        .SerializationFeature
                        .WRITE_DATES_AS_TIMESTAMPS
        );

        resultService =
                mock(CommandResultService.class);

        SecretHasher secretHasher =
                new SecretHasher();

        BearerCredentialExtractor credentialExtractor =
                new BearerCredentialExtractor(
                        secretHasher
                );

        CommandResultRequestReader requestReader =
                new CommandResultRequestReader(
                        mapper
                );

        CommandResultController controller =
                new CommandResultController(
                        resultService,
                        credentialExtractor,
                        requestReader
                );

        Clock clock =
                Clock.fixed(
                        FIXED_TIME,
                        ZoneOffset.UTC
                );

        GlobalExceptionHandler exceptionHandler =
                new GlobalExceptionHandler(clock);

        mockMvc =
                MockMvcBuilders

                        .standaloneSetup(controller)

                        .setControllerAdvice(
                                exceptionHandler
                        )

                        .setMessageConverters(
                                new MappingJackson2HttpMessageConverter(
                                        mapper
                                )
                        )

                        .build();
    }

    // ========================================================
    // D. Request fixtures
    // ========================================================

    private ObjectNode successfulBody() {

        ObjectNode body =
                mapper.createObjectNode();

        body.put(
                "attemptId",
                ATTEMPT_ID.toString()
        );

        body.put(
                "registrationEpoch",
                EPOCH
        );

        body.put(
                "leaseToken",
                LEASE_TOKEN
        );

        body.put("status", "SUCCEEDED");

        body.putObject("result")
                .put("acknowledged", true);

        body.putNull("errorCode");

        body.putNull("errorMessage");

        return body;
    }

    private ObjectNode failedBody() {

        ObjectNode body =
                successfulBody();

        body.put("status", "FAILED");

        body.putNull("result");

        body.put(
                "errorCode",
                "EXECUTION_FAILED"
        );

        body.put(
                "errorMessage",
                "Command execution failed"
        );

        return body;
    }

    // ========================================================
    // E. Response fixtures
    // ========================================================

    private CommandResultResponse response(
            boolean successful,
            boolean replay
    ) {

        return new CommandResultResponse(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                EPOCH,

                successful
                        ? CommandStatus.SUCCEEDED
                        : CommandStatus.FAILED,

                successful
                        ? CommandAttemptStatus.SUCCEEDED
                        : CommandAttemptStatus.FAILED,

                1,
                FIXED_TIME,
                replay
        );
    }

    private void stubResponse(
            boolean successful,
            boolean replay
    ) {

        when(
                resultService.reportResult(
                        eq(NODE_ID),
                        eq(COMMAND_ID),
                        eq(CREDENTIAL),
                        any(CommandResultRequest.class)
                )
        ).thenReturn(
                response(successful, replay)
        );
    }

    // ========================================================
    // F. HTTP request helpers
    // ========================================================

    private MockHttpServletRequestBuilder request(
            String body
    ) {

        return post(ENDPOINT)

                .header(
                        HttpHeaders.AUTHORIZATION,
                        AUTHORIZATION
                )

                .contentType(
                        MediaType.APPLICATION_JSON
                )

                .accept(
                        MediaType.APPLICATION_JSON
                )

                .content(body);
    }

    private MockHttpServletRequestBuilder validRequest() {

        return request(
                successfulBody().toString()
        );
    }

    private ResultActions assertError(
            ResultActions result,
            int expectedStatus,
            String expectedCode
    ) throws Exception {

        return result

                .andExpect(
                        status().is(expectedStatus)
                )

                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                )

                .andExpect(
                        jsonPath("$.status")
                                .value(expectedStatus)
                )

                .andExpect(
                        jsonPath("$.code")
                                .value(expectedCode)
                );
    }

    private void assertServiceNotInvoked() {

        verifyNoInteractions(resultService);
    }

    private void assertServiceInvokedOnce() {

        verify(
                resultService,
                times(1)
        ).reportResult(
                eq(NODE_ID),
                eq(COMMAND_ID),
                eq(CREDENTIAL),
                any(CommandResultRequest.class)
        );

        verifyNoMoreInteractions(resultService);
    }

    private byte[] paddedBody(int size) {

        byte[] original =
                successfulBody()
                        .toString()
                        .getBytes(
                                StandardCharsets.UTF_8
                        );

        assertTrue(size >= original.length);

        byte[] padded =
                Arrays.copyOf(original, size);

        Arrays.fill(
                padded,
                original.length,
                padded.length,
                (byte) ' '
        );

        return padded;
    }

    // ========================================================
    // G. Successful responses — 4 tests
    // ========================================================

    static Stream<Arguments> successfulResponses() {

        return Stream.of(
                Arguments.of(true, false),
                Arguments.of(true, true),
                Arguments.of(false, false),
                Arguments.of(false, true)
        );
    }

    @ParameterizedTest
    @MethodSource("successfulResponses")
    void shouldReturnSuccessfulAcknowledgement(
            boolean successful,
            boolean replay
    ) throws Exception {

        stubResponse(successful, replay);

        ObjectNode body =
                successful
                        ? successfulBody()
                        : failedBody();

        MvcResult result =
                mockMvc.perform(
                                request(body.toString())
                        )

                        .andExpect(status().isOk())

                        .andExpect(
                                content()
                                        .contentTypeCompatibleWith(
                                                MediaType.APPLICATION_JSON
                                        )
                        )

                        .andExpect(
                                header().string(
                                        HttpHeaders.CACHE_CONTROL,
                                        "no-store"
                                )
                        )

                        .andExpect(
                                jsonPath("$.commandId")
                                        .value(
                                                COMMAND_ID.toString()
                                        )
                        )

                        .andExpect(
                                jsonPath("$.attemptId")
                                        .value(
                                                ATTEMPT_ID.toString()
                                        )
                        )

                        .andExpect(
                                jsonPath("$.nodeId")
                                        .value(
                                                NODE_ID.toString()
                                        )
                        )

                        .andExpect(
                                jsonPath("$.registrationEpoch")
                                        .value(1)
                        )

                        .andExpect(
                                jsonPath("$.commandStatus")
                                        .value(
                                                successful
                                                        ? "SUCCEEDED"
                                                        : "FAILED"
                                        )
                        )

                        .andExpect(
                                jsonPath("$.attemptStatus")
                                        .value(
                                                successful
                                                        ? "SUCCEEDED"
                                                        : "FAILED"
                                        )
                        )

                        .andExpect(
                                jsonPath("$.attemptNumber")
                                        .value(1)
                        )

                        .andExpect(
                                jsonPath("$.finishedAt")
                                        .value(
                                                FIXED_TIME.toString()
                                        )
                        )

                        .andExpect(
                                jsonPath("$.idempotentReplay")
                                        .value(replay)
                        )

                        .andReturn();

        JsonNode json =
                mapper.readTree(
                        result.getResponse()
                                .getContentAsString()
                );

        Set<String> actualFields =
                new HashSet<>();

        json.fieldNames()
                .forEachRemaining(
                        actualFields::add
                );

        assertEquals(
                RESPONSE_FIELDS,
                actualFields
        );

        assertServiceInvokedOnce();
    }

    // ========================================================
    // H. Service argument forwarding — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldForwardValidatedRequestExactlyOnce(
            boolean successful
    ) throws Exception {

        stubResponse(successful, false);

        ObjectNode body =
                successful
                        ? successfulBody()
                        : failedBody();

        mockMvc.perform(
                        request(body.toString())
                )
                .andExpect(status().isOk());

        ArgumentCaptor<CommandResultRequest> captor =
                ArgumentCaptor.forClass(
                        CommandResultRequest.class
                );

        verify(resultService).reportResult(
                eq(NODE_ID),
                eq(COMMAND_ID),
                eq(CREDENTIAL),
                captor.capture()
        );

        CommandResultRequest captured =
                captor.getValue();

        assertAll(
                () -> assertEquals(
                        ATTEMPT_ID,
                        captured.attemptId()
                ),

                () -> assertEquals(
                        EPOCH,
                        captured.registrationEpoch()
                ),

                () -> assertEquals(
                        LEASE_TOKEN,
                        captured.leaseToken()
                ),

                () -> assertEquals(
                        successful,
                        captured.isSucceeded()
                ),

                () -> assertEquals(
                        successful
                                ? body.get("result")
                                : null,
                        captured.result()
                ),

                () -> assertEquals(
                        successful
                                ? null
                                : "EXECUTION_FAILED",
                        captured.errorCode()
                ),

                () -> assertEquals(
                        successful
                                ? null
                                : "Command execution failed",
                        captured.errorMessage()
                )
        );

        verifyNoMoreInteractions(resultService);
    }

    // ========================================================
    // I. Invalid path identifiers — 8 tests
    // ========================================================

    static Stream<Arguments> invalidPathIdentifiers() {

        return Stream.of(

                Arguments.of(
                        "invalid-uuid",
                        COMMAND_ID.toString()
                ),

                Arguments.of(
                        "1-1-1-1-1",
                        COMMAND_ID.toString()
                ),

                Arguments.of(
                        NODE_ID.toString().toUpperCase(),
                        COMMAND_ID.toString()
                ),

                Arguments.of(
                        "12345",
                        COMMAND_ID.toString()
                ),

                Arguments.of(
                        NODE_ID.toString(),
                        "invalid-uuid"
                ),

                Arguments.of(
                        NODE_ID.toString(),
                        "1-1-1-1-1"
                ),

                Arguments.of(
                        NODE_ID.toString(),
                        COMMAND_ID.toString().toUpperCase()
                ),

                Arguments.of(
                        NODE_ID.toString(),
                        "12345"
                )
        );
    }

    @ParameterizedTest
    @MethodSource("invalidPathIdentifiers")
    void shouldRejectInvalidPathIdentifiers(
            String nodeId,
            String commandId
    ) throws Exception {

        ResultActions result =
                mockMvc.perform(

                        post(
                                ROUTE_TEMPLATE,
                                nodeId,
                                commandId
                        )

                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        AUTHORIZATION
                                )

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .accept(
                                        MediaType.APPLICATION_JSON
                                )

                                .content(
                                        successfulBody().toString()
                                )
                );

        assertError(
                result,
                400,
                "INVALID_REQUEST"
        );

        assertServiceNotInvoked();
    }

    // ========================================================
    // J. Invalid authentication — 8 tests
    // ========================================================

    @Test
    void shouldRejectMissingAuthorizationHeader()
            throws Exception {

        ResultActions result =
                mockMvc.perform(

                        post(ENDPOINT)

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .accept(
                                        MediaType.APPLICATION_JSON
                                )

                                .content(
                                        successfulBody().toString()
                                )
                );

        assertError(
                result,
                401,
                "AUTHENTICATION_FAILED"
        ).andExpect(
                header().string(
                        HttpHeaders.WWW_AUTHENTICATE,
                        "Bearer"
                )
        );

        assertServiceNotInvoked();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "Basic abc",
            "Bearer",
            "Bearer invalid",
            "Bearer abc.def",
            "Bearer AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB"
    })
    void shouldRejectMalformedAuthorizationHeader(
            String authorization
    ) throws Exception {

        ResultActions result =
                mockMvc.perform(

                        post(ENDPOINT)

                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        authorization
                                )

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .accept(
                                        MediaType.APPLICATION_JSON
                                )

                                .content(
                                        successfulBody().toString()
                                )
                );

        assertError(
                result,
                401,
                "AUTHENTICATION_FAILED"
        ).andExpect(
                header().string(
                        HttpHeaders.WWW_AUTHENTICATE,
                        "Bearer"
                )
        );

        assertServiceNotInvoked();
    }

    // ========================================================
    // K. Duplicate authorization headers — 1 test
    // ========================================================

    @Test
    void shouldRejectMultipleAuthorizationHeaders()
            throws Exception {

        ResultActions result =
                mockMvc.perform(
                        validRequest()
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        AUTHORIZATION
                                )
                );

        assertError(
                result,
                401,
                "AUTHENTICATION_FAILED"
        );

        assertServiceNotInvoked();
    }

    // ========================================================
    // L. Invalid request bodies — 8 tests
    // ========================================================

    static Stream<Arguments> invalidBodyTypes() {

        return Stream.of(
                Arguments.of(""),
                Arguments.of(" "),
                Arguments.of("null"),
                Arguments.of("[]"),
                Arguments.of("{}"),
                Arguments.of("{"),
                Arguments.of("{\"status\":}"),
                Arguments.of("{\"registrationEpoch\":\"1\"}")
        );
    }

    @ParameterizedTest
    @MethodSource("invalidBodyTypes")
    void shouldRejectMalformedRequestBody(
            String body
    ) throws Exception {

        assertError(
                mockMvc.perform(request(body)),
                400,
                "INVALID_REQUEST"
        );

        assertServiceNotInvoked();
    }

    // ========================================================
    // M. Request body size boundaries — 3 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {32767, 32768})
    void shouldAcceptRequestWithinMaximumSize(
            int size
    ) throws Exception {

        stubResponse(true, false);

        mockMvc.perform(
                        validRequest()
                                .content(paddedBody(size))
                )

                .andExpect(status().isOk());

        assertServiceInvokedOnce();
    }

    @Test
    void shouldRejectOversizedRequestBody()
            throws Exception {

        assertError(

                mockMvc.perform(

                        validRequest()

                                .content(
                                        paddedBody(
                                                CommandLimits
                                                        .MAX_RESULT_REQUEST_BYTES
                                                        + 1
                                        )
                                )
                ),

                413,
                "PAYLOAD_TOO_LARGE"
        );

        assertServiceNotInvoked();
    }

    // ========================================================
    // N. Media type validation — 5 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "text/plain",
            "application/xml",
            "application/octet-stream"
    })
    void shouldRejectUnsupportedRequestMediaType(
            String mediaType
    ) throws Exception {

        assertError(

                mockMvc.perform(

                        validRequest()
                                .contentType(mediaType)
                ),

                415,
                "UNSUPPORTED_MEDIA_TYPE"
        );

        assertServiceNotInvoked();
    }

    @Test
    void shouldRejectUnsupportedResponseMediaType()
            throws Exception {

        mockMvc.perform(

                        validRequest()
                                .accept(MediaType.APPLICATION_XML)
                )

                .andExpect(
                        status().isNotAcceptable()
                )

                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                )

                .andExpect(content().string(""));

        assertServiceNotInvoked();
    }

    @Test
    void shouldAcceptWildcardResponseMediaType()
            throws Exception {

        stubResponse(true, false);

        mockMvc.perform(

                        validRequest()
                                .accept(MediaType.ALL)
                )

                .andExpect(status().isOk())

                .andExpect(
                        content()
                                .contentTypeCompatibleWith(
                                        MediaType.APPLICATION_JSON
                                )
                );

        assertServiceInvokedOnce();
    }

    // ========================================================
    // O. Domain exception mappings — 13 tests
    // ========================================================

    static Stream<Arguments> domainRejections() {

        return Stream.of(

                Arguments.of(
                        CommandResultRejectionReason
                                .REGISTRATION_EPOCH_MISMATCH,
                        409,
                        "REGISTRATION_EPOCH_MISMATCH"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .COMMAND_NOT_FOUND,
                        403,
                        "ACCESS_DENIED"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .COMMAND_OWNERSHIP_MISMATCH,
                        403,
                        "ACCESS_DENIED"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .ATTEMPT_NOT_FOUND,
                        403,
                        "ACCESS_DENIED"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .STALE_ATTEMPT,
                        409,
                        "STALE_ATTEMPT"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .ATTEMPT_EPOCH_MISMATCH,
                        409,
                        "ATTEMPT_EPOCH_MISMATCH"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .INVALID_LEASE_TOKEN,
                        403,
                        "ACCESS_DENIED"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .COMMAND_NOT_CLAIMED,
                        409,
                        "COMMAND_NOT_CLAIMED"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .ATTEMPT_NOT_CLAIMED,
                        409,
                        "ATTEMPT_NOT_CLAIMED"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .COMMAND_EXPIRED,
                        409,
                        "COMMAND_EXPIRED"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .LEASE_EXPIRED,
                        409,
                        "LEASE_EXPIRED"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .INVALID_COMPLETION_TIME,
                        500,
                        "INTERNAL_ERROR"
                ),

                Arguments.of(
                        CommandResultRejectionReason
                                .RESULT_MISMATCH,
                        409,
                        "RESULT_MISMATCH"
                )
        );
    }

    @ParameterizedTest
    @MethodSource("domainRejections")
    void shouldMapDomainRejectionToHttpResponse(
            CommandResultRejectionReason reason,
            int expectedStatus,
            String expectedCode
    ) throws Exception {

        when(
                resultService.reportResult(
                        eq(NODE_ID),
                        eq(COMMAND_ID),
                        eq(CREDENTIAL),
                        any(CommandResultRequest.class)
                )
        ).thenThrow(
                new CommandResultRejectedException(reason)
        );

        assertError(
                mockMvc.perform(validRequest()),
                expectedStatus,
                expectedCode
        );

        assertServiceInvokedOnce();
    }

    // ========================================================
    // P. Service authentication failure — 1 test
    // ========================================================

    @Test
    void shouldMapServiceAuthenticationFailure()
            throws Exception {

        when(
                resultService.reportResult(
                        eq(NODE_ID),
                        eq(COMMAND_ID),
                        eq(CREDENTIAL),
                        any(CommandResultRequest.class)
                )
        ).thenThrow(

                new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                )
        );

        assertError(
                mockMvc.perform(validRequest()),
                401,
                "AUTHENTICATION_FAILED"
        ).andExpect(
                header().string(
                        HttpHeaders.WWW_AUTHENTICATE,
                        "Bearer"
                )
        );

        assertServiceInvokedOnce();
    }

    // ========================================================
    // Q. Result validation failure — 1 test
    // ========================================================

    @Test
    void shouldMapResultContentValidationFailure()
            throws Exception {

        when(
                resultService.reportResult(
                        eq(NODE_ID),
                        eq(COMMAND_ID),
                        eq(CREDENTIAL),
                        any(CommandResultRequest.class)
                )
        ).thenThrow(

                new CommandResultValidationException(
                        "NO_OP acknowledgement must be true"
                )
        );

        ObjectNode body = successfulBody();

        body.putObject("result")
                .put("acknowledged", false);

        assertError(

                mockMvc.perform(
                        request(body.toString())
                ),

                400,
                "INVALID_REQUEST"
        );

        assertServiceInvokedOnce();
    }

    // ========================================================
    // R. Unexpected internal errors — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldPreserveUnexpectedInternalErrors(
            boolean illegalArgument
    ) throws Exception {

        RuntimeException failure =
                illegalArgument

                        ? new IllegalArgumentException(
                                "PRIVATE_INTERNAL_DIAGNOSTIC"
                        )

                        : new IllegalStateException(
                                "PRIVATE_INTERNAL_DIAGNOSTIC"
                        );

        when(
                resultService.reportResult(
                        eq(NODE_ID),
                        eq(COMMAND_ID),
                        eq(CREDENTIAL),
                        any(CommandResultRequest.class)
                )
        ).thenThrow(failure);

        MvcResult result =
                assertError(
                        mockMvc.perform(validRequest()),
                        500,
                        "INTERNAL_ERROR"
                ).andReturn();

        assertFalse(
                result.getResponse()
                        .getContentAsString()
                        .contains(
                                "PRIVATE_INTERNAL_DIAGNOSTIC"
                        )
        );

        assertServiceInvokedOnce();
    }

    // ========================================================
    // S. Safe response path and sanitization — 2 tests
    // ========================================================

    @Test
    void shouldReturnSafeRouteTemplateInErrorResponse()
            throws Exception {

        when(
                resultService.reportResult(
                        eq(NODE_ID),
                        eq(COMMAND_ID),
                        eq(CREDENTIAL),
                        any(CommandResultRequest.class)
                )
        ).thenThrow(

                new CommandResultRejectedException(
                        CommandResultRejectionReason
                                .RESULT_MISMATCH
                )
        );

        MvcResult result =
                assertError(
                        mockMvc.perform(validRequest()),
                        409,
                        "RESULT_MISMATCH"
                )

                        .andExpect(
                                jsonPath("$.path")
                                        .value(ROUTE_TEMPLATE)
                        )

                        .andReturn();

        String body =
                result.getResponse()
                        .getContentAsString();

        assertFalse(
                body.contains(NODE_ID.toString())
        );

        assertFalse(
                body.contains(COMMAND_ID.toString())
        );

        assertServiceInvokedOnce();
    }

    @Test
    void shouldNotExposeSubmittedSecretsOrResultContent()
            throws Exception {

        String privateResult =
                "PRIVATE_EXECUTION_RESULT";

        ObjectNode body = successfulBody();

        body.putObject("result")
                .put("privateData", privateResult);

        when(
                resultService.reportResult(
                        eq(NODE_ID),
                        eq(COMMAND_ID),
                        eq(CREDENTIAL),
                        any(CommandResultRequest.class)
                )
        ).thenThrow(

                new CommandResultValidationException(
                        "Invalid result: "
                                + privateResult
                                + " "
                                + CREDENTIAL
                                + " "
                                + LEASE_TOKEN
                )
        );

        MvcResult result =
                assertError(

                        mockMvc.perform(
                                request(body.toString())
                        ),

                        400,
                        "INVALID_REQUEST"

                ).andReturn();

        String responseBody =
                result.getResponse()
                        .getContentAsString();

        assertAll(
                () -> assertFalse(
                        responseBody.contains(CREDENTIAL)
                ),

                () -> assertFalse(
                        responseBody.contains(LEASE_TOKEN)
                ),

                () -> assertFalse(
                        responseBody.contains(privateResult)
                ),

                () -> assertFalse(
                        responseBody.contains("Invalid result:")
                )
        );

        assertServiceInvokedOnce();
    }
}