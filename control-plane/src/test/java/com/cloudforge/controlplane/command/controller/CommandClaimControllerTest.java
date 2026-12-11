package com.cloudforge.controlplane.command.controller;

import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;
import com.cloudforge.controlplane.auth.web.BearerCredentialExtractor;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;
import com.cloudforge.controlplane.command.exception.CommandClaimException;
import com.cloudforge.controlplane.command.service.CommandClaimService;

import com.cloudforge.controlplane.exception.GlobalExceptionHandler;

import com.cloudforge.controlplane.security.SecretHasher;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.Mockito.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;

class CommandClaimControllerTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID COMMAND_ID =
            UUID.randomUUID();

    private static final UUID ATTEMPT_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-11T06:00:00Z");

    private static final String ENDPOINT =
            "/api/v1/agents/" + NODE_ID + "/commands/claim";

    private static final String ROUTE_TEMPLATE =
            "/api/v1/agents/{nodeId}/commands/claim";

    private static final String CREDENTIAL =
            Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(new byte[32]);

    private static final String VALID_BODY =
            "{\"registrationEpoch\":1}";

    private static final CommandClaimRequest REQUEST =
            new CommandClaimRequest(1L);

    private MockMvc mockMvc;

    private CommandClaimService claimService;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {

        claimService =
                mock(CommandClaimService.class);

        objectMapper = new ObjectMapper()
                .findAndRegisterModules()
                .disable(
                        SerializationFeature
                                .WRITE_DATES_AS_TIMESTAMPS
                );

        BearerCredentialExtractor extractor =
                new BearerCredentialExtractor(
                        new SecretHasher()
                );

        CommandClaimController controller =
                new CommandClaimController(
                        claimService,
                        extractor,
                        objectMapper
                );

        GlobalExceptionHandler exceptionHandler =
                new GlobalExceptionHandler(
                        Clock.fixed(
                                NOW,
                                ZoneOffset.UTC
                        )
                );

        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setControllerAdvice(exceptionHandler)
                .setMessageConverters(
                        new org.springframework.http.converter
                                .ByteArrayHttpMessageConverter(),

                        new MappingJackson2HttpMessageConverter(
                                objectMapper
                        )
                )
                .build();
    }

    private MockHttpServletRequestBuilder request(
            String body
    ) {

        return post(ENDPOINT)

                .contentType(
                        MediaType.APPLICATION_JSON
                )

                .accept(
                        MediaType.APPLICATION_JSON
                )

                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + CREDENTIAL
                )

                .content(body);
    }

    private void configureEmptyResult() {

        when(
                claimService.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenReturn(Optional.empty());
    }

    private CommandClaimResponse response() {

        byte[] tokenBytes = new byte[32];

        tokenBytes[0] = 1;

        String leaseToken =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(tokenBytes);

        return new CommandClaimResponse(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                1,
                objectMapper.createObjectNode()
                        .put("message", "HTTP contract test"),
                1,
                3,
                leaseToken,
                NOW,
                NOW.plusSeconds(30),
                NOW.plusSeconds(300)
        );
    }

    // ========================================================
    // B. Successful allocation
    // ========================================================

    @Test
    void shouldReturnAllocatedCommand() throws Exception {

        CommandClaimResponse response =
                response();

        when(
                claimService.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenReturn(Optional.of(response));

        mockMvc.perform(request(VALID_BODY))

                .andExpect(status().isOk())

                .andExpect(
                        content().contentTypeCompatibleWith(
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
                                .value(COMMAND_ID.toString())
                )

                .andExpect(
                        jsonPath("$.attemptId")
                                .value(ATTEMPT_ID.toString())
                )

                .andExpect(
                        jsonPath("$.nodeId")
                                .value(NODE_ID.toString())
                )

                .andExpect(
                        jsonPath("$.registrationEpoch")
                                .value(1)
                )

                .andExpect(
                        jsonPath("$.commandType")
                                .value("NO_OP")
                )

                .andExpect(
                        jsonPath("$.payloadVersion")
                                .value(1)
                )

                .andExpect(
                        jsonPath("$.payload.message")
                                .value("HTTP contract test")
                )

                .andExpect(
                        jsonPath("$.attemptNumber")
                                .value(1)
                )

                .andExpect(
                        jsonPath("$.maxAttempts")
                                .value(3)
                )

                .andExpect(
                        jsonPath("$.leaseToken")
                                .value(response.leaseToken())
                )

                .andExpect(
                        jsonPath("$.claimedAt")
                                .value(NOW.toString())
                )

                .andExpect(
                        jsonPath("$.leaseExpiresAt")
                                .value(
                                        NOW.plusSeconds(30)
                                                .toString()
                                )
                )

                .andExpect(
                        jsonPath("$.commandExpiresAt")
                                .value(
                                        NOW.plusSeconds(300)
                                                .toString()
                                )
                )

                .andExpect(
                        jsonPath("$.leaseTokenHash")
                                .doesNotExist()
                )

                .andExpect(
                        jsonPath("$.credential")
                                .doesNotExist()
                );

        verify(claimService).claim(
                NODE_ID,
                CREDENTIAL,
                REQUEST
        );

        verifyNoMoreInteractions(claimService);
    }

    @Test
    void shouldReturnNoContentForEmptyQueue()
            throws Exception {

        configureEmptyResult();

        mockMvc.perform(request(VALID_BODY))

                .andExpect(status().isNoContent())

                .andExpect(
                        content().string("")
                )

                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                );

        verify(claimService).claim(
                NODE_ID,
                CREDENTIAL,
                REQUEST
        );
    }

    // ========================================================
    // C. Strict request validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "null",
            "[]",
            "1",
            "\"request\"",
            "true",
            "{\"registrationEpoch\":null}",
            "{\"registrationEpoch\":0}",
            "{\"registrationEpoch\":-1}",
            "{\"registrationEpoch\":\"1\"}",
            "{\"registrationEpoch\":1.5}",
            "{\"registrationEpoch\":1.0}",
            "{\"registrationEpoch\":1e0}",
            "{\"registrationEpoch\":true}",
            "{\"registrationEpoch\":false}",
            "{\"registrationEpoch\":[]}",
            "{\"registrationEpoch\":{}}",
            "{\"registrationEpoch\":9223372036854775808}",
            "{\"registrationEpoch\":1,\"extra\":true}",
            "{\"registrationEpoch\":1,\"registrationEpoch\":2}",
            "{\"registrationEpoch\":1,\"registrationEpoch\":1}",
            "{\"registrationEpoch\":1}{}",
            "{\"registrationEpoch\":1} true",
            "{\"registrationEpoch\":1",
            "{\"registrationEpoch\":}",
            "{\"registrationEpoch\":1,}",
            "{registrationEpoch:1}",
            "{\"RegistrationEpoch\":1}",
            " ",
            "\n",
            "\t"
    })
    void shouldRejectInvalidJsonWithoutAllocation(
            String invalidBody
    ) throws Exception {

        mockMvc.perform(request(invalidBody))

                .andExpect(status().isBadRequest())

                .andExpect(
                        jsonPath("$.code")
                                .value("INVALID_REQUEST")
                )

                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                );

        verifyNoInteractions(claimService);
    }

    @Test
    void shouldRejectEmptyRequestBody()
            throws Exception {

        mockMvc.perform(request(""))

                .andExpect(status().isBadRequest())

                .andExpect(
                        jsonPath("$.code")
                                .value("INVALID_REQUEST")
                );

        verifyNoInteractions(claimService);
    }

    @Test
    void shouldAcceptWhitespaceAroundValidJson()
            throws Exception {

        configureEmptyResult();

        mockMvc.perform(
                        request(
                                " \n { \"registrationEpoch\" : 1 } \t"
                        )
                )

                .andExpect(status().isNoContent());

        verify(claimService).claim(
                NODE_ID,
                CREDENTIAL,
                REQUEST
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            2L,
            100L,
            Long.MAX_VALUE
    })
    void shouldAcceptPositiveLongEpoch(
            long epoch
    ) throws Exception {

        CommandClaimRequest expected =
                new CommandClaimRequest(epoch);

        when(
                claimService.claim(
                        NODE_ID,
                        CREDENTIAL,
                        expected
                )
        ).thenReturn(Optional.empty());

        mockMvc.perform(
                        request(
                                "{\"registrationEpoch\":"
                                        + epoch
                                        + "}"
                        )
                )

                .andExpect(status().isNoContent());

        verify(claimService).claim(
                NODE_ID,
                CREDENTIAL,
                expected
        );
    }

    // ========================================================
    // D. Authentication header validation
    // ========================================================

    @Test
    void shouldRejectMissingAuthorizationHeader()
            throws Exception {

        mockMvc.perform(

                        post(ENDPOINT)

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .content(VALID_BODY)
                )

                .andExpect(status().isUnauthorized())

                .andExpect(
                        header().string(
                                HttpHeaders.WWW_AUTHENTICATE,
                                "Bearer"
                        )
                )

                .andExpect(
                        jsonPath("$.code")
                                .value("AUTHENTICATION_FAILED")
                )

                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                );

        verifyNoInteractions(claimService);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "Bearer",
            "Bearer invalid",
            "Basic dGVzdA==",
            "Bearer\tinvalid",
            "Bearer +++++++++++++++++++++++++++++++++++++++++++"
    })
    void shouldRejectMalformedAuthorizationHeader(
            String authorization
    ) throws Exception {

        mockMvc.perform(

                        post(ENDPOINT)

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        authorization
                                )

                                .content(VALID_BODY)
                )

                .andExpect(status().isUnauthorized())

                .andExpect(
                        jsonPath("$.code")
                                .value("AUTHENTICATION_FAILED")
                )

                .andExpect(
                        header().string(
                                HttpHeaders.WWW_AUTHENTICATE,
                                "Bearer"
                        )
                );

        verifyNoInteractions(claimService);
    }

    @Test
    void shouldRejectDuplicateAuthorizationHeaders()
            throws Exception {

        mockMvc.perform(

                        post(ENDPOINT)

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + CREDENTIAL,
                                        "Bearer " + CREDENTIAL
                                )

                                .content(VALID_BODY)
                )

                .andExpect(status().isUnauthorized());

        verifyNoInteractions(claimService);
    }

    @Test
    void shouldAcceptCaseInsensitiveBearerScheme()
            throws Exception {

        configureEmptyResult();

        mockMvc.perform(

                        post(ENDPOINT)

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "bEaReR " + CREDENTIAL
                                )

                                .content(VALID_BODY)
                )

                .andExpect(status().isNoContent());

        verify(claimService).claim(
                NODE_ID,
                CREDENTIAL,
                REQUEST
        );
    }

    // ========================================================
    // E. Service authentication failures
    // ========================================================

    @ParameterizedTest
    @EnumSource(AuthenticationException.Reason.class)
    void shouldMapAuthenticationFailuresToUnauthorized(
            AuthenticationException.Reason reason
    ) throws Exception {

        when(
                claimService.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenThrow(
                new AuthenticationException(reason)
        );

        mockMvc.perform(request(VALID_BODY))

                .andExpect(status().isUnauthorized())

                .andExpect(
                        jsonPath("$.code")
                                .value("AUTHENTICATION_FAILED")
                )

                .andExpect(
                        header().string(
                                HttpHeaders.WWW_AUTHENTICATE,
                                "Bearer"
                        )
                );
    }

    @ParameterizedTest
    @EnumSource(NodeAccessDeniedException.Reason.class)
    void shouldMapAuthorizationFailuresToForbidden(
            NodeAccessDeniedException.Reason reason
    ) throws Exception {

        when(
                claimService.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenThrow(
                new NodeAccessDeniedException(reason)
        );

        mockMvc.perform(request(VALID_BODY))

                .andExpect(status().isForbidden())

                .andExpect(
                        jsonPath("$.code")
                                .value("ACCESS_DENIED")
                )

                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                );
    }

    // ========================================================
    // F. Command claim exception mapping
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "REGISTRATION_EPOCH_MISMATCH,409,REGISTRATION_EPOCH_MISMATCH",
            "NODE_NOT_ELIGIBLE,409,NODE_NOT_ELIGIBLE",
            "NODE_HEARTBEAT_MISSING,409,NODE_HEARTBEAT_MISSING",
            "NODE_HEARTBEAT_STALE,409,NODE_HEARTBEAT_STALE",
            "INVALID_SERVER_TIMESTAMP,500,INTERNAL_ERROR"
    })
    void shouldMapCommandClaimFailures(
            CommandClaimException.Reason reason,
            int expectedStatus,
            String expectedCode
    ) throws Exception {

        when(
                claimService.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenThrow(
                new CommandClaimException(reason)
        );

        mockMvc.perform(request(VALID_BODY))

                .andExpect(
                        status().is(expectedStatus)
                )

                .andExpect(
                        jsonPath("$.status")
                                .value(expectedStatus)
                )

                .andExpect(
                        jsonPath("$.code")
                                .value(expectedCode)
                )

                .andExpect(
                        jsonPath("$.path")
                                .value(ROUTE_TEMPLATE)
                )

                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                );
    }

    // ========================================================
    // G. Framework protocol errors
    // ========================================================

    @Test
    void shouldRejectInvalidNodeUuid()
            throws Exception {

        mockMvc.perform(

                        post(
                                "/api/v1/agents/invalid-uuid/commands/claim"
                        )

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + CREDENTIAL
                                )

                                .content(VALID_BODY)
                )

                .andExpect(status().isBadRequest())

                .andExpect(
                        jsonPath("$.code")
                                .value("INVALID_REQUEST")
                );

        verifyNoInteractions(claimService);
    }

    @Test
    void shouldRejectUnsupportedHttpMethod()
            throws Exception {

        mockMvc.perform(get(ENDPOINT))

                .andExpect(status().isMethodNotAllowed())

                .andExpect(
                        jsonPath("$.code")
                                .value("METHOD_NOT_ALLOWED")
                );

        verifyNoInteractions(claimService);
    }

    @Test
    void shouldRejectUnsupportedRequestMediaType()
            throws Exception {

        mockMvc.perform(

                        post(ENDPOINT)

                                .contentType(
                                        MediaType.TEXT_PLAIN
                                )

                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + CREDENTIAL
                                )

                                .content(VALID_BODY)
                )

                .andExpect(
                        status().isUnsupportedMediaType()
                )

                .andExpect(
                        jsonPath("$.code")
                                .value("UNSUPPORTED_MEDIA_TYPE")
                );

        verifyNoInteractions(claimService);
    }

    @Test
    void shouldRejectUnsupportedResponseMediaType()
            throws Exception {

        mockMvc.perform(

                        post(ENDPOINT)

                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )

                                .accept(
                                        MediaType.APPLICATION_XML
                                )

                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + CREDENTIAL
                                )

                                .content(VALID_BODY)
                )

                .andExpect(status().isNotAcceptable())

                .andExpect(content().string(""))

                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                );

        verifyNoInteractions(claimService);
    }

    // ========================================================
    // H. Sensitive error response protection
    // ========================================================

    @Test
    void shouldSanitizeUnexpectedServerFailure()
            throws Exception {

        String sensitiveMessage =
                "private-database-failure-" + CREDENTIAL;

        when(
                claimService.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenThrow(
                new IllegalStateException(
                        sensitiveMessage
                )
        );

        String responseBody =
                mockMvc.perform(request(VALID_BODY))

                        .andExpect(
                                status().isInternalServerError()
                        )

                        .andExpect(
                                jsonPath("$.code")
                                        .value("INTERNAL_ERROR")
                        )

                        .andExpect(
                                jsonPath("$.message")
                                        .value(
                                                "An unexpected internal error occurred"
                                        )
                        )

                        .andExpect(
                                header().string(
                                        HttpHeaders.CACHE_CONTROL,
                                        "no-store"
                                )
                        )

                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertFalse(
                responseBody.contains(CREDENTIAL)
        );

        assertFalse(
                responseBody.contains(sensitiveMessage)
        );

        assertFalse(
                responseBody.contains(
                        "IllegalStateException"
                )
        );
    }

    @Test
    void shouldNotReflectMalformedRequestContent()
            throws Exception {

        String sensitiveValue =
                "private-test-request-value";

        String responseBody =
                mockMvc.perform(

                                request(
                                        "{\"registrationEpoch\":\""
                                                + sensitiveValue
                                                + "\"}"
                                )
                        )

                        .andExpect(status().isBadRequest())

                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertFalse(
                responseBody.contains(sensitiveValue)
        );

        assertFalse(
                responseBody.contains(CREDENTIAL)
        );

        verifyNoInteractions(claimService);
    }

    // ============================================================
// I. Request body size and security boundaries
// ============================================================

private static final int REQUEST_BODY_LIMIT = 1024;

private String paddedRequest(int targetBytes) {

    int originalSize = VALID_BODY
            .getBytes(StandardCharsets.UTF_8)
            .length;

    if (targetBytes < originalSize) {

        throw new IllegalArgumentException(
                "Target size is too small"
        );
    }

    return VALID_BODY
            + " ".repeat(targetBytes - originalSize);
}

@ParameterizedTest
@ValueSource(ints = {
        128,
        512,
        1023,
        1024
})
void shouldAcceptValidRequestWithinSizeLimit(
        int bodySize
) throws Exception {

    configureEmptyResult();

    String body = paddedRequest(bodySize);

    assertEquals(
            bodySize,
            body.getBytes(StandardCharsets.UTF_8).length
    );

    mockMvc.perform(request(body))

            .andExpect(status().isNoContent())

            .andExpect(content().string(""))

            .andExpect(
                    header().string(
                            HttpHeaders.CACHE_CONTROL,
                            "no-store"
                    )
            );

    verify(claimService).claim(
            NODE_ID,
            CREDENTIAL,
            REQUEST
    );
}

@ParameterizedTest
@ValueSource(ints = {
        1025,
        2048,
        4096,
        1048576
})
void shouldRejectOversizedRequestBody(
        int bodySize
) throws Exception {

    mockMvc.perform(
                    request(
                            paddedRequest(bodySize)
                    )
            )

            .andExpect(status().is(413))

            .andExpect(
                    jsonPath("$.status")
                            .value(413)
            )

            .andExpect(
                    jsonPath("$.code")
                            .value("PAYLOAD_TOO_LARGE")
            )

            .andExpect(
                    header().string(
                            HttpHeaders.CACHE_CONTROL,
                            "no-store"
                    )
            );

    verifyNoInteractions(claimService);
}

@Test
void shouldRejectOversizedMalformedJson()
        throws Exception {

    String oversizedBody =
            "x".repeat(REQUEST_BODY_LIMIT + 1);

    mockMvc.perform(request(oversizedBody))

            .andExpect(status().is(413))

            .andExpect(
                    jsonPath("$.code")
                            .value("PAYLOAD_TOO_LARGE")
            );

    verifyNoInteractions(claimService);
}

@Test
void shouldRejectUnauthorizedOversizedRequest()
        throws Exception {

    mockMvc.perform(

                    post(ENDPOINT)

                            .contentType(
                                    MediaType.APPLICATION_JSON
                            )

                            .content(
                                    paddedRequest(4096)
                            )
            )

            .andExpect(status().isUnauthorized())

            .andExpect(
                    jsonPath("$.code")
                            .value("AUTHENTICATION_FAILED")
            )

            .andExpect(
                    header().string(
                            HttpHeaders.WWW_AUTHENTICATE,
                            "Bearer"
                    )
            );

    verifyNoInteractions(claimService);
}

// ============================================================
// J. Direct bounded stream verification
// ============================================================

private CommandClaimController newController() {

    return new CommandClaimController(
            claimService,
            new BearerCredentialExtractor(
                    new SecretHasher()
            ),
            objectMapper
    );
}

private MockHttpServletRequest servletRequest(
        String body
) {

    MockHttpServletRequest request =
            new MockHttpServletRequest();

    request.setMethod("POST");

    request.setRequestURI(ENDPOINT);

    request.setContentType(
            MediaType.APPLICATION_JSON_VALUE
    );

    request.addHeader(
            HttpHeaders.AUTHORIZATION,
            "Bearer " + CREDENTIAL
    );

    request.setContent(
            body.getBytes(StandardCharsets.UTF_8)
    );

    return request;
}

@Test
void shouldRejectOversizedDeclaredLengthBeforeReading()
        throws Exception {

    HttpServletRequest request =
            spy(servletRequest(VALID_BODY));

    doReturn(4096L)
            .when(request)
            .getContentLengthLong();

    ResponseStatusException exception =
            assertThrows(
                    ResponseStatusException.class,
                    () -> newController().claim(
                            NODE_ID,
                            request
                    )
            );

    assertEquals(
            413,
            exception.getStatusCode().value()
    );

    verify(request, never()).getInputStream();

    verifyNoInteractions(claimService);
}

@ParameterizedTest
@ValueSource(ints = {
        128,
        1024
})
void shouldAcceptUnknownContentLengthWithinLimit(
        int bodySize
) {

    configureEmptyResult();

    HttpServletRequest request =
            spy(
                    servletRequest(
                            paddedRequest(bodySize)
                    )
            );

    doReturn(-1L)
            .when(request)
            .getContentLengthLong();

    var response =
            newController().claim(
                    NODE_ID,
                    request
            );

    assertEquals(
            204,
            response.getStatusCode().value()
    );

    verify(claimService).claim(
            NODE_ID,
            CREDENTIAL,
            REQUEST
    );
}

@ParameterizedTest
@ValueSource(ints = {
        1025,
        4096,
        1048576
})
void shouldRejectUnknownContentLengthExceedingLimit(
        int bodySize
) throws Exception {

    HttpServletRequest request =
            spy(
                    servletRequest(
                            paddedRequest(bodySize)
                    )
            );

    doReturn(-1L)
            .when(request)
            .getContentLengthLong();

    ServletInputStream stream =
            spy(request.getInputStream());

    doReturn(stream)
            .when(request)
            .getInputStream();

    ResponseStatusException exception =
            assertThrows(
                    ResponseStatusException.class,
                    () -> newController().claim(
                            NODE_ID,
                            request
                    )
            );

    assertEquals(
            413,
            exception.getStatusCode().value()
    );

    verify(stream).readNBytes(
            REQUEST_BODY_LIMIT + 1
    );

    verifyNoInteractions(claimService);
}

@Test
void shouldEnforceActualSizeWhenDeclaredLengthIsSmaller()
        throws Exception {

    HttpServletRequest request =
            spy(
                    servletRequest(
                            paddedRequest(4096)
                    )
            );

    doReturn(128L)
            .when(request)
            .getContentLengthLong();

    ResponseStatusException exception =
            assertThrows(
                    ResponseStatusException.class,
                    () -> newController().claim(
                            NODE_ID,
                            request
                    )
            );

    assertEquals(
            413,
            exception.getStatusCode().value()
    );

    verifyNoInteractions(claimService);
}

@Test
void shouldNotReadBodyWhenAuthenticationHeaderIsMissing()
        throws Exception {

    MockHttpServletRequest request =
            spy(new MockHttpServletRequest());

    request.setContent(
            paddedRequest(4096)
                    .getBytes(StandardCharsets.UTF_8)
    );

    AuthenticationException exception =
            assertThrows(
                    AuthenticationException.class,
                    () -> newController().claim(
                            NODE_ID,
                            request
                    )
            );

    assertEquals(
            AuthenticationException.Reason.MISSING_CREDENTIAL,
            exception.getReason()
    );

    verify(request, never()).getInputStream();

    verifyNoInteractions(claimService);
}

}