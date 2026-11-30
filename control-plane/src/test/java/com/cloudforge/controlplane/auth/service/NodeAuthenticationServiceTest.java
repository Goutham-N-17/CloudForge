
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;
import com.cloudforge.controlplane.auth.repository.NodeCredentialRepository;
import com.cloudforge.controlplane.config.SecurityProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.security.SecretHasher;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NodeAuthenticationServiceTest {

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID CREDENTIAL_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-11-29T18:00:00.123456789Z");

    private static final Instant STORED_NOW =
            NOW.truncatedTo(ChronoUnit.MICROS);

    private static final Instant CREATED_AT =
            STORED_NOW.minusSeconds(3600);

    // Deterministic test fixture, not a production secret.

    private static final String RAW_CREDENTIAL =
            "A".repeat(43);


    private NodeCredentialRepository credentialRepository;

    private EntityManager entityManager;

    private SecretHasher secretHasher;

    private NodeAuthenticationService service;

    private Node node;

    private NodeCredential credential;


    // ==========================================
    // Test initialization
    // ==========================================

    @BeforeEach
    void setUp() {

        credentialRepository =
                mock(NodeCredentialRepository.class);

        entityManager =
                mock(EntityManager.class);

        secretHasher = new SecretHasher();

        service = createService(60);

        node = mock(Node.class);

        when(node.getId())
                .thenReturn(NODE_ID);

        when(node.getStatus())
                .thenReturn(NodeStatus.READY);

        when(node.getRegistrationEpoch())
                .thenReturn(1L);

        credential = new NodeCredential(
                node,
                secretHasher.hash(RAW_CREDENTIAL),
                CREATED_AT
        );

        ReflectionTestUtils.setField(
                credential,
                "id",
                CREDENTIAL_ID
        );

        when(credentialRepository
                .findActiveByCredentialHash(
                        secretHasher.hash(RAW_CREDENTIAL)
                ))

                .thenReturn(Optional.of(credential));
    }


    // ==========================================
    // Test helpers
    // ==========================================

    private NodeAuthenticationService createService(
            int usageIntervalSeconds
    ) {

        SecurityProperties properties =
                new SecurityProperties(

                        new SecurityProperties.Enrollment(
                                15,
                                1,
                                60
                        ),

                        new SecurityProperties.Credential(
                                usageIntervalSeconds
                        )
                );

        Clock clock = Clock.fixed(
                NOW,
                ZoneOffset.UTC
        );

        NodeAuthenticationService result =
                new NodeAuthenticationService(
                        credentialRepository,
                        secretHasher,
                        properties,
                        clock
                );

        ReflectionTestUtils.setField(
                result,
                "entityManager",
                entityManager
        );

        return result;
    }


    private void setLastUsedAt(Instant timestamp) {

        ReflectionTestUtils.setField(
                credential,
                "lastUsedAt",
                timestamp
        );
    }


    private void assertAuthenticationFailure(
            AuthenticationException.Reason expected,
            Executable action
    ) {

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        action
                );

        assertEquals(
                expected,
                exception.getReason()
        );

        assertEquals(
                "Node authentication failed",
                exception.getMessage()
        );
    }


    private void assertAccessDenied(
            NodeAccessDeniedException.Reason expected,
            Executable action
    ) {

        NodeAccessDeniedException exception =
                assertThrows(
                        NodeAccessDeniedException.class,
                        action
                );

        assertEquals(
                expected,
                exception.getReason()
        );

        assertEquals(
                "Node access denied",
                exception.getMessage()
        );
    }


    private void verifyNoUsageUpdate() {

        verify(
                credentialRepository,
                never()
        ).updateLastUsedIfDue(
                any(UUID.class),
                any(Instant.class),
                any(Instant.class)
        );
    }


    // ==========================================
    // Credential validation
    // ==========================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void shouldRejectMissingCredential(
            String rawCredential
    ) {

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL,

                () -> service.authenticate(
                        NODE_ID,
                        rawCredential
                )
        );

        verifyNoInteractions(
                credentialRepository,
                entityManager
        );
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "invalid-credential",
            "credential with spaces",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB",
            "+++++++++++++++++++++++++++++++++++++++++++"
    })
    void shouldRejectMalformedCredential(
            String rawCredential
    ) {

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL,

                () -> service.authenticate(
                        NODE_ID,
                        rawCredential
                )
        );

        verifyNoInteractions(
                credentialRepository,
                entityManager
        );
    }


    @Test
    void shouldRejectUnknownCredential() {

        when(credentialRepository
                .findActiveByCredentialHash(
                        secretHasher.hash(RAW_CREDENTIAL)
                ))

                .thenReturn(Optional.empty());

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,

                () -> service.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        );

        verifyNoUsageUpdate();

        verifyNoInteractions(entityManager);
    }


    @Test
    void shouldRejectNullRequestedNodeId() {

        assertThrows(
                NullPointerException.class,

                () -> service.authenticate(
                        null,
                        RAW_CREDENTIAL
                )
        );

        verifyNoInteractions(
                credentialRepository,
                entityManager
        );
    }


    // ==========================================
    // Node authorization
    // ==========================================

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "REGISTERING",
                    "READY",
                    "SUSPECT",
                    "UNREACHABLE",
                    "DRAINING"
            }
    )
    void shouldAuthenticateEligibleNode(
            NodeStatus status
    ) {

        when(node.getStatus())
                .thenReturn(status);

        when(node.getRegistrationEpoch())
                .thenReturn(3L);

        setLastUsedAt(
                STORED_NOW.minusSeconds(10)
        );

        AuthenticatedNode authenticated =
                service.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                );

        assertEquals(
                NODE_ID,
                authenticated.nodeId()
        );

        assertEquals(
                CREDENTIAL_ID,
                authenticated.credentialId()
        );

        assertEquals(
                status,
                authenticated.status()
        );

        assertEquals(
                3L,
                authenticated.registrationEpoch()
        );

        verify(credentialRepository)
                .findActiveByCredentialHash(
                        secretHasher.hash(RAW_CREDENTIAL)
                );

        verify(entityManager)
                .refresh(credential);

        verify(entityManager)
                .refresh(node);

        verifyNoUsageUpdate();
    }


    @Test
    void shouldRejectDisabledNode() {

        when(node.getStatus())
                .thenReturn(NodeStatus.DISABLED);

        assertAccessDenied(
                NodeAccessDeniedException.Reason
                        .NODE_DISABLED,

                () -> service.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        );

        verifyNoUsageUpdate();
    }


    @Test
    void shouldRejectRemovedNode() {

        when(node.getStatus())
                .thenReturn(NodeStatus.REMOVED);

        assertAccessDenied(
                NodeAccessDeniedException.Reason
                        .NODE_REMOVED,

                () -> service.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        );

        verifyNoUsageUpdate();
    }


    @Test
    void shouldRejectCrossNodeAccess() {

        UUID anotherNodeId =
                UUID.randomUUID();

        assertAccessDenied(
                NodeAccessDeniedException.Reason
                        .NODE_MISMATCH,

                () -> service.authenticate(
                        anotherNodeId,
                        RAW_CREDENTIAL
                )
        );

        verifyNoUsageUpdate();

        verify(
                entityManager,
                never()
        ).refresh(node);
    }


    @Test
    void shouldRejectRevokedCredentialAfterRefresh() {

        doAnswer(invocation -> {

            credential.revoke(
                    "Independent revocation",
                    STORED_NOW
            );

            return null;

        }).when(entityManager)
                .refresh(credential);

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,

                () -> service.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        );

        verifyNoUsageUpdate();
    }


    // ==========================================
    // Credential usage throttling
    // ==========================================

    @Test
    void shouldUpdateUsageOnFirstAuthentication() {

        assertNull(
                credential.getLastUsedAt()
        );

        when(credentialRepository.updateLastUsedIfDue(
                CREDENTIAL_ID,
                STORED_NOW,
                STORED_NOW.minusSeconds(60)
        )).thenReturn(1);

        service.authenticate(
                NODE_ID,
                RAW_CREDENTIAL
        );

        verify(credentialRepository)
                .updateLastUsedIfDue(
                        CREDENTIAL_ID,
                        STORED_NOW,
                        STORED_NOW.minusSeconds(60)
                );

        verify(
                entityManager,
                times(2)
        ).refresh(credential);
    }


    @Test
    void shouldSkipUsageUpdateWithinInterval() {

        setLastUsedAt(
                STORED_NOW.minusSeconds(59)
        );

        assertDoesNotThrow(
                () -> service.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        );

        verifyNoUsageUpdate();

        // Authentication lookup still occurs.

        verify(credentialRepository)
                .findActiveByCredentialHash(
                        secretHasher.hash(RAW_CREDENTIAL)
                );
    }


    @Test
    void shouldUpdateUsageAtExactIntervalBoundary() {

        setLastUsedAt(
                STORED_NOW.minusSeconds(60)
        );

        service.authenticate(
                NODE_ID,
                RAW_CREDENTIAL
        );

        verify(credentialRepository)
                .updateLastUsedIfDue(
                        CREDENTIAL_ID,
                        STORED_NOW,
                        STORED_NOW.minusSeconds(60)
                );
    }


    @Test
    void shouldUpdateUsageAfterIntervalElapsed() {

        setLastUsedAt(
                STORED_NOW.minusSeconds(120)
        );

        service.authenticate(
                NODE_ID,
                RAW_CREDENTIAL
        );

        verify(credentialRepository)
                .updateLastUsedIfDue(
                        CREDENTIAL_ID,
                        STORED_NOW,
                        STORED_NOW.minusSeconds(60)
                );
    }


    @Test
    void shouldSkipUsageUpdateWhenClockMovesBackwards() {

        setLastUsedAt(
                STORED_NOW.plusSeconds(10)
        );

        assertDoesNotThrow(
                () -> service.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        );

        verifyNoUsageUpdate();
    }


    @Test
    void shouldRespectConfiguredUsageInterval() {

        service = createService(120);

        setLastUsedAt(
                STORED_NOW.minusSeconds(60)
        );

        service.authenticate(
                NODE_ID,
                RAW_CREDENTIAL
        );

        verifyNoUsageUpdate();

        setLastUsedAt(
                STORED_NOW.minusSeconds(120)
        );

        service.authenticate(
                NODE_ID,
                RAW_CREDENTIAL
        );

        verify(credentialRepository)
                .updateLastUsedIfDue(
                        CREDENTIAL_ID,
                        STORED_NOW,
                        STORED_NOW.minusSeconds(120)
                );

        verify(
                credentialRepository,
                times(2)
        ).findActiveByCredentialHash(
                secretHasher.hash(RAW_CREDENTIAL)
        );
    }


    // ==========================================
    // Concurrent update simulation
    // ==========================================

    @Test
    void shouldAcceptConcurrentUsageUpdateWinner() {

        // Simulate another transaction updating the
        // timestamp before our conditional update.

        when(credentialRepository.updateLastUsedIfDue(
                CREDENTIAL_ID,
                STORED_NOW,
                STORED_NOW.minusSeconds(60)
        )).thenReturn(0);

        doNothing()
                .doAnswer(invocation -> {

                    setLastUsedAt(STORED_NOW);

                    return null;

                }).when(entityManager)
                        .refresh(credential);

        AuthenticatedNode authenticated =
                service.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                );

        assertEquals(
                NODE_ID,
                authenticated.nodeId()
        );

        assertEquals(
                STORED_NOW,
                credential.getLastUsedAt()
        );

        verify(
                entityManager,
                times(2)
        ).refresh(credential);
    }


    @Test
    void shouldRejectConcurrentRevocationDuringUsageUpdate() {

        // Initial refresh observes an active credential.
        // The second refresh observes a revocation.

        when(credentialRepository.updateLastUsedIfDue(
                CREDENTIAL_ID,
                STORED_NOW,
                STORED_NOW.minusSeconds(60)
        )).thenReturn(0);

        doNothing()
                .doAnswer(invocation -> {

                    credential.revoke(
                            "Concurrent revocation",
                            STORED_NOW
                    );

                    return null;

                }).when(entityManager)
                        .refresh(credential);

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,

                () -> service.authenticate(
                        NODE_ID,
                        RAW_CREDENTIAL
                )
        );

        assertTrue(credential.isRevoked());

        verify(
                entityManager,
                times(2)
        ).refresh(credential);
    }
}
