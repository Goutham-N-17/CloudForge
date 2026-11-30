
package com.cloudforge.controlplane.exception;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;

import jakarta.validation.Valid;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.constraints.NotBlank;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerMapping;

import org.springframework.web.method.annotation.HandlerMethodValidationException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GlobalExceptionHandlerTest {

    private static final Instant NOW =
            Instant.parse("2026-11-30T08:00:00Z");

    private static final String BASE_PATH =
            "/test/errors";

    private static final String SENSITIVE_VALUE =
            "TEST_ONLY_SENSITIVE_VALUE_123";

    private MockMvc mockMvc;

    private GlobalExceptionHandler exceptionHandler;


    // ==========================================
    // Test initialization
    // ==========================================

    @BeforeEach
    void setUp() {

        Clock fixedClock =
                Clock.fixed(NOW, ZoneOffset.UTC);

        exceptionHandler =
                new GlobalExceptionHandler(fixedClock);

        ObjectMapper mapper =
                new ObjectMapper()
                        .registerModule(new JavaTimeModule())
                        .disable(
                                SerializationFeature
                                        .WRITE_DATES_AS_TIMESTAMPS
                        );

        mockMvc = MockMvcBuilders
                .standaloneSetup(new ErrorTestController())
                .setControllerAdvice(exceptionHandler)
                .setMessageConverters(
                        new MappingJackson2HttpMessageConverter(
                                mapper
                        )
                )
                .build();
    }


    // ==========================================
    // Common response assertions
    // ==========================================

    private ResultActions assertError(
            MockHttpServletRequestBuilder request,
            int expectedStatus,
            String expectedCode,
            String expectedMessage,
            String expectedPath
    ) throws Exception {

        return mockMvc.perform(
                        request.accept(
                                MediaType.APPLICATION_JSON
                        )
                )
                .andExpect(
                        status().is(expectedStatus)
                )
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
                        jsonPath("$.length()").value(5)
                )
                .andExpect(
                        jsonPath("$.timestamp")
                                .value(NOW.toString())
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
                        jsonPath("$.message")
                                .value(expectedMessage)
                )
                .andExpect(
                        jsonPath("$.path")
                                .value(expectedPath)
                )
                .andExpect(
                        content().string(
                                not(
                                        containsString(
                                                SENSITIVE_VALUE
                                        )
                                )
                        )
                );
    }


    // ==========================================
    // Node authentication — 3 tests
    // ==========================================

    @ParameterizedTest
    @EnumSource(AuthenticationException.Reason.class)
    void shouldMapAuthenticationFailures(
            AuthenticationException.Reason reason
    ) throws Exception {

        assertError(
                get(
                        BASE_PATH + "/authentication/{reason}",
                        reason.name()
                ).param(
                        "credential",
                        SENSITIVE_VALUE
                ),
                401,
                "AUTHENTICATION_FAILED",
                "Node authentication failed",
                BASE_PATH + "/authentication/{reason}"
        )
        .andExpect(
                header().string(
                        HttpHeaders.WWW_AUTHENTICATE,
                        "Bearer"
                )
        )
        .andExpect(
                content().string(
                        not(
                                containsString(reason.name())
                        )
                )
        );
    }


    // ==========================================
    // Node authorization — 3 tests
    // ==========================================

    @ParameterizedTest
    @EnumSource(NodeAccessDeniedException.Reason.class)
    void shouldMapAccessDenialFailures(
            NodeAccessDeniedException.Reason reason
    ) throws Exception {

        assertError(
                get(
                        BASE_PATH + "/authorization/{reason}",
                        reason.name()
                ),
                403,
                "ACCESS_DENIED",
                "Node access denied",
                BASE_PATH + "/authorization/{reason}"
        )
        .andExpect(
                header().doesNotExist(
                        HttpHeaders.WWW_AUTHENTICATE
                )
        )
        .andExpect(
                content().string(
                        not(
                                containsString(reason.name())
                        )
                )
        );
    }


    // ==========================================
    // Enrollment tokens — 8 tests
    // ==========================================

    @ParameterizedTest
    @EnumSource(EnrollmentTokenException.Reason.class)
    void shouldMapEnrollmentTokenFailures(
            EnrollmentTokenException.Reason reason
    ) throws Exception {

        MockHttpServletRequestBuilder request =
                get(
                        BASE_PATH + "/enrollment/{reason}",
                        reason.name()
                );

        String path =
                BASE_PATH + "/enrollment/{reason}";

        switch (reason) {

            case INVALID_TOKEN,
                 TOKEN_EXPIRED,
                 TOKEN_CONSUMED,
                 TOKEN_REVOKED ->

                    assertError(
                            request,
                            401,
                            "INVALID_ENROLLMENT_TOKEN",
                            "Enrollment token is invalid or unavailable",
                            path
                    )
                    .andExpect(
                            header().string(
                                    HttpHeaders.WWW_AUTHENTICATE,
                                    "CloudForgeEnrollment"
                            )
                    );

            case INVALID_LIFETIME,
                 INVALID_DESCRIPTION ->

                    assertError(
                            request,
                            400,
                            "VALIDATION_FAILED",
                            "Enrollment token parameters are invalid",
                            path
                    )
                    .andExpect(
                            header().doesNotExist(
                                    HttpHeaders.WWW_AUTHENTICATE
                            )
                    );

            case TOKEN_NOT_FOUND ->

                    assertError(
                            request,
                            404,
                            "RESOURCE_NOT_FOUND",
                            "Enrollment token was not found",
                            path
                    );

            case REVOCATION_NOT_ALLOWED ->

                    assertError(
                            request,
                            409,
                            "RESOURCE_CONFLICT",
                            "Enrollment token cannot be revoked",
                            path
                    );
        }
    }


    // ==========================================
    // Credential management — 6 tests
    // ==========================================

    @ParameterizedTest
    @EnumSource(CredentialConflictException.Reason.class)
    void shouldMapCredentialManagementFailures(
            CredentialConflictException.Reason reason
    ) throws Exception {

        MockHttpServletRequestBuilder request =
                get(
                        BASE_PATH + "/credential/{reason}",
                        reason.name()
                );

        String path =
                BASE_PATH + "/credential/{reason}";

        switch (reason) {

            case NODE_NOT_FOUND ->

                    assertError(
                            request,
                            404,
                            "RESOURCE_NOT_FOUND",
                            "Node was not found",
                            path
                    );

            case NODE_NOT_ELIGIBLE,
                 ACTIVE_CREDENTIAL_EXISTS,
                 ACTIVE_CREDENTIAL_NOT_FOUND ->

                    assertError(
                            request,
                            409,
                            "CREDENTIAL_CONFLICT",
                            "Credential operation conflicts with the current state",
                            path
                    );

            case INVALID_REVOCATION_REASON ->

                    assertError(
                            request,
                            400,
                            "VALIDATION_FAILED",
                            "Credential revocation reason is invalid",
                            path
                    );

            case INVALID_CREDENTIAL_TIMESTAMP ->

                    assertError(
                            request,
                            500,
                            "INTERNAL_ERROR",
                            "An unexpected internal error occurred",
                            path
                    );
        }
    }


    // ==========================================
    // Invalid HTTP requests — 7 tests
    // ==========================================

    @Test
    void shouldRejectMalformedJson()
            throws Exception {

        assertError(
                post(BASE_PATH + "/body")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                "{\"name\":\""
                                        + SENSITIVE_VALUE
                        ),
                400,
                "INVALID_REQUEST",
                "The request is invalid",
                BASE_PATH + "/body"
        );
    }


    @Test
    void shouldRejectInvalidRequestBody()
            throws Exception {

        assertError(
                post(BASE_PATH + "/body")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                "{\"name\":\" \"}"
                        ),
                400,
                "VALIDATION_FAILED",
                "Request validation failed",
                BASE_PATH + "/body"
        );
    }


    @Test
    void shouldRejectMissingRequestParameter()
            throws Exception {

        assertError(
                get(BASE_PATH + "/parameter"),
                400,
                "INVALID_REQUEST",
                "The request is invalid",
                BASE_PATH + "/parameter"
        );
    }


    @Test
    void shouldRejectMissingRequestHeader()
            throws Exception {

        assertError(
                get(BASE_PATH + "/header"),
                400,
                "INVALID_REQUEST",
                "The request is invalid",
                BASE_PATH + "/header"
        );
    }


    @Test
    void shouldRejectInvalidUuid()
            throws Exception {

        assertError(
                get(
                        BASE_PATH + "/node/{nodeId}",
                        SENSITIVE_VALUE
                ),
                400,
                "INVALID_REQUEST",
                "The request is invalid",
                BASE_PATH + "/node/{nodeId}"
        );
    }


    @Test
    void shouldMapMethodInputValidation() {

        HandlerMethodValidationException exception =
                mock(HandlerMethodValidationException.class);

        when(exception.isForReturnValue())
                .thenReturn(false);

        MockHttpServletRequest request =
                new MockHttpServletRequest();

        request.setAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                BASE_PATH + "/validation"
        );

        var response =
                exceptionHandler.handleMethodValidation(
                        exception,
                        request
                );

        assertEquals(
                400,
                response.getStatusCode().value()
        );

        assertNotNull(response.getBody());

        assertEquals(
                "VALIDATION_FAILED",
                response.getBody().code()
        );
    }


    @Test
    void shouldMapMethodReturnValueValidationToServerError() {

        HandlerMethodValidationException exception =
                mock(HandlerMethodValidationException.class);

        when(exception.isForReturnValue())
                .thenReturn(true);

        MockHttpServletRequest request =
                new MockHttpServletRequest();

        var response =
                exceptionHandler.handleMethodValidation(
                        exception,
                        request
                );

        assertEquals(
                500,
                response.getStatusCode().value()
        );

        assertNotNull(response.getBody());

        assertEquals(
                "INTERNAL_ERROR",
                response.getBody().code()
        );

        assertEquals(
                "An unexpected internal error occurred",
                response.getBody().message()
        );
    }


    // ==========================================
    // Framework and unexpected errors — 7 tests
    // ==========================================

    @Test
    void shouldHideUnexpectedExceptionDetails()
            throws Exception {

        assertError(
                get(
                        BASE_PATH + "/unexpected/{value}",
                        SENSITIVE_VALUE
                ),
                500,
                "INTERNAL_ERROR",
                "An unexpected internal error occurred",
                BASE_PATH + "/unexpected/{value}"
        )
        .andExpect(
                content().string(
                        not(
                                containsString(
                                        "IllegalStateException"
                                )
                        )
                )
        );
    }


    @Test
    void shouldHideInternalConstraintViolationDetails()
            throws Exception {

        assertError(
                get(BASE_PATH + "/constraint"),
                500,
                "INTERNAL_ERROR",
                "An unexpected internal error occurred",
                BASE_PATH + "/constraint"
        );
    }


    @Test
    void shouldPreserveNotFoundStatus()
            throws Exception {

        assertError(
                get(BASE_PATH + "/not-found"),
                404,
                "RESOURCE_NOT_FOUND",
                "The requested resource was not found",
                BASE_PATH + "/not-found"
        );
    }


    @Test
    void shouldPreserveMethodNotAllowedStatus()
            throws Exception {

        mockMvc.perform(
                        put(BASE_PATH + "/parameter")
                                .accept(
                                        MediaType.APPLICATION_JSON
                                )
                )
                .andExpect(status().isMethodNotAllowed())
                .andExpect(
                        header().string(
                                HttpHeaders.ALLOW,
                                containsString("GET")
                        )
                )
                .andExpect(
                        jsonPath("$.code")
                                .value("METHOD_NOT_ALLOWED")
                );
    }


    @Test
    void shouldPreserveUnsupportedMediaTypeStatus()
            throws Exception {

        mockMvc.perform(
                        post(BASE_PATH + "/body")
                                .contentType(
                                        MediaType.TEXT_PLAIN
                                )
                                .accept(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(SENSITIVE_VALUE)
                )
                .andExpect(
                        status().isUnsupportedMediaType()
                )
                .andExpect(
                        jsonPath("$.code")
                                .value("UNSUPPORTED_MEDIA_TYPE")
                )
                .andExpect(
                        content().string(
                                not(
                                        containsString(
                                                SENSITIVE_VALUE
                                        )
                                )
                        )
                );
    }


    @Test
    void shouldPreserveNotAcceptableStatus()
            throws Exception {

        mockMvc.perform(
                        get(BASE_PATH + "/parameter")
                                .param("count", "1")
                                .accept(
                                        MediaType.TEXT_PLAIN
                                )
                )
                .andExpect(
                        status().isNotAcceptable()
                );
    }


    @Test
    void shouldPreserveServiceUnavailableStatus()
            throws Exception {

        assertError(
                get(BASE_PATH + "/unavailable"),
                503,
                "INTERNAL_ERROR",
                "An unexpected internal error occurred",
                BASE_PATH + "/unavailable"
        );
    }


    // ==========================================
    // Request path safety — 2 tests
    // ==========================================

    @Test
    void shouldUseFallbackWhenRoutePatternIsMissing() {

        MockHttpServletRequest request =
                new MockHttpServletRequest(
                        "GET",
                        "/" + SENSITIVE_VALUE
                );

        var response =
                exceptionHandler.handleAuthentication(
                        new AuthenticationException(
                                AuthenticationException.Reason
                                        .INVALID_CREDENTIAL
                        ),
                        request
                );

        assertNotNull(response.getBody());

        assertEquals(
                "/",
                response.getBody().path()
        );
    }


    @Test
    void shouldRejectUnsafeRoutePattern() {

        MockHttpServletRequest request =
                new MockHttpServletRequest();

        request.setAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                "/api/test?credential=" + SENSITIVE_VALUE
        );

        var response =
                exceptionHandler.handleAuthentication(
                        new AuthenticationException(
                                AuthenticationException.Reason
                                        .INVALID_CREDENTIAL
                        ),
                        request
                );

        assertNotNull(response.getBody());

        assertEquals(
                "/",
                response.getBody().path()
        );
    }


    // ==========================================
    // Test-only request DTO
    // ==========================================

    public record TestRequest(

            @NotBlank
            String name

    ) {}


    // ==========================================
    // Test-only controller
    // ==========================================

    @RestController
    @RequestMapping(
            value = BASE_PATH,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public static class ErrorTestController {


        @GetMapping("/authentication/{reason}")
        public void authentication(

                @PathVariable("reason")
                AuthenticationException.Reason reason

        ) {

            throw new AuthenticationException(reason);
        }


        @GetMapping("/authorization/{reason}")
        public void authorization(

                @PathVariable("reason")
                NodeAccessDeniedException.Reason reason

        ) {

            throw new NodeAccessDeniedException(reason);
        }


        @GetMapping("/enrollment/{reason}")
        public void enrollment(

                @PathVariable("reason")
                EnrollmentTokenException.Reason reason

        ) {

            throw new EnrollmentTokenException(reason);
        }


        @GetMapping("/credential/{reason}")
        public void credential(

                @PathVariable("reason")
                CredentialConflictException.Reason reason

        ) {

            throw new CredentialConflictException(reason);
        }


        @PostMapping(
                value = "/body",
                consumes = MediaType.APPLICATION_JSON_VALUE
        )
        public TestRequest requestBody(

                @Valid
                @RequestBody
                TestRequest request

        ) {

            return request;
        }


        @GetMapping("/parameter")
        public int requestParameter(

                @RequestParam("count")
                int count

        ) {

            return count;
        }


        @GetMapping("/header")
        public String requestHeader(

                @RequestHeader("X-Required-Header")
                String header

        ) {

            return header;
        }


        @GetMapping("/node/{nodeId}")
        public UUID node(

                @PathVariable("nodeId")
                UUID nodeId

        ) {

            return nodeId;
        }


        @GetMapping("/unexpected/{value}")
        public void unexpected(

                @PathVariable("value")
                String value

        ) {

            throw new IllegalStateException(
                    "Internal exception: " + value
            );
        }


        @GetMapping("/constraint")
        public void constraint() {

            throw new ConstraintViolationException(
                    SENSITIVE_VALUE,
                    Set.of()
            );
        }


        @GetMapping("/not-found")
        public void notFound() {

            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    SENSITIVE_VALUE
            );
        }


        @GetMapping("/unavailable")
        public void unavailable() {

            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    SENSITIVE_VALUE
            );
        }
    }
}
