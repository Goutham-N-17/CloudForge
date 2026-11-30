
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException.Reason;
import com.cloudforge.controlplane.auth.repository.NodeCredentialRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NodeCredentialServiceTest {

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID CREDENTIAL_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-11-29T06:00:00.123456789Z");

    private static final Instant STORED_NOW =
            NOW.truncatedTo(ChronoUnit.MICROS);

    private static final Instant CREATED_AT =
            NOW.minusSeconds(3600)
                    .truncatedTo(ChronoUnit.MICROS);

    // Deterministic test fixtures, not real credentials.

    private static final String RAW_CREDENTIAL =
            "A".repeat(43);

    private static final String OLD_RAW_CREDENTIAL =
            "B".repeat(42) + "A";


    private NodeRepository nodeRepository;

    private NodeCredentialRepository credentialRepository;

    private SecretGenerator secretGenerator;

    private SecretHasher secretHasher;

    private EntityManager entityManager;

    private Clock clock;

    private NodeCredentialService service;

    private Node node;


    // ==========================================
    // Test initialization
    // ==========================================

    @BeforeEach
    void setUp() {

        nodeRepository =
                mock(NodeRepository.class);

        credentialRepository =
                mock(NodeCredentialRepository.class);

        secretGenerator =
                mock(SecretGenerator.class);

        entityManager =
                mock(EntityManager.class);

        clock =
                mock(Clock.class);

        secretHasher =
                new SecretHasher();

        service =
                new NodeCredentialService(
                        nodeRepository,
                        credentialRepository,
                        secretGenerator,
                        secretHasher,
                        clock
                );

        ReflectionTestUtils.setField(
                service,
                "entityManager",
                entityManager
        );

        node = mock(Node.class);

        when(node.getId())
                .thenReturn(NODE_ID);

        when(node.getStatus())
                .thenReturn(NodeStatus.REGISTERING);

        when(node.getCreatedAt())
                .thenReturn(CREATED_AT);

        when(entityManager.contains(node))
                .thenReturn(true);

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.of(node));

        when(clock.instant())
                .thenReturn(NOW);

        when(secretGenerator.generateSecret())
                .thenReturn(RAW_CREDENTIAL);
    }


    // ==========================================
    // Test helpers
    // ==========================================

    private NodeCredential existingCredential() {

        NodeCredential credential =
                new NodeCredential(
                        node,
                        secretHasher.hash(OLD_RAW_CREDENTIAL),
                        CREATED_AT
                );

        ReflectionTestUtils.setField(
                credential,
                "id",
                UUID.randomUUID()
        );

        return credential;
    }


    private NodeCredential mockActiveCredential() {

        NodeCredential credential =
                existingCredential();

        when(credentialRepository
                .findActiveByNodeIdForUpdate(NODE_ID))

                .thenReturn(Optional.of(credential));

        return credential;
    }


    private void simulateSuccessfulSave() {

        when(credentialRepository.saveAndFlush(
                any(NodeCredential.class)
        )).thenAnswer(invocation -> {

            NodeCredential credential =
                    invocation.getArgument(0);

            ReflectionTestUtils.setField(
                    credential,
                    "id",
                    CREDENTIAL_ID
            );

            return credential;
        });
    }


    private void assertFailure(
            Reason expectedReason,
            org.junit.jupiter.api.function.Executable action
    ) {

        CredentialConflictException exception =
                assertThrows(
                        CredentialConflictException.class,
                        action
                );

        assertEquals(
                expectedReason,
                exception.getReason()
        );
    }


    private void verifyNoCredentialInsertion() {

        verify(
                credentialRepository,
                never()
        ).saveAndFlush(any(NodeCredential.class));
    }


    // ==========================================
    // Initial credential issuance: 9 tests
    // ==========================================

    @Test
    void shouldIssueInitialCredential() {

        simulateSuccessfulSave();

        IssuedNodeCredential issued =
                service.issueInitialCredential(node);

        assertEquals(
                CREDENTIAL_ID,
                issued.credentialId()
        );

        assertEquals(
                NODE_ID,
                issued.nodeId()
        );

        assertTrue(
                RAW_CREDENTIAL.equals(
                        issued.rawCredential()
                )
        );

        assertEquals(
                STORED_NOW,
                issued.createdAt()
        );

        ArgumentCaptor<NodeCredential> captor =
                ArgumentCaptor.forClass(
                        NodeCredential.class
                );

        verify(credentialRepository)
                .saveAndFlush(captor.capture());

        NodeCredential persisted =
                captor.getValue();

        assertSame(
                node,
                persisted.getNode()
        );

        assertEquals(
                secretHasher.hash(RAW_CREDENTIAL),
                persisted.getCredentialHash()
        );

        assertNotEquals(
                RAW_CREDENTIAL,
                persisted.getCredentialHash()
        );

        assertTrue(persisted.isActive());

        assertNull(persisted.getLastUsedAt());
    }


    @Test
    void shouldRejectNullNodeDuringIssuance() {

        assertThrows(
                NullPointerException.class,
                () -> service.issueInitialCredential(null)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectTransientNode() {

        when(node.getId())
                .thenReturn(null);

        assertThrows(
                IllegalStateException.class,
                () -> service.issueInitialCredential(node)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectDetachedNode() {

        when(entityManager.contains(node))
                .thenReturn(false);

        assertThrows(
                IllegalStateException.class,
                () -> service.issueInitialCredential(node)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectMissingNodeDuringIssuance() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.empty());

        assertFailure(
                Reason.NODE_NOT_FOUND,
                () -> service.issueInitialCredential(node)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectNonRegisteringNode() {

        when(node.getStatus())
                .thenReturn(NodeStatus.READY);

        assertFailure(
                Reason.NODE_NOT_ELIGIBLE,
                () -> service.issueInitialCredential(node)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectExistingActiveCredential() {

        when(credentialRepository
                .existsByNode_IdAndRevokedAtIsNull(NODE_ID))

                .thenReturn(true);

        assertFailure(
                Reason.ACTIVE_CREDENTIAL_EXISTS,
                () -> service.issueInitialCredential(node)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectPreviousCredentialHistory() {

        when(credentialRepository.countByNode_Id(NODE_ID))
                .thenReturn(1L);

        assertFailure(
                Reason.NODE_NOT_ELIGIBLE,
                () -> service.issueInitialCredential(node)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectIssuanceBeforeNodeCreation() {

        when(clock.instant())
                .thenReturn(CREATED_AT.minusSeconds(1));

        assertFailure(
                Reason.INVALID_CREDENTIAL_TIMESTAMP,
                () -> service.issueInitialCredential(node)
        );

        verifyNoCredentialInsertion();
    }


    // ==========================================
    // Credential rotation: 12 tests
    // ==========================================

    @Test
    void shouldRotateActiveCredential() {

        NodeCredential original =
                mockActiveCredential();

        simulateSuccessfulSave();

        IssuedNodeCredential replacement =
                service.rotateCredential(NODE_ID);

        assertTrue(original.isRevoked());

        assertEquals(
                STORED_NOW,
                original.getRevokedAt()
        );

        assertEquals(
                "Credential rotated",
                original.getRevocationReason()
        );

        assertEquals(
                CREDENTIAL_ID,
                replacement.credentialId()
        );

        assertEquals(
                NODE_ID,
                replacement.nodeId()
        );

        assertTrue(
                RAW_CREDENTIAL.equals(
                        replacement.rawCredential()
                )
        );

        ArgumentCaptor<NodeCredential> captor =
                ArgumentCaptor.forClass(
                        NodeCredential.class
                );

        verify(credentialRepository)
                .saveAndFlush(captor.capture());

        NodeCredential persisted =
                captor.getValue();

        assertTrue(persisted.isActive());

        assertEquals(
                secretHasher.hash(RAW_CREDENTIAL),
                persisted.getCredentialHash()
        );

        assertEquals(
                original.getRevokedAt(),
                persisted.getCreatedAt()
        );
    }


    @Test
    void shouldRejectNullNodeIdDuringRotation() {

        assertThrows(
                NullPointerException.class,
                () -> service.rotateCredential(null)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectMissingNodeDuringRotation() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.empty());

        assertFailure(
                Reason.NODE_NOT_FOUND,
                () -> service.rotateCredential(NODE_ID)
        );

        verifyNoCredentialInsertion();
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {"DISABLED", "REMOVED"}
    )
    void shouldRejectIneligibleRotation(
            NodeStatus status
    ) {

        when(node.getStatus())
                .thenReturn(status);

        assertFailure(
                Reason.NODE_NOT_ELIGIBLE,
                () -> service.rotateCredential(NODE_ID)
        );

        verifyNoCredentialInsertion();

        verify(
                credentialRepository,
                never()
        ).findActiveByNodeIdForUpdate(any());
    }


    @Test
    void shouldRejectRotationWithoutActiveCredential() {

        when(credentialRepository
                .findActiveByNodeIdForUpdate(NODE_ID))

                .thenReturn(Optional.empty());

        assertFailure(
                Reason.ACTIVE_CREDENTIAL_NOT_FOUND,
                () -> service.rotateCredential(NODE_ID)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectRevokedCredentialAfterRefresh() {

        NodeCredential credential =
                mockActiveCredential();

        doAnswer(invocation -> {

            credential.revoke(
                    "Previously revoked",
                    CREATED_AT.plusSeconds(10)
            );

            return null;

        }).when(entityManager).refresh(
                credential,
                LockModeType.PESSIMISTIC_WRITE
        );

        assertFailure(
                Reason.ACTIVE_CREDENTIAL_NOT_FOUND,
                () -> service.rotateCredential(NODE_ID)
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectRotationBeforeCredentialCreation() {

        NodeCredential original =
                mockActiveCredential();

        when(clock.instant())
                .thenReturn(CREATED_AT.minusSeconds(1));

        assertFailure(
                Reason.INVALID_CREDENTIAL_TIMESTAMP,
                () -> service.rotateCredential(NODE_ID)
        );

        assertTrue(original.isActive());

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectRotationBeforeLastUsage() {

        NodeCredential original =
                mockActiveCredential();

        ReflectionTestUtils.setField(
                original,
                "lastUsedAt",
                NOW.plusSeconds(10)
        );

        assertFailure(
                Reason.INVALID_CREDENTIAL_TIMESTAMP,
                () -> service.rotateCredential(NODE_ID)
        );

        assertTrue(original.isActive());

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectRotationBeforeNodeCreation() {

        NodeCredential original =
                mockActiveCredential();

        when(node.getCreatedAt())
                .thenReturn(NOW.plusSeconds(10));

        assertFailure(
                Reason.INVALID_CREDENTIAL_TIMESTAMP,
                () -> service.rotateCredential(NODE_ID)
        );

        assertTrue(original.isActive());

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldLockRefreshAndFlushInCorrectOrder() {

        NodeCredential original =
                mockActiveCredential();

        simulateSuccessfulSave();

        service.rotateCredential(NODE_ID);

        InOrder order = inOrder(
                nodeRepository,
                credentialRepository,
                entityManager,
                clock,
                secretGenerator
        );

        order.verify(nodeRepository)
                .findById(NODE_ID);

        order.verify(entityManager)
                .refresh(
                        node,
                        LockModeType.PESSIMISTIC_WRITE
                );

        order.verify(credentialRepository)
                .findActiveByNodeIdForUpdate(NODE_ID);

        order.verify(entityManager)
                .refresh(
                        original,
                        LockModeType.PESSIMISTIC_WRITE
                );

        order.verify(clock)
                .instant();

        order.verify(credentialRepository)
                .flush();

        order.verify(secretGenerator)
                .generateSecret();

        order.verify(credentialRepository)
                .saveAndFlush(any(NodeCredential.class));
    }


    @Test
    void shouldPropagateReplacementPersistenceFailure() {

        mockActiveCredential();

        IllegalStateException failure =
                new IllegalStateException(
                        "Simulated persistence failure"
                );

        when(credentialRepository.saveAndFlush(
                any(NodeCredential.class)
        )).thenThrow(failure);

        IllegalStateException actual =
                assertThrows(
                        IllegalStateException.class,
                        () -> service.rotateCredential(NODE_ID)
                );

        assertSame(failure, actual);
    }


    // ==========================================
    // Credential revocation: 15 tests
    // ==========================================

    @Test
    void shouldRevokeActiveCredential() {

        NodeCredential credential =
                mockActiveCredential();

        service.revokeCredential(
                NODE_ID,
                "  Security incident  "
        );

        assertTrue(credential.isRevoked());

        assertEquals(
                STORED_NOW,
                credential.getRevokedAt()
        );

        assertEquals(
                "Security incident",
                credential.getRevocationReason()
        );

        verify(credentialRepository).flush();

        verifyNoCredentialInsertion();

        verifyNoInteractions(secretGenerator);
    }


    @Test
    void shouldRejectNullNodeIdDuringRevocation() {

        assertThrows(
                NullPointerException.class,
                () -> service.revokeCredential(
                        null,
                        "Security incident"
                )
        );

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectMissingNodeDuringRevocation() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.empty());

        assertFailure(
                Reason.NODE_NOT_FOUND,
                () -> service.revokeCredential(
                        NODE_ID,
                        "Security incident"
                )
        );

        verifyNoCredentialInsertion();
    }


    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "   ",
            "\t\n",
            "Invalid\0reason"
    })
    void shouldRejectInvalidRevocationReason(
            String reason
    ) {

        assertFailure(
                Reason.INVALID_REVOCATION_REASON,
                () -> service.revokeCredential(
                        NODE_ID,
                        reason
                )
        );

        verifyNoInteractions(nodeRepository);

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldRejectOversizedRevocationReason() {

        assertFailure(
                Reason.INVALID_REVOCATION_REASON,
                () -> service.revokeCredential(
                        NODE_ID,
                        "A".repeat(256)
                )
        );

        verifyNoInteractions(nodeRepository);
    }


    @Test
    void shouldAcceptMaximumLengthRevocationReason() {

        NodeCredential credential =
                mockActiveCredential();

        String reason = "A".repeat(255);

        service.revokeCredential(
                NODE_ID,
                reason
        );

        assertEquals(
                reason,
                credential.getRevocationReason()
        );
    }


    @Test
    void shouldSucceedWithoutActiveCredential() {

        when(credentialRepository
                .findActiveByNodeIdForUpdate(NODE_ID))

                .thenReturn(Optional.empty());

        assertDoesNotThrow(
                () -> service.revokeCredential(
                        NODE_ID,
                        "Security incident"
                )
        );

        verify(
                credentialRepository,
                never()
        ).flush();

        verifyNoCredentialInsertion();
    }


    @Test
    void shouldPreserveOriginalRevocationAfterRefresh() {

        NodeCredential credential =
                mockActiveCredential();

        Instant originalRevocation =
                CREATED_AT.plusSeconds(10);

        doAnswer(invocation -> {

            credential.revoke(
                    "Original reason",
                    originalRevocation
            );

            return null;

        }).when(entityManager).refresh(
                credential,
                LockModeType.PESSIMISTIC_WRITE
        );

        service.revokeCredential(
                NODE_ID,
                "New reason"
        );

        assertEquals(
                originalRevocation,
                credential.getRevokedAt()
        );

        assertEquals(
                "Original reason",
                credential.getRevocationReason()
        );

        verify(
                credentialRepository,
                never()
        ).flush();
    }


    @Test
    void shouldRevokeCredentialOfDisabledNode() {

        when(node.getStatus())
                .thenReturn(NodeStatus.DISABLED);

        NodeCredential credential =
                mockActiveCredential();

        service.revokeCredential(
                NODE_ID,
                "Disabled node"
        );

        assertTrue(credential.isRevoked());
    }


    @Test
    void shouldRevokeCredentialOfRemovedNode() {

        when(node.getStatus())
                .thenReturn(NodeStatus.REMOVED);

        NodeCredential credential =
                mockActiveCredential();

        service.revokeCredential(
                NODE_ID,
                "Removed node"
        );

        assertTrue(credential.isRevoked());
    }


    @Test
    void shouldRejectRevocationBeforeLastUsage() {

        NodeCredential credential =
                mockActiveCredential();

        ReflectionTestUtils.setField(
                credential,
                "lastUsedAt",
                NOW.plusSeconds(10)
        );

        assertFailure(
                Reason.INVALID_CREDENTIAL_TIMESTAMP,
                () -> service.revokeCredential(
                        NODE_ID,
                        "Security incident"
                )
        );

        assertTrue(credential.isActive());

        verify(
                credentialRepository,
                never()
        ).flush();
    }
}
