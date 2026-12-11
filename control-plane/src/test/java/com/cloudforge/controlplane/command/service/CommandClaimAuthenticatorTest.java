package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;
import com.cloudforge.controlplane.auth.service.NodeAuthenticationService;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.exception.CommandClaimException;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PessimisticLockException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.InOrder;

import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandClaimAuthenticatorTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID CREDENTIAL_ID =
            UUID.randomUUID();

    // Synthetic test value, not an issued credential.

    private static final String RAW_CREDENTIAL =
            "test-agent-credential";

    private static final CommandClaimRequest REQUEST =
            new CommandClaimRequest(1L);

    private static final AuthenticatedNode IDENTITY =
            new AuthenticatedNode(
                    NODE_ID,
                    CREDENTIAL_ID,
                    NodeStatus.READY,
                    1L
            );

    private NodeRepository nodeRepository;

    private NodeAuthenticationService authenticationService;

    private CommandClaimEligibilityPolicy eligibilityPolicy;

    private EntityManager entityManager;

    private CommandClaimAuthenticator authenticator;

    private Node node;

    @BeforeEach
    void setUp() {

        nodeRepository =
                mock(NodeRepository.class);

        authenticationService =
                mock(NodeAuthenticationService.class);

        eligibilityPolicy =
                mock(CommandClaimEligibilityPolicy.class);

        entityManager =
                mock(EntityManager.class);

        node = mock(Node.class);

        authenticator =
                new CommandClaimAuthenticator(
                        nodeRepository,
                        authenticationService,
                        eligibilityPolicy,
                        entityManager
                );
    }

    private void configureExistingNode() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.of(node));
    }

    private void configureSuccessfulAuthentication() {

        configureExistingNode();

        when(
                authenticationService.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        ).thenReturn(IDENTITY);
    }

    // ========================================================
    // B. Constructor validation
    // ========================================================

    @Test
    void shouldRejectMissingNodeRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandClaimAuthenticator(
                        null,
                        authenticationService,
                        eligibilityPolicy,
                        entityManager
                )
        );
    }

    @Test
    void shouldRejectMissingAuthenticationService() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandClaimAuthenticator(
                        nodeRepository,
                        null,
                        eligibilityPolicy,
                        entityManager
                )
        );
    }

    @Test
    void shouldRejectMissingEligibilityPolicy() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandClaimAuthenticator(
                        nodeRepository,
                        authenticationService,
                        null,
                        entityManager
                )
        );
    }

    @Test
    void shouldRejectMissingEntityManager() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandClaimAuthenticator(
                        nodeRepository,
                        authenticationService,
                        eligibilityPolicy,
                        null
                )
        );
    }

    // ========================================================
    // C. Input validation
    // ========================================================

    @Test
    void shouldRejectMissingNodeIdBeforeDatabaseAccess() {

        assertThrows(
                NullPointerException.class,
                () -> authenticator.authenticateForClaim(
                        null,
                        RAW_CREDENTIAL,
                        REQUEST
                )
        );

        verifyNoInteractions(
                nodeRepository,
                entityManager,
                authenticationService,
                eligibilityPolicy
        );
    }

    @Test
    void shouldRejectMissingRequestBeforeDatabaseAccess() {

        assertThrows(
                NullPointerException.class,
                () -> authenticator.authenticateForClaim(
                        NODE_ID,
                        RAW_CREDENTIAL,
                        null
                )
        );

        verifyNoInteractions(
                nodeRepository,
                entityManager,
                authenticationService,
                eligibilityPolicy
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t",
            "\n"
    })
    void shouldRejectMissingCredentialBeforeLocking(
            String credential
    ) {

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                credential,
                                REQUEST
                        )
                );

        assertEquals(
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL,
                exception.getReason()
        );

        verifyNoInteractions(
                nodeRepository,
                entityManager,
                authenticationService,
                eligibilityPolicy
        );
    }

    // ========================================================
    // D. Successful authentication
    // ========================================================

    @Test
    void shouldReturnLockedNodeAfterAuthentication() {

        configureSuccessfulAuthentication();

        Node result =
                authenticator.authenticateForClaim(
                        NODE_ID,
                        RAW_CREDENTIAL,
                        REQUEST
                );

        assertSame(node, result);

        verify(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        verify(eligibilityPolicy).validateIdentity(
                node,
                IDENTITY,
                REQUEST
        );
    }

    @Test
    void shouldAcquireNodeLockBeforeAuthentication() {

        configureSuccessfulAuthentication();

        authenticator.authenticateForClaim(
                NODE_ID,
                RAW_CREDENTIAL,
                REQUEST
        );

        InOrder order = inOrder(
                nodeRepository,
                entityManager,
                authenticationService,
                eligibilityPolicy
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
                        RAW_CREDENTIAL
                );

        order.verify(eligibilityPolicy)
                .validateIdentity(
                        node,
                        IDENTITY,
                        REQUEST
                );

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldNotModifyOrPersistNodeDirectly() {

        configureSuccessfulAuthentication();

        authenticator.authenticateForClaim(
                NODE_ID,
                RAW_CREDENTIAL,
                REQUEST
        );

        verifyNoInteractions(node);

        verify(nodeRepository, never())
                .save(any(Node.class));

        verify(entityManager, never())
                .persist(any());

        verify(entityManager, never())
                .flush();
    }

    @Test
    void shouldNotEvaluateCommandEligibilityPrematurely() {

        configureSuccessfulAuthentication();

        authenticator.authenticateForClaim(
                NODE_ID,
                RAW_CREDENTIAL,
                REQUEST
        );

        verify(eligibilityPolicy).validateIdentity(
                node,
                IDENTITY,
                REQUEST
        );

        verifyNoMoreInteractions(eligibilityPolicy);
    }

    // ========================================================
    // E. Node lookup and locking failures
    // ========================================================

    @Test
    void shouldRejectUnknownNodeAsAuthenticationFailure() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.empty());

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                );

        assertEquals(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,
                exception.getReason()
        );

        verifyNoInteractions(
                entityManager,
                authenticationService,
                eligibilityPolicy
        );
    }

    @Test
    void shouldRejectNodeDisappearingDuringRefresh() {

        configureExistingNode();

        doThrow(
                new EntityNotFoundException(
                        "Node disappeared"
                )
        ).when(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                );

        assertEquals(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,
                exception.getReason()
        );

        verifyNoInteractions(
                authenticationService,
                eligibilityPolicy
        );
    }

    @Test
    void shouldPropagatePessimisticLockFailure() {

        configureExistingNode();

        PessimisticLockException failure =
                new PessimisticLockException(
                        "Unable to acquire node lock"
                );

        doThrow(failure)
                .when(entityManager)
                .refresh(
                        node,
                        LockModeType.PESSIMISTIC_WRITE
                );

        assertSame(
                failure,
                assertThrows(
                        PessimisticLockException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                )
        );

        verifyNoInteractions(
                authenticationService,
                eligibilityPolicy
        );
    }

    @Test
    void shouldPropagateRepositoryFailure() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Database unavailable"
                );

        when(nodeRepository.findById(NODE_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                )
        );

        verifyNoInteractions(
                entityManager,
                authenticationService,
                eligibilityPolicy
        );
    }

    // ========================================================
    // F. Authentication failure handling
    // ========================================================

    @Test
    void shouldPropagateInvalidCredentialFailure() {

        configureExistingNode();

        AuthenticationException failure =
                new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                );

        when(
                authenticationService.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        ).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        AuthenticationException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                )
        );

        verifyNoInteractions(eligibilityPolicy);
    }

    @Test
    void shouldPropagateMalformedCredentialFailure() {

        configureExistingNode();

        AuthenticationException failure =
                new AuthenticationException(
                        AuthenticationException.Reason
                                .MALFORMED_CREDENTIAL
                );

        when(
                authenticationService.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        ).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        AuthenticationException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                )
        );

        verifyNoInteractions(eligibilityPolicy);
    }

    @Test
    void shouldPropagateNodeOwnershipFailure() {

        configureExistingNode();

        NodeAccessDeniedException failure =
                new NodeAccessDeniedException(
                        NodeAccessDeniedException.Reason
                                .NODE_MISMATCH
                );

        when(
                authenticationService.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        ).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        NodeAccessDeniedException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                )
        );

        verifyNoInteractions(eligibilityPolicy);
    }

    @Test
    void shouldPropagateDisabledNodeFailure() {

        configureExistingNode();

        NodeAccessDeniedException failure =
                new NodeAccessDeniedException(
                        NodeAccessDeniedException.Reason
                                .NODE_DISABLED
                );

        when(
                authenticationService.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        ).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        NodeAccessDeniedException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                )
        );

        verifyNoInteractions(eligibilityPolicy);
    }

    @Test
    void shouldPropagateRemovedNodeFailure() {

        configureExistingNode();

        NodeAccessDeniedException failure =
                new NodeAccessDeniedException(
                        NodeAccessDeniedException.Reason
                                .NODE_REMOVED
                );

        when(
                authenticationService.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        ).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        NodeAccessDeniedException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                )
        );

        verifyNoInteractions(eligibilityPolicy);
    }

    // ========================================================
    // G. Registration epoch failure
    // ========================================================

    @Test
    void shouldPropagateRegistrationEpochMismatch() {

        configureSuccessfulAuthentication();

        CommandClaimException failure =
                new CommandClaimException(
                        CommandClaimException.Reason
                                .REGISTRATION_EPOCH_MISMATCH
                );

        doThrow(failure)
                .when(eligibilityPolicy)
                .validateIdentity(
                        node,
                        IDENTITY,
                        REQUEST
                );

        assertSame(
                failure,
                assertThrows(
                        CommandClaimException.class,
                        () -> authenticator.authenticateForClaim(
                                NODE_ID,
                                RAW_CREDENTIAL,
                                REQUEST
                        )
                )
        );
    }

    // ========================================================
    // H. Transaction declaration
    // ========================================================

    @Test
    void shouldDeclareMandatoryTransactionPropagation()
            throws Exception {

        Transactional annotation =
                CommandClaimAuthenticator.class
                        .getMethod(
                                "authenticateForClaim",
                                UUID.class,
                                String.class,
                                CommandClaimRequest.class
                        )
                        .getAnnotation(
                                Transactional.class
                        );

        assertNotNull(annotation);

        assertEquals(
                Propagation.MANDATORY,
                annotation.propagation()
        );

        assertFalse(annotation.readOnly());
    }
}