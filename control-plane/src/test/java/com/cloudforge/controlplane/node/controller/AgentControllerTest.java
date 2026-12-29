
package com.cloudforge.controlplane.node.controller;

import com.cloudforge.controlplane.audit.service.AuditService;
import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;
import com.cloudforge.controlplane.auth.service.ProjectAccessTokenService;
import com.cloudforge.controlplane.auth.web.BearerCredentialExtractor;
import com.cloudforge.controlplane.auth.web.OperatorTokenVerifier;

import com.cloudforge.controlplane.config.JsonConfiguration;
import com.cloudforge.controlplane.exception.GlobalExceptionHandler;

import com.cloudforge.controlplane.node.dto.NodeHeartbeatRequest;
import com.cloudforge.controlplane.node.dto.NodeHeartbeatResponse;
import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationResponse;

import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;
import com.cloudforge.controlplane.node.exception.NodeRegistrationException;

import com.cloudforge.controlplane.node.service.NodeHeartbeatService;
import com.cloudforge.controlplane.node.service.NodeRegistrationService;

import com.cloudforge.controlplane.security.SecretHasher;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import org.springframework.test.context.bean.override.mockito.MockitoBean;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import static org.mockito.Mockito.*;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;


@WebMvcTest(controllers = AgentController.class)
@Import({
        GlobalExceptionHandler.class,
        BearerCredentialExtractor.class,
        OperatorTokenVerifier.class,
        SecretHasher.class,
        JsonConfiguration.class,
        AgentControllerTest.TestClockConfiguration.class
})
class AgentControllerTest {

    private static final Instant NOW =
            Instant.parse("2026-12-01T10:00:00Z");

    private static final UUID NODE_ID =
            UUID.fromString(
                    "00000000-0000-0000-0000-000000000001"
            );

    // Canonical test-only secrets.
    // Never use these values outside tests.

    private static final String TOKEN =
            "B".repeat(42) + "A";

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String REGISTER_PATH =
            "/api/v1/agents/register";

    private static final String HEARTBEAT_PATH =
            "/api/v1/agents/" + NODE_ID + "/heartbeat";

    private static final String HEARTBEAT_TEMPLATE =
            "/api/v1/agents/{nodeId}/heartbeat";


    @Autowired
    private MockMvc mockMvc;

    /** Required by the audit interceptor, which no agent path uses. */
    @MockitoBean
    private AuditService auditService;

    /** Required by the project interceptor, which no agent path uses. */
    @MockitoBean
    private ProjectAccessTokenService projectAccessTokenService;

    @MockitoBean
    private NodeRegistrationService registrationService;

    @MockitoBean
    private NodeHeartbeatService heartbeatService;


    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfiguration {

        @Bean
        @Primary
        Clock testClock() {

            return Clock.fixed(
                    NOW,
                    ZoneOffset.UTC
            );
        }
    }


    private String registrationJson() {

        return """
                {
                    "enrollmentToken": "%s",
                    "nodeName": "worker-01",
                    "hostname": "worker-host",
                    "platform": "linux",
                    "architecture": "amd64",
                    "agentVersion": "0.1.0",
                    "cpuCapacityMillicores": 4000,
                    "memoryCapacityMib": 8192,
                    "diskCapacityMib": 100000
                }
                """.formatted(TOKEN);
    }


    private String heartbeatJson() {

        return """
                {
                    "registrationEpoch": 1,
                    "sequence": 1,
                    "cpuUsagePercent": 25.5,
                    "memoryUsedMib": 2048,
                    "diskFreeMib": 50000,
                    "runningWorkloads": 3
                }
                """;
    }


    private MockHttpServletRequestBuilder registrationRequest() {

        return post(REGISTER_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .content(registrationJson());
    }


    private MockHttpServletRequestBuilder heartbeatRequest() {

        return post(HEARTBEAT_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + CREDENTIAL
                )
                .content(heartbeatJson());
    }


    private ResultActions assertApiError(
            ResultActions result,
            int expectedStatus,
            String expectedCode,
            String expectedPath
    ) throws Exception {

        return result
                .andExpect(status().is(expectedStatus))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_JSON
                ))
                .andExpect(jsonPath("$.status")
                        .value(expectedStatus))
                .andExpect(jsonPath("$.code")
                        .value(expectedCode))
                .andExpect(jsonPath("$.path")
                        .value(expectedPath))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.credential").doesNotExist())
                .andExpect(jsonPath("$.enrollmentToken").doesNotExist())
                .andExpect(jsonPath("$.stackTrace").doesNotExist())
                .andExpect(content().string(
                        not(containsString(TOKEN))
                ))
                .andExpect(content().string(
                        not(containsString(CREDENTIAL))
                ));
    }


    // Successful requests

    @Test
    void shouldRegisterNode() throws Exception {

        when(registrationService.register(
                any(NodeRegistrationRequest.class)
        )).thenReturn(
                new NodeRegistrationResponse(
                        NODE_ID,
                        "worker-01",
                        NodeStatus.REGISTERING,
                        1L,
                        CREDENTIAL,
                        10,
                        NOW
                )
        );

        mockMvc.perform(registrationRequest())
                .andExpect(status().isCreated())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.nodeId")
                        .value(NODE_ID.toString()))
                .andExpect(jsonPath("$.nodeName")
                        .value("worker-01"))
                .andExpect(jsonPath("$.status")
                        .value("REGISTERING"))
                .andExpect(jsonPath("$.registrationEpoch")
                        .value(1))
                .andExpect(jsonPath("$.credential")
                        .value(CREDENTIAL))
                .andExpect(jsonPath("$.heartbeatIntervalSeconds")
                        .value(10))
                .andExpect(jsonPath("$.registeredAt").exists())
                .andExpect(jsonPath("$.enrollmentToken")
                        .doesNotExist());

        verify(registrationService).register(
                argThat(request ->
                        TOKEN.equals(request.enrollmentToken())
                                && "worker-01".equals(
                                        request.nodeName()
                                )
                )
        );

        verifyNoInteractions(heartbeatService);
    }


    @Test
    void shouldAcceptHeartbeat() throws Exception {

        when(heartbeatService.acceptHeartbeat(
                eq(NODE_ID),
                eq(CREDENTIAL),
                any(NodeHeartbeatRequest.class)
        )).thenReturn(
                new NodeHeartbeatResponse(
                        NODE_ID,
                        1L,
                        1L,
                        NodeStatus.READY,
                        true,
                        10,
                        NOW
                )
        );

        mockMvc.perform(heartbeatRequest())
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.nodeId")
                        .value(NODE_ID.toString()))
                .andExpect(jsonPath("$.registrationEpoch")
                        .value(1))
                .andExpect(jsonPath("$.acceptedSequence")
                        .value(1))
                .andExpect(jsonPath("$.status")
                        .value("READY"))
                .andExpect(jsonPath("$.reconciliationRequired")
                        .value(true))
                .andExpect(jsonPath("$.heartbeatIntervalSeconds")
                        .value(10))
                .andExpect(jsonPath("$.serverTime").exists())
                .andExpect(jsonPath("$.credential").doesNotExist());

        verify(heartbeatService).acceptHeartbeat(
                eq(NODE_ID),
                eq(CREDENTIAL),
                argThat(request ->
                        request.sequence() == 1L
                                && request.registrationEpoch() == 1L
                )
        );
    }


    // Registration exceptions

    @ParameterizedTest
    @CsvSource({
            "INVALID_REQUEST,400,VALIDATION_FAILED",
            "NODE_NAME_CONFLICT,409,NODE_NAME_CONFLICT"
    })
    void shouldMapRegistrationExceptions(
            NodeRegistrationException.Reason reason,
            int expectedStatus,
            String expectedCode
    ) throws Exception {

        when(registrationService.register(
                any(NodeRegistrationRequest.class)
        )).thenThrow(
                new NodeRegistrationException(reason)
        );

        assertApiError(
                mockMvc.perform(registrationRequest()),
                expectedStatus,
                expectedCode,
                REGISTER_PATH
        );
    }


    // Heartbeat exceptions

    @ParameterizedTest
    @CsvSource({
            "INVALID_REQUEST,400,VALIDATION_FAILED",
            "INVALID_RESOURCE_USAGE,400,VALIDATION_FAILED",
            "REGISTRATION_EPOCH_MISMATCH,409,REGISTRATION_EPOCH_MISMATCH",
            "STALE_HEARTBEAT,409,STALE_HEARTBEAT",
            "NODE_NOT_ELIGIBLE,403,ACCESS_DENIED",
            "INVALID_TIMESTAMP,500,INTERNAL_ERROR"
    })
    void shouldMapHeartbeatExceptions(
            NodeHeartbeatException.Reason reason,
            int expectedStatus,
            String expectedCode
    ) throws Exception {

        when(heartbeatService.acceptHeartbeat(
                eq(NODE_ID),
                eq(CREDENTIAL),
                any(NodeHeartbeatRequest.class)
        )).thenThrow(
                new NodeHeartbeatException(reason)
        );

        assertApiError(
                mockMvc.perform(heartbeatRequest()),
                expectedStatus,
                expectedCode,
                HEARTBEAT_TEMPLATE
        );
    }


    // Enrollment token authentication

    @ParameterizedTest
    @EnumSource(
            value = EnrollmentTokenException.Reason.class,
            names = {
                    "INVALID_TOKEN",
                    "TOKEN_EXPIRED",
                    "TOKEN_CONSUMED",
                    "TOKEN_REVOKED"
            }
    )
    void shouldRejectUnavailableEnrollmentToken(
            EnrollmentTokenException.Reason reason
    ) throws Exception {

        when(registrationService.register(
                any(NodeRegistrationRequest.class)
        )).thenThrow(
                new EnrollmentTokenException(reason)
        );

        assertApiError(
                mockMvc.perform(registrationRequest()),
                401,
                "INVALID_ENROLLMENT_TOKEN",
                REGISTER_PATH
        ).andExpect(header().string(
                HttpHeaders.WWW_AUTHENTICATE,
                "CloudForgeEnrollment"
        ));
    }


    // Bearer header validation

    @Test
    void shouldRejectMissingBearerCredential()
            throws Exception {

        var request = post(HEARTBEAT_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(heartbeatJson());

        assertApiError(
                mockMvc.perform(request),
                401,
                "AUTHENTICATION_FAILED",
                HEARTBEAT_TEMPLATE
        ).andExpect(header().string(
                HttpHeaders.WWW_AUTHENTICATE,
                "Bearer"
        ));

        verifyNoInteractions(heartbeatService);
    }


    @ParameterizedTest
    @CsvSource({
            "Basic abc",
            "Bearer invalid"
    })
    void shouldRejectMalformedBearerCredential(
            String authorization
    ) throws Exception {

        var request = post(HEARTBEAT_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .header(
                        HttpHeaders.AUTHORIZATION,
                        authorization
                )
                .content(heartbeatJson());

        assertApiError(
                mockMvc.perform(request),
                401,
                "AUTHENTICATION_FAILED",
                HEARTBEAT_TEMPLATE
        );

        verifyNoInteractions(heartbeatService);
    }


    @Test
    void shouldRejectDuplicateAuthorizationHeaders()
            throws Exception {

        var request = heartbeatRequest()
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + CREDENTIAL
                );

        assertApiError(
                mockMvc.perform(request),
                401,
                "AUTHENTICATION_FAILED",
                HEARTBEAT_TEMPLATE
        );

        verifyNoInteractions(heartbeatService);
    }


    // Service authentication and authorization

    @Test
    void shouldRejectInvalidStoredCredential()
            throws Exception {

        when(heartbeatService.acceptHeartbeat(
                eq(NODE_ID),
                eq(CREDENTIAL),
                any(NodeHeartbeatRequest.class)
        )).thenThrow(
                new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                )
        );

        assertApiError(
                mockMvc.perform(heartbeatRequest()),
                401,
                "AUTHENTICATION_FAILED",
                HEARTBEAT_TEMPLATE
        ).andExpect(header().string(
                HttpHeaders.WWW_AUTHENTICATE,
                "Bearer"
        ));
    }


    @ParameterizedTest
    @EnumSource(NodeAccessDeniedException.Reason.class)
    void shouldRejectUnauthorizedNodeAccess(
            NodeAccessDeniedException.Reason reason
    ) throws Exception {

        when(heartbeatService.acceptHeartbeat(
                eq(NODE_ID),
                eq(CREDENTIAL),
                any(NodeHeartbeatRequest.class)
        )).thenThrow(
                new NodeAccessDeniedException(reason)
        );

        assertApiError(
                mockMvc.perform(heartbeatRequest()),
                403,
                "ACCESS_DENIED",
                HEARTBEAT_TEMPLATE
        );
    }


    // Request validation

    @Test
    void shouldRejectBlankNodeName() throws Exception {

        var request = registrationRequest()
                .content(
                        registrationJson().replace(
                                "\"worker-01\"",
                                "\"\""
                        )
                );

        assertApiError(
                mockMvc.perform(request),
                400,
                "VALIDATION_FAILED",
                REGISTER_PATH
        );

        verifyNoInteractions(registrationService);
    }


    @Test
    void shouldRejectMissingRegistrationCapacity()
            throws Exception {

        var request = registrationRequest()
                .content(
                        registrationJson().replace(
                                "\"cpuCapacityMillicores\": 4000,",
                                ""
                        )
                );

        assertApiError(
                mockMvc.perform(request),
                400,
                "VALIDATION_FAILED",
                REGISTER_PATH
        );

        verifyNoInteractions(registrationService);
    }


    @Test
    void shouldRejectZeroHeartbeatSequence()
            throws Exception {

        var request = heartbeatRequest()
                .content(
                        heartbeatJson().replace(
                                "\"sequence\": 1",
                                "\"sequence\": 0"
                        )
                );

        assertApiError(
                mockMvc.perform(request),
                400,
                "VALIDATION_FAILED",
                HEARTBEAT_TEMPLATE
        );

        verifyNoInteractions(heartbeatService);
    }


    @Test
    void shouldRejectCpuUsageAboveOneHundred()
            throws Exception {

        var request = heartbeatRequest()
                .content(
                        heartbeatJson().replace(
                                "25.5",
                                "101.0"
                        )
                );

        assertApiError(
                mockMvc.perform(request),
                400,
                "VALIDATION_FAILED",
                HEARTBEAT_TEMPLATE
        );

        verifyNoInteractions(heartbeatService);
    }


    // Strict JSON processing

    @ParameterizedTest
    @CsvSource({
            "'{\"sequence\": 1,}'",
            "'{\"unknownProperty\": true}'",
            "'{\"sequence\": 1, \"sequence\": 2}'",
            "'{\"sequence\": \"1\"}'",
            "'{\"sequence\": 1} {}'"
    })
    void shouldRejectInvalidJson(
            String invalidJson
    ) throws Exception {

        var request = heartbeatRequest()
                .content(invalidJson);

        assertApiError(
                mockMvc.perform(request),
                400,
                "INVALID_REQUEST",
                HEARTBEAT_TEMPLATE
        );

        verifyNoInteractions(heartbeatService);
    }


    // HTTP protocol

    @Test
    void shouldRejectInvalidNodeUuid()
            throws Exception {

        var request = post(
                "/api/v1/agents/not-a-uuid/heartbeat"
        )
                .contentType(MediaType.APPLICATION_JSON)
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + CREDENTIAL
                )
                .content(heartbeatJson());

        assertApiError(
                mockMvc.perform(request),
                400,
                "INVALID_REQUEST",
                HEARTBEAT_TEMPLATE
        );

        verifyNoInteractions(heartbeatService);
    }


    @Test
    void shouldRejectUnsupportedContentType()
            throws Exception {

        mockMvc.perform(
                post(REGISTER_PATH)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("invalid")
        )
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code")
                        .value("UNSUPPORTED_MEDIA_TYPE"))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));

        verifyNoInteractions(registrationService);
    }


    @Test
    void shouldRejectUnsupportedResponseType()
            throws Exception {

        mockMvc.perform(
                post(REGISTER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_XML)
                        .content(registrationJson())
        )
                .andExpect(status().isNotAcceptable())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(content().string(""));

        verifyNoInteractions(registrationService);
    }


    @Test
    void shouldRejectUnsupportedHttpMethod()
            throws Exception {

        mockMvc.perform(get(REGISTER_PATH))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code")
                        .value("METHOD_NOT_ALLOWED"))
                .andExpect(header().string(
                        HttpHeaders.ALLOW,
                        containsString("POST")
                ));

        verifyNoInteractions(registrationService);
    }


    // Administrative endpoint isolation

    @Test
    void shouldRefuseNodeListingWithoutOperatorToken()
            throws Exception {

        // ADR-055: the node queries open only to the operator token.
        mockMvc.perform(get("/api/v1/nodes"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(
                registrationService,
                heartbeatService
        );
    }


    @Test
    void shouldRefuseNodeDetailsWithoutOperatorToken()
            throws Exception {

        mockMvc.perform(
                get("/api/v1/nodes/" + NODE_ID)
        ).andExpect(status().isUnauthorized());

        verifyNoInteractions(
                registrationService,
                heartbeatService
        );
    }


    // Unexpected exception sanitization

    @Test
    void shouldNeverExposeSensitiveExceptionDetails()
            throws Exception {

        when(heartbeatService.acceptHeartbeat(
                eq(NODE_ID),
                eq(CREDENTIAL),
                any(NodeHeartbeatRequest.class)
        )).thenThrow(
                new IllegalStateException(
                        "Sensitive database details: "
                                + CREDENTIAL
                )
        );

        assertApiError(
                mockMvc.perform(heartbeatRequest()),
                500,
                "INTERNAL_ERROR",
                HEARTBEAT_TEMPLATE
        )
                .andExpect(jsonPath("$.message")
                        .value(
                                "An unexpected internal error occurred"
                        ))
                .andExpect(content().string(
                        not(containsString(
                                "Sensitive database details"
                        ))
                ));
    }
}
