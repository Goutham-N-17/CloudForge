
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.cloudforge.controlplane.config.NodeProperties;

import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationResponse;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.exception.NodeRegistrationException;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NodeRegistrationServiceTest {

    private static final String ENROLLMENT_TOKEN =
            "A".repeat(43);

    private static final String NODE_CREDENTIAL =
            "B".repeat(42) + "A";

    private static final String NODE_NAME_CONSTRAINT =
            "uq_nodes_node_name";

    private static final UUID NODE_ID =
            UUID.fromString(
                    "123e4567-e89b-42d3-a456-426614174000"
            );

    private static final UUID CREDENTIAL_ID =
            UUID.fromString(
                    "223e4567-e89b-42d3-a456-426614174000"
            );

    private static final Instant NOW =
            Instant.parse("2026-11-30T14:30:00.123456789Z");

    private static final Instant EXPECTED_TIMESTAMP =
            NOW.truncatedTo(ChronoUnit.MICROS);

    private static ValidatorFactory validatorFactory;

    private NodeRepository nodeRepository;

    private EnrollmentTokenService enrollmentTokenService;

    private NodeCredentialService nodeCredentialService;

    private EnrollmentToken lockedToken;

    private Node persistedNode;

    private IssuedNodeCredential issuedCredential;

    private NodeRegistrationService service;


    @BeforeAll
    static void initializeValidator() {

        validatorFactory =
                Validation.buildDefaultValidatorFactory();
    }


    @AfterAll
    static void closeValidator() {

        validatorFactory.close();
    }


    @BeforeEach
    void setUp() {

        nodeRepository =
                mock(NodeRepository.class);

        enrollmentTokenService =
                mock(EnrollmentTokenService.class);

        nodeCredentialService =
                mock(NodeCredentialService.class);

        lockedToken =
                mock(EnrollmentToken.class);

        persistedNode =
                mock(Node.class);

        issuedCredential =
                new IssuedNodeCredential(
                        CREDENTIAL_ID,
                        NODE_ID,
                        NODE_CREDENTIAL,
                        EXPECTED_TIMESTAMP
                );

        service = createService(
                new NodeProperties(10, 30, 60, 60)
        );
    }


    private NodeRegistrationService createService(
            NodeProperties properties
    ) {

        return new NodeRegistrationService(
                nodeRepository,
                enrollmentTokenService,
                nodeCredentialService,
                properties,
                validatorFactory.getValidator(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }


    private NodeRegistrationRequest requestWithName(
            String nodeName
    ) {

        return new NodeRegistrationRequest(
                ENROLLMENT_TOKEN,
                nodeName,
                "worker-host",
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                4096L,
                51200L
        );
    }


    private NodeRegistrationRequest validRequest() {

        return requestWithName("worker-01");
    }


    private void arrangeSuccessfulRegistration() {

        when(enrollmentTokenService.lockUsableToken(
                ENROLLMENT_TOKEN
        )).thenReturn(lockedToken);

        when(nodeRepository.existsByNodeName(
                "worker-01"
        )).thenReturn(false);

        when(nodeRepository.saveAndFlush(
                any(Node.class)
        )).thenReturn(persistedNode);

        when(persistedNode.getId())
                .thenReturn(NODE_ID);

        when(persistedNode.getNodeName())
                .thenReturn("worker-01");

        when(persistedNode.getStatus())
                .thenReturn(NodeStatus.REGISTERING);

        when(persistedNode.getRegistrationEpoch())
                .thenReturn(1L);

        when(persistedNode.getCreatedAt())
                .thenReturn(EXPECTED_TIMESTAMP);

        when(nodeCredentialService.issueInitialCredential(
                persistedNode
        )).thenReturn(issuedCredential);
    }


    private DataIntegrityViolationException
            databaseConstraintFailure(
                    String sqlState,
                    String constraintName
            ) {

        SQLException sqlException =
                new SQLException(
                        "Simulated database constraint failure",
                        sqlState
                );

        ConstraintViolationException hibernateException =
                new ConstraintViolationException(
                        "Simulated Hibernate constraint failure",
                        sqlException,
                        constraintName
                );

        return new DataIntegrityViolationException(
                "Simulated persistence failure",
                hibernateException
        );
    }


    // ==========================================
    // Successful registration
    // ==========================================

    @Test
    void shouldRegisterNodeSuccessfully() {

        arrangeSuccessfulRegistration();

        NodeRegistrationResponse response =
                service.register(validRequest());

        assertAll(
                () -> assertEquals(
                        NODE_ID,
                        response.nodeId()
                ),

                () -> assertEquals(
                        "worker-01",
                        response.nodeName()
                ),

                () -> assertEquals(
                        NodeStatus.REGISTERING,
                        response.status()
                ),

                () -> assertEquals(
                        1L,
                        response.registrationEpoch()
                ),

                () -> assertEquals(
                        NODE_CREDENTIAL,
                        response.credential()
                ),

                () -> assertEquals(
                        10,
                        response.heartbeatIntervalSeconds()
                ),

                () -> assertEquals(
                        EXPECTED_TIMESTAMP,
                        response.registeredAt()
                )
        );
    }


    @Test
    void shouldExecuteDependenciesInCorrectOrder() {

        arrangeSuccessfulRegistration();

        service.register(validRequest());

        InOrder order = inOrder(
                enrollmentTokenService,
                nodeRepository,
                nodeCredentialService
        );

        order.verify(enrollmentTokenService)
                .lockUsableToken(ENROLLMENT_TOKEN);

        order.verify(nodeRepository)
                .existsByNodeName("worker-01");

        order.verify(nodeRepository)
                .saveAndFlush(any(Node.class));

        order.verify(enrollmentTokenService)
                .consumeLockedToken(
                        lockedToken,
                        persistedNode
                );

        order.verify(nodeCredentialService)
                .issueInitialCredential(persistedNode);

        order.verifyNoMoreInteractions();
    }


    @Test
    void shouldCreateNodeWithExpectedMetadata() {

        arrangeSuccessfulRegistration();

        service.register(validRequest());

        ArgumentCaptor<Node> captor =
                ArgumentCaptor.forClass(Node.class);

        verify(nodeRepository)
                .saveAndFlush(captor.capture());

        Node node = captor.getValue();

        assertAll(
                () -> assertEquals(
                        "worker-01",
                        node.getNodeName()
                ),

                () -> assertEquals(
                        "worker-host",
                        node.getHostname()
                ),

                () -> assertEquals(
                        "linux",
                        node.getPlatform()
                ),

                () -> assertEquals(
                        "amd64",
                        node.getArchitecture()
                ),

                () -> assertEquals(
                        "Ubuntu 24.04",
                        node.getOsVersion()
                ),

                () -> assertEquals(
                        "0.1.0",
                        node.getAgentVersion()
                ),

                () -> assertEquals(
                        4000,
                        node.getCpuCapacityMillicores()
                ),

                () -> assertEquals(
                        4096L,
                        node.getMemoryCapacityMib()
                ),

                () -> assertEquals(
                        51200L,
                        node.getDiskCapacityMib().longValue()
                )
        );
    }


    @Test
    void shouldInitializeSafeNodeLifecycleState() {

        arrangeSuccessfulRegistration();

        service.register(validRequest());

        ArgumentCaptor<Node> captor =
                ArgumentCaptor.forClass(Node.class);

        verify(nodeRepository)
                .saveAndFlush(captor.capture());

        Node node = captor.getValue();

        assertEquals(
                NodeStatus.REGISTERING,
                node.getStatus()
        );

        assertEquals(
                1L,
                node.getRegistrationEpoch()
        );

        assertEquals(
                0L,
                node.getLastHeartbeatSequence()
        );

        assertNull(node.getLastHeartbeatAt());

        assertTrue(node.isReconciliationRequired());

        assertFalse(node.isSchedulable());
    }


    @Test
    void shouldUseServerControlledMicrosecondTimestamp() {

        arrangeSuccessfulRegistration();

        service.register(validRequest());

        ArgumentCaptor<Node> captor =
                ArgumentCaptor.forClass(Node.class);

        verify(nodeRepository)
                .saveAndFlush(captor.capture());

        Node node = captor.getValue();

        assertEquals(
                EXPECTED_TIMESTAMP,
                node.getCreatedAt()
        );

        assertEquals(
                EXPECTED_TIMESTAMP,
                node.getUpdatedAt()
        );

        assertEquals(
                EXPECTED_TIMESTAMP,
                node.getStatusChangedAt()
        );
    }


    @Test
    void shouldUseConfiguredHeartbeatInterval() {

        arrangeSuccessfulRegistration();

        service = createService(
                new NodeProperties(5, 20, 45, 60)
        );

        var response = service.register(validRequest());

        assertEquals(
                5,
                response.heartbeatIntervalSeconds()
        );
    }


    @Test
    void shouldNormalizeNodeNameBeforeLookup() {

        arrangeSuccessfulRegistration();

        var response = service.register(
                requestWithName("  worker-01  ")
        );

        verify(nodeRepository)
                .existsByNodeName("worker-01");

        ArgumentCaptor<Node> captor =
                ArgumentCaptor.forClass(Node.class);

        verify(nodeRepository)
                .saveAndFlush(captor.capture());

        assertEquals(
                "worker-01",
                captor.getValue().getNodeName()
        );

        assertEquals(
                "worker-01",
                response.nodeName()
        );
    }


    @Test
    void shouldAcceptMissingOptionalMetadata() {

        arrangeSuccessfulRegistration();

        var request = new NodeRegistrationRequest(
                ENROLLMENT_TOKEN,
                "worker-01",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                4096L,
                null
        );

        service.register(request);

        ArgumentCaptor<Node> captor =
                ArgumentCaptor.forClass(Node.class);

        verify(nodeRepository)
                .saveAndFlush(captor.capture());

        assertNull(
                captor.getValue().getOsVersion()
        );

        assertNull(
                captor.getValue().getDiskCapacityMib()
        );
    }


    // ==========================================
    // Invalid request validation
    // ==========================================

    @Test
    void shouldRejectNullRequest() {

        var exception = assertThrows(
                NodeRegistrationException.class,
                () -> service.register(null)
        );

        assertEquals(
                NodeRegistrationException.Reason
                        .INVALID_REQUEST,
                exception.getReason()
        );

        verifyNoInteractions(
                nodeRepository,
                enrollmentTokenService,
                nodeCredentialService
        );
    }


    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t",
            "\n",
            "worker\u0000name"
    })
    void shouldRejectInvalidNodeName(
            String nodeName
    ) {

        var exception = assertThrows(
                NodeRegistrationException.class,
                () -> service.register(
                        requestWithName(nodeName)
                )
        );

        assertEquals(
                NodeRegistrationException.Reason
                        .INVALID_REQUEST,
                exception.getReason()
        );

        verifyNoInteractions(
                nodeRepository,
                enrollmentTokenService,
                nodeCredentialService
        );
    }


    @Test
    void shouldRejectExcessiveNodeNameLength() {

        assertThrows(
                NodeRegistrationException.class,
                () -> service.register(
                        requestWithName(
                                "a".repeat(129)
                        )
                )
        );

        verifyNoInteractions(
                nodeRepository,
                enrollmentTokenService,
                nodeCredentialService
        );
    }


    @ParameterizedTest
    @ValueSource(ints = {0, -1, -4000})
    void shouldRejectInvalidCpuCapacity(
            int cpuCapacity
    ) {

        var request = new NodeRegistrationRequest(
                ENROLLMENT_TOKEN,
                "worker-01",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                cpuCapacity,
                4096L,
                null
        );

        var exception = assertThrows(
                NodeRegistrationException.class,
                () -> service.register(request)
        );

        assertEquals(
                NodeRegistrationException.Reason
                        .INVALID_REQUEST,
                exception.getReason()
        );

        verifyNoInteractions(
                nodeRepository,
                enrollmentTokenService,
                nodeCredentialService
        );
    }


    @Test
    void shouldRejectMissingMemoryCapacity() {

        var request = new NodeRegistrationRequest(
                ENROLLMENT_TOKEN,
                "worker-01",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                null,
                null
        );

        var exception = assertThrows(
                NodeRegistrationException.class,
                () -> service.register(request)
        );

        assertEquals(
                NodeRegistrationException.Reason
                        .INVALID_REQUEST,
                exception.getReason()
        );

        verifyNoInteractions(
                nodeRepository,
                enrollmentTokenService,
                nodeCredentialService
        );
    }


    // ==========================================
    // Enrollment authentication failures
    // ==========================================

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
    void shouldPropagateEnrollmentFailure(
            EnrollmentTokenException.Reason reason
    ) {

        var expected =
                new EnrollmentTokenException(reason);

        when(enrollmentTokenService.lockUsableToken(
                ENROLLMENT_TOKEN
        )).thenThrow(expected);

        var actual = assertThrows(
                EnrollmentTokenException.class,
                () -> service.register(validRequest())
        );

        assertSame(expected, actual);

        verifyNoInteractions(
                nodeRepository,
                nodeCredentialService
        );

        verify(enrollmentTokenService)
                .lockUsableToken(ENROLLMENT_TOKEN);

        verifyNoMoreInteractions(
                enrollmentTokenService
        );
    }


    @Test
    void shouldDelegateMissingTokenToEnrollmentService() {

        var request = new NodeRegistrationRequest(
                null,
                "worker-01",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                4096L,
                null
        );

        var expected = new EnrollmentTokenException(
                EnrollmentTokenException.Reason
                        .INVALID_TOKEN
        );

        when(enrollmentTokenService.lockUsableToken(null))
                .thenThrow(expected);

        assertSame(
                expected,
                assertThrows(
                        EnrollmentTokenException.class,
                        () -> service.register(request)
                )
        );

        verify(enrollmentTokenService)
                .lockUsableToken(null);

        verifyNoInteractions(
                nodeRepository,
                nodeCredentialService
        );
    }


    // ==========================================
    // Duplicate node names
    // ==========================================

    @Test
    void shouldRejectExistingNodeName() {

        when(enrollmentTokenService.lockUsableToken(
                ENROLLMENT_TOKEN
        )).thenReturn(lockedToken);

        when(nodeRepository.existsByNodeName(
                "worker-01"
        )).thenReturn(true);

        var exception = assertThrows(
                NodeRegistrationException.class,
                () -> service.register(validRequest())
        );

        assertEquals(
                NodeRegistrationException.Reason
                        .NODE_NAME_CONFLICT,
                exception.getReason()
        );

        verify(nodeRepository, never())
                .saveAndFlush(any(Node.class));

        verify(enrollmentTokenService, never())
                .consumeLockedToken(
                        any(EnrollmentToken.class),
                        any(Node.class)
                );

        verifyNoInteractions(nodeCredentialService);
    }


    @Test
    void shouldTranslateNodeNameUniqueConstraintViolation() {

        arrangeSuccessfulRegistration();

        var failure = databaseConstraintFailure(
                "23505",
                NODE_NAME_CONSTRAINT
        );

        when(nodeRepository.saveAndFlush(
                any(Node.class)
        )).thenThrow(failure);

        var exception = assertThrows(
                NodeRegistrationException.class,
                () -> service.register(validRequest())
        );

        assertEquals(
                NodeRegistrationException.Reason
                        .NODE_NAME_CONFLICT,
                exception.getReason()
        );

        verify(enrollmentTokenService, never())
                .consumeLockedToken(
                        any(EnrollmentToken.class),
                        any(Node.class)
                );

        verifyNoInteractions(nodeCredentialService);
    }


    @Test
    void shouldNotTranslateUnrelatedUniqueConstraint() {

        arrangeSuccessfulRegistration();

        var expected = databaseConstraintFailure(
                "23505",
                "unrelated_unique_constraint"
        );

        when(nodeRepository.saveAndFlush(
                any(Node.class)
        )).thenThrow(expected);

        var actual = assertThrows(
                DataIntegrityViolationException.class,
                () -> service.register(validRequest())
        );

        assertSame(expected, actual);

        verifyNoInteractions(nodeCredentialService);
    }


    @Test
    void shouldNotTranslateWrongSqlState() {

        arrangeSuccessfulRegistration();

        var expected = databaseConstraintFailure(
                "23514",
                NODE_NAME_CONSTRAINT
        );

        when(nodeRepository.saveAndFlush(
                any(Node.class)
        )).thenThrow(expected);

        assertSame(
                expected,
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> service.register(validRequest())
                )
        );

        verifyNoInteractions(nodeCredentialService);
    }


    @Test
    void shouldPropagateUnrecognizedPersistenceFailure() {

        arrangeSuccessfulRegistration();

        var expected =
                new DataIntegrityViolationException(
                        "Simulated unexpected failure"
                );

        when(nodeRepository.saveAndFlush(
                any(Node.class)
        )).thenThrow(expected);

        assertSame(
                expected,
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> service.register(validRequest())
                )
        );

        verifyNoInteractions(nodeCredentialService);
    }


    // ==========================================
    // Downstream registration failures
    // ==========================================

    @Test
    void shouldStopWhenTokenConsumptionFails() {

        arrangeSuccessfulRegistration();

        var expected = new EnrollmentTokenException(
                EnrollmentTokenException.Reason
                        .TOKEN_EXPIRED
        );

        doThrow(expected)
                .when(enrollmentTokenService)
                .consumeLockedToken(
                        lockedToken,
                        persistedNode
                );

        assertSame(
                expected,
                assertThrows(
                        EnrollmentTokenException.class,
                        () -> service.register(validRequest())
                )
        );

        verifyNoInteractions(nodeCredentialService);
    }


    @Test
    void shouldPropagateCredentialIssuanceFailure() {

        arrangeSuccessfulRegistration();

        var expected = new CredentialConflictException(
                CredentialConflictException.Reason
                        .ACTIVE_CREDENTIAL_EXISTS
        );

        when(nodeCredentialService.issueInitialCredential(
                persistedNode
        )).thenThrow(expected);

        assertSame(
                expected,
                assertThrows(
                        CredentialConflictException.class,
                        () -> service.register(validRequest())
                )
        );

        verify(enrollmentTokenService)
                .consumeLockedToken(
                        lockedToken,
                        persistedNode
                );
    }


    @Test
    void shouldPropagateUnexpectedCredentialFailure() {

        arrangeSuccessfulRegistration();

        var expected = new IllegalStateException(
                "Simulated credential generation failure"
        );

        when(nodeCredentialService.issueInitialCredential(
                persistedNode
        )).thenThrow(expected);

        assertSame(
                expected,
                assertThrows(
                        IllegalStateException.class,
                        () -> service.register(validRequest())
                )
        );
    }


    @Test
    void shouldRejectInvalidResponseState() {

        arrangeSuccessfulRegistration();

        when(persistedNode.getStatus())
                .thenReturn(NodeStatus.READY);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.register(validRequest())
        );
    }


    @Test
    void shouldRedactCredentialFromResponseToString() {

        arrangeSuccessfulRegistration();

        var response = service.register(validRequest());

        assertFalse(
                response.toString().contains(
                        NODE_CREDENTIAL
                )
        );

        assertFalse(
                response.toString().contains(
                        ENROLLMENT_TOKEN
                )
        );

        assertTrue(
                response.toString().contains(
                        "credential=REDACTED"
                )
        );
    }
}
