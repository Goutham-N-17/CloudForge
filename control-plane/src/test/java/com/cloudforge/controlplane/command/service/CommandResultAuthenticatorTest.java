package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.service.NodeAuthenticationService;

import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectionReason;
import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PessimisticLockException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.InOrder;

import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandResultAuthenticatorTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final UUID CREDENTIAL_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final UUID OTHER_NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440099"
            );

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final long CURRENT_EPOCH = 2L;

    private NodeRepository nodeRepository;

    private NodeAuthenticationService authenticationService;

    private EntityManager entityManager;

    private Node node;

    private CommandResultAuthenticator authenticator;

    // ========================================================
    // B. Test setup
    // ========================================================

    @BeforeEach
    void setUp() {

        nodeRepository =
                mock(NodeRepository.class);

        authenticationService =
                mock(NodeAuthenticationService.class);

        entityManager =
                mock(EntityManager.class);

        node = mock(Node.class);

        authenticator =
                new CommandResultAuthenticator(
                        nodeRepository,
                        authenticationService,
                        entityManager
                );
    }

    private static CommandResultRequest request(long epoch) {

        return new CommandResultRequest(
                ATTEMPT_ID,
                epoch,
                LEASE_TOKEN,
                CommandAttemptStatus.SUCCEEDED,
                JsonNodeFactory.instance
                        .objectNode()
                        .put("acknowledged", true),
                null,
                null
        );
    }

    private static AuthenticatedNode authenticatedNode(
            UUID nodeId,
            long epoch,
            NodeStatus status
    ) {

        return new AuthenticatedNode(
                nodeId,
                CREDENTIAL_ID,
                status,
                epoch
        );
    }

    private void configureNodeLookup(
            UUID entityNodeId,
            long epoch
    ) {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.of(node));

        when(node.getId())
                .thenReturn(entityNodeId);

        when(node.getRegistrationEpoch())
                .thenReturn(epoch);
    }

    private void configureAuthentication(
            UUID authenticatedNodeId,
            long epoch,
            NodeStatus status
    ) {

        when(authenticationService.authenticate(
                NODE_ID,
                CREDENTIAL
        )).thenReturn(
                authenticatedNode(
                        authenticatedNodeId,
                        epoch,
                        status
                )
        );
    }

    private void configureSuccessfulAuthentication() {

        configureNodeLookup(
                NODE_ID,
                CURRENT_EPOCH
        );

        configureAuthentication(
                NODE_ID,
                CURRENT_EPOCH,
                NodeStatus.READY
        );
    }

    private void verifyNoExternalOperations() {

        verifyNoInteractions(
                nodeRepository,
                authenticationService,
                entityManager
        );
    }

    private void assertEpochRejection(
            long requestEpoch
    ) {

        CommandResultRejectedException exception =
                assertThrows(
                        CommandResultRejectedException.class,
                        () -> authenticator.authenticateForResult(
                                NODE_ID,
                                CREDENTIAL,
                                request(requestEpoch)
                        )
                );

        assertAll(
                () -> assertSame(
                        CommandResultRejectionReason
                                .REGISTRATION_EPOCH_MISMATCH,
                        exception.reason()
                ),
                () -> assertNull(exception.getCause()),
                () -> assertFalse(
                        exception.toString()
                                .contains(CREDENTIAL)
                ),
                () -> assertFalse(
                        exception.toString()
                                .contains(LEASE_TOKEN)
                )
        );
    }

    // ========================================================
    // C. Constructor validation — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullNodeRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandResultAuthenticator(
                        null,
                        authenticationService,
                        entityManager
                )
        );
    }

    @Test
    void shouldRejectNullAuthenticationService() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandResultAuthenticator(
                        nodeRepository,
                        null,
                        entityManager
                )
        );
    }

    @Test
    void shouldRejectNullEntityManager() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandResultAuthenticator(
                        nodeRepository,
                        authenticationService,
                        null
                )
        );
    }

    // ========================================================
    // D. Null input validation — 2 tests
    // ========================================================

    @Test
    void shouldRejectNullNodeIdBeforeDatabaseAccess() {

        assertThrows(
                NullPointerException.class,
                () -> authenticator.authenticateForResult(
                        null,
                        CREDENTIAL,
                        request(CURRENT_EPOCH)
                )
        );

        verifyNoExternalOperations();
    }

    @Test
    void shouldRejectNullRequestBeforeDatabaseAccess() {

        assertThrows(
                NullPointerException.class,
                () -> authenticator.authenticateForResult(
                        NODE_ID,
                        CREDENTIAL,
                        null
                )
        );

        verifyNoExternalOperations();
    }

    // ========================================================
    // E. Missing credentials — 5 tests
    // ========================================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t",
            "\r\n"
    })
    void shouldRejectMissingOrBlankCredential(
            String credential
    ) {

        assertThrows(
                AuthenticationException.class,
                () -> authenticator.authenticateForResult(
                        NODE_ID,
                        credential,
                        request(CURRENT_EPOCH)
                )
        );

        verifyNoExternalOperations();
    }

    // ========================================================
    // F. Node lookup and locking failures — 4 tests
    // ========================================================

    @Test
    void shouldRejectUnknownNode() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.empty());

        assertThrows(
                AuthenticationException.class,
                () -> authenticator.authenticateForResult(
                        NODE_ID,
                        CREDENTIAL,
                        request(CURRENT_EPOCH)
                )
        );

        verify(nodeRepository).findById(NODE_ID);

        verifyNoInteractions(
                entityManager,
                authenticationService
        );
    }

    @Test
    void shouldRejectNodeDeletedBeforeLockAcquisition() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.of(node));

        doThrow(
                new EntityNotFoundException(
                        "PRIVATE_ENTITY_DIAGNOSTIC"
                )
        ).when(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        () -> authenticator.authenticateForResult(
                                NODE_ID,
                                CREDENTIAL,
                                request(CURRENT_EPOCH)
                        )
                );

        assertFalse(
                exception.toString().contains(
                        "PRIVATE_ENTITY_DIAGNOSTIC"
                )
        );

        verifyNoInteractions(authenticationService);
    }

    @Test
    void shouldPropagatePessimisticLockFailure() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.of(node));

        PessimisticLockException failure =
                new PessimisticLockException(
                        "Simulated lock acquisition failure"
                );

        doThrow(failure)
                .when(entityManager)
                .refresh(
                        node,
                        LockModeType.PESSIMISTIC_WRITE
                );

        PessimisticLockException actual =
                assertThrows(
                        PessimisticLockException.class,
                        () -> authenticator.authenticateForResult(
                                NODE_ID,
                                CREDENTIAL,
                                request(CURRENT_EPOCH)
                        )
                );

        assertSame(failure, actual);

        verifyNoInteractions(authenticationService);
    }

    @Test
    void shouldPropagateRepositoryFailureWithoutAuthentication() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Simulated repository failure"
                );

        when(nodeRepository.findById(NODE_ID))
                .thenThrow(failure);

        IllegalStateException actual =
                assertThrows(
                        IllegalStateException.class,
                        () -> authenticator.authenticateForResult(
                                NODE_ID,
                                CREDENTIAL,
                                request(CURRENT_EPOCH)
                        )
                );

        assertSame(failure, actual);

        verifyNoInteractions(
                entityManager,
                authenticationService
        );
    }

    // ========================================================
    // G. Successful authentication — 4 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "READY",
                    "DRAINING",
                    "SUSPECT",
                    "UNREACHABLE"
            }
    )
    void shouldAuthenticateWithoutFreshHeartbeatRequirement(
            NodeStatus status
    ) {

        configureNodeLookup(
                NODE_ID,
                CURRENT_EPOCH
        );

        configureAuthentication(
                NODE_ID,
                CURRENT_EPOCH,
                status
        );

        Node authenticated =
                authenticator.authenticateForResult(
                        NODE_ID,
                        CREDENTIAL,
                        request(CURRENT_EPOCH)
                );

        assertSame(node, authenticated);

        verify(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        verify(authenticationService).authenticate(
                NODE_ID,
                CREDENTIAL
        );
    }

    // ========================================================
    // H. Authentication failure propagation — 1 test
    // ========================================================

    @Test
    void shouldPropagateCredentialAuthenticationFailure() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.of(node));

        AuthenticationException failure =
                new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                );

        when(authenticationService.authenticate(
                NODE_ID,
                CREDENTIAL
        )).thenThrow(failure);

        AuthenticationException actual =
                assertThrows(
                        AuthenticationException.class,
                        () -> authenticator.authenticateForResult(
                                NODE_ID,
                                CREDENTIAL,
                                request(CURRENT_EPOCH)
                        )
                );

        assertSame(failure, actual);

        verify(node, never()).getRegistrationEpoch();
    }

    // ========================================================
    // I. Authenticated identity validation — 3 tests
    // ========================================================

    @Test
    void shouldRejectMismatchedLockedNodeIdentity() {

        configureNodeLookup(
                OTHER_NODE_ID,
                CURRENT_EPOCH
        );

        configureAuthentication(
                NODE_ID,
                CURRENT_EPOCH,
                NodeStatus.READY
        );

        assertThrows(
                AuthenticationException.class,
                () -> authenticator.authenticateForResult(
                        NODE_ID,
                        CREDENTIAL,
                        request(CURRENT_EPOCH)
                )
        );

        verify(node, never()).getRegistrationEpoch();
    }

    @Test
    void shouldRejectMismatchedAuthenticatedNodeIdentity() {

        configureNodeLookup(
                NODE_ID,
                CURRENT_EPOCH
        );

        configureAuthentication(
                OTHER_NODE_ID,
                CURRENT_EPOCH,
                NodeStatus.READY
        );

        assertThrows(
                AuthenticationException.class,
                () -> authenticator.authenticateForResult(
                        NODE_ID,
                        CREDENTIAL,
                        request(CURRENT_EPOCH)
                )
        );

        verify(node, never()).getRegistrationEpoch();
    }

    @Test
    void shouldRejectMissingAuthenticatedIdentity() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.of(node));

        when(authenticationService.authenticate(
                NODE_ID,
                CREDENTIAL
        )).thenReturn(null);

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> authenticator.authenticateForResult(
                                NODE_ID,
                                CREDENTIAL,
                                request(CURRENT_EPOCH)
                        )
                );

        assertEquals(
                "Authenticated node is required",
                exception.getMessage()
        );

        verify(node, never()).getRegistrationEpoch();
    }

    // ========================================================
    // J. Registration epoch validation — 5 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            3L
    })
    void shouldRejectMismatchedSubmittedEpoch(
            long submittedEpoch
    ) {

        configureSuccessfulAuthentication();

        assertEpochRejection(submittedEpoch);
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            3L
    })
    void shouldRejectMismatchedAuthenticatedEpoch(
            long authenticatedEpoch
    ) {

        configureNodeLookup(
                NODE_ID,
                CURRENT_EPOCH
        );

        configureAuthentication(
                NODE_ID,
                authenticatedEpoch,
                NodeStatus.READY
        );

        assertEpochRejection(CURRENT_EPOCH);
    }

    @Test
    void shouldRejectWhenCredentialAndRequestAgreeOnOldEpoch() {

        configureNodeLookup(
                NODE_ID,
                CURRENT_EPOCH
        );

        configureAuthentication(
                NODE_ID,
                1L,
                NodeStatus.READY
        );

        assertEpochRejection(1L);
    }

    // ========================================================
    // K. Operation ordering — 2 tests
    // ========================================================

    @Test
    void shouldAcquireNodeLockBeforeCredentialAuthentication() {

        configureSuccessfulAuthentication();

        authenticator.authenticateForResult(
                NODE_ID,
                CREDENTIAL,
                request(CURRENT_EPOCH)
        );

        InOrder order = inOrder(
                nodeRepository,
                entityManager,
                authenticationService,
                node
        );

        order.verify(nodeRepository)
                .findById(NODE_ID);

        order.verify(entityManager)
                .refresh(
                        node,
                        LockModeType.PESSIMISTIC_WRITE
                );

        order.verify(authenticationService)
                .authenticate(
                        NODE_ID,
                        CREDENTIAL
                );

        order.verify(node).getId();

        order.verify(node).getRegistrationEpoch();
    }

    @Test
    void shouldPerformExactlyOneAuthenticationAndLockOperation() {

        configureSuccessfulAuthentication();

        Node authenticated =
                authenticator.authenticateForResult(
                        NODE_ID,
                        CREDENTIAL,
                        request(CURRENT_EPOCH)
                );

        assertSame(node, authenticated);

        verify(nodeRepository, times(1))
                .findById(NODE_ID);

        verify(entityManager, times(1))
                .refresh(
                        node,
                        LockModeType.PESSIMISTIC_WRITE
                );

        verify(authenticationService, times(1))
                .authenticate(
                        NODE_ID,
                        CREDENTIAL
                );

        verifyNoMoreInteractions(
                nodeRepository,
                entityManager,
                authenticationService
        );
    }

    // ========================================================
    // L. Transaction declaration — 1 test
    // ========================================================

    @Test
    void shouldDeclareMandatoryTransactionPropagation()
            throws Exception {

        Method method =
                CommandResultAuthenticator.class.getMethod(
                        "authenticateForResult",
                        UUID.class,
                        String.class,
                        CommandResultRequest.class
                );

        Transactional annotation =
                method.getAnnotation(
                        Transactional.class
                );

        assertNotNull(annotation);

        assertAll(
                () -> assertEquals(
                        Propagation.MANDATORY,
                        annotation.propagation()
                ),
                () -> assertFalse(
                        annotation.readOnly()
                )
        );
    }
}