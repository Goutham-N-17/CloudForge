
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException.Reason;
import com.cloudforge.controlplane.auth.repository.NodeCredentialRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.security.SecretHasher;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies NodeCredentialService using real Spring
 * transactions, Hibernate and PostgreSQL persistence.
 *
 * Each test transaction is automatically rolled back.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class NodeCredentialServiceIntegrationTest {

    @Autowired
    private NodeCredentialService service;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeCredentialRepository credentialRepository;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;


    // ==========================================
    // Database safety
    // ==========================================

    @BeforeEach
    void verifyTestDatabase() {

        assertEquals(
                "cloudforge_test",

                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );
    }


    // ==========================================
    // Test helpers
    // ==========================================

    private Node createNode() {

        Instant createdAt =
                clock.instant()
                        .minusSeconds(60)
                        .truncatedTo(ChronoUnit.MICROS);

        Node node = new Node(
                "credential-test-" + UUID.randomUUID(),
                "integration-test-host",
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                8192L,
                102400L,
                createdAt
        );

        return nodeRepository.saveAndFlush(node);
    }


    private Node reloadNode(UUID nodeId) {

        entityManager.flush();

        entityManager.clear();

        return nodeRepository.findById(nodeId)
                .orElseThrow();
    }


    private NodeCredential reloadCredential(
            UUID credentialId
    ) {

        entityManager.flush();

        entityManager.clear();

        return credentialRepository
                .findById(credentialId)
                .orElseThrow();
    }


    private IssuedNodeCredential issueCredential(
            Node node
    ) {

        return service.issueInitialCredential(node);
    }


    private long activeCredentialCount(
            UUID nodeId
    ) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM node_credentials
                WHERE node_id = ?
                  AND revoked_at IS NULL
                """,
                Long.class,
                nodeId
        );
    }


    private void changeNodeStatus(
            UUID nodeId,
            NodeStatus status
    ) {

        entityManager.flush();

        Instant now = clock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        jdbcTemplate.update(
                """
                UPDATE nodes
                SET status = ?,
                    status_changed_at = ?,
                    updated_at = ?,
                    removed_at = ?,
                    version = version + 1
                WHERE id = ?
                """,

                status.name(),

                java.sql.Timestamp.from(now),

                java.sql.Timestamp.from(now),

                status == NodeStatus.REMOVED
                        ? java.sql.Timestamp.from(now)
                        : null,

                nodeId
        );

        entityManager.clear();
    }


    private void assertFailure(
            Reason expectedReason,
            Executable action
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


    // ==========================================
    // Initial credential issuance: 7 tests
    // ==========================================

    @Test
    void shouldPersistInitialCredential() {

        Node node = createNode();

        UUID nodeId = node.getId();

        IssuedNodeCredential issued =
                issueCredential(node);

        NodeCredential persisted =
                reloadCredential(
                        issued.credentialId()
                );

        assertEquals(
                nodeId,
                issued.nodeId()
        );

        assertEquals(
                nodeId,
                persisted.getNode().getId()
        );

        assertTrue(persisted.isActive());

        assertNull(persisted.getRevokedAt());

        assertNull(persisted.getRevocationReason());

        assertNull(persisted.getLastUsedAt());

        assertEquals(
                1L,
                activeCredentialCount(nodeId)
        );
    }


    @Test
    void shouldPersistOnlyCredentialHash() {

        Node node = createNode();

        IssuedNodeCredential issued =
                issueCredential(node);

        String storedHash =
                jdbcTemplate.queryForObject(
                        """
                        SELECT credential_hash
                        FROM node_credentials
                        WHERE id = ?
                        """,
                        String.class,
                        issued.credentialId()
                );

        assertEquals(
                secretHasher.hash(
                        issued.rawCredential()
                ),
                storedHash
        );

        assertEquals(
                64,
                storedHash.length()
        );

        assertFalse(
                storedHash.equals(
                        issued.rawCredential()
                )
        );

        assertTrue(
                secretHasher.isValidSecretFormat(
                        issued.rawCredential()
                )
        );
    }


    @Test
    void shouldPreserveCredentialTimestampPrecision() {

        IssuedNodeCredential issued =
                issueCredential(createNode());

        NodeCredential persisted =
                reloadCredential(
                        issued.credentialId()
                );

        assertEquals(
                issued.createdAt(),
                persisted.getCreatedAt()
        );

        assertEquals(
                0,
                persisted.getCreatedAt().getNano()
                        % 1000
        );
    }


    @Test
    void shouldRejectDuplicateInitialCredential() {

        Node node = createNode();

        issueCredential(node);

        assertFailure(
                Reason.ACTIVE_CREDENTIAL_EXISTS,
                () -> issueCredential(node)
        );
    }


    @Test
    void shouldRejectInitialIssuanceAfterRevocation() {

        Node node = createNode();

        UUID nodeId = node.getId();

        issueCredential(node);

        service.revokeCredential(
                nodeId,
                "Initial credential revoked"
        );

        Node managedNode = reloadNode(nodeId);

        assertFailure(
                Reason.NODE_NOT_ELIGIBLE,
                () -> issueCredential(managedNode)
        );
    }


    @Test
    void shouldRejectInitialIssuanceForReadyNode() {

        Node node = createNode();

        UUID nodeId = node.getId();

        changeNodeStatus(
                nodeId,
                NodeStatus.READY
        );

        Node managedNode = reloadNode(nodeId);

        assertFailure(
                Reason.NODE_NOT_ELIGIBLE,
                () -> issueCredential(managedNode)
        );
    }


    @Test
    void shouldIssueDistinctCredentialsForDifferentNodes() {

        Node firstNode = createNode();

        Node secondNode = createNode();

        IssuedNodeCredential first =
                issueCredential(firstNode);

        IssuedNodeCredential second =
                issueCredential(secondNode);

        assertNotEquals(
                first.credentialId(),
                second.credentialId()
        );

        assertNotEquals(
                first.nodeId(),
                second.nodeId()
        );

        assertFalse(
                first.rawCredential().equals(
                        second.rawCredential()
                )
        );

        assertEquals(
                1L,
                activeCredentialCount(first.nodeId())
        );

        assertEquals(
                1L,
                activeCredentialCount(second.nodeId())
        );
    }


    // ==========================================
    // Credential rotation: 8 tests
    // ==========================================

    @Test
    void shouldPersistAtomicCredentialRotation() {

        Node node = createNode();

        UUID nodeId = node.getId();

        IssuedNodeCredential original =
                issueCredential(node);

        IssuedNodeCredential replacement =
                service.rotateCredential(nodeId);

        NodeCredential oldCredential =
                reloadCredential(
                        original.credentialId()
                );

        NodeCredential newCredential =
                reloadCredential(
                        replacement.credentialId()
                );

        assertTrue(oldCredential.isRevoked());

        assertTrue(newCredential.isActive());

        assertEquals(
                "Credential rotated",
                oldCredential.getRevocationReason()
        );

        assertEquals(
                oldCredential.getRevokedAt(),
                newCredential.getCreatedAt()
        );

        assertNotEquals(
                original.credentialId(),
                replacement.credentialId()
        );

        assertFalse(
                original.rawCredential().equals(
                        replacement.rawCredential()
                )
        );

        assertEquals(
                2L,
                credentialRepository.countByNode_Id(nodeId)
        );

        assertEquals(
                1L,
                activeCredentialCount(nodeId)
        );
    }


    @Test
    void shouldExcludeRotatedCredentialFromActiveLookup() {

        Node node = createNode();

        IssuedNodeCredential original =
                issueCredential(node);

        IssuedNodeCredential replacement =
                service.rotateCredential(node.getId());

        entityManager.flush();

        entityManager.clear();

        assertTrue(
                credentialRepository
                        .findActiveByCredentialHash(
                                secretHasher.hash(
                                        original.rawCredential()
                                )
                        )
                        .isEmpty()
        );

        assertEquals(
                replacement.credentialId(),

                credentialRepository
                        .findActiveByCredentialHash(
                                secretHasher.hash(
                                        replacement.rawCredential()
                                )
                        )
                        .orElseThrow()
                        .getId()
        );
    }


    @Test
    void shouldPreserveNodeStateDuringRotation() {

        Node node = createNode();

        UUID nodeId = node.getId();

        issueCredential(node);

        long epoch = node.getRegistrationEpoch();

        long sequence = node.getLastHeartbeatSequence();

        NodeStatus status = node.getStatus();

        service.rotateCredential(nodeId);

        Node persisted = reloadNode(nodeId);

        assertEquals(
                epoch,
                persisted.getRegistrationEpoch()
        );

        assertEquals(
                sequence,
                persisted.getLastHeartbeatSequence()
        );

        assertEquals(
                status,
                persisted.getStatus()
        );
    }


    @Test
    void shouldPreserveHistoryAcrossMultipleRotations() {

        Node node = createNode();

        UUID nodeId = node.getId();

        issueCredential(node);

        service.rotateCredential(nodeId);

        IssuedNodeCredential latest =
                service.rotateCredential(nodeId);

        entityManager.flush();

        entityManager.clear();

        assertEquals(
                3L,
                credentialRepository.countByNode_Id(nodeId)
        );

        assertEquals(
                2L,
                credentialRepository
                        .countByNode_IdAndRevokedAtIsNotNull(
                                nodeId
                        )
        );

        assertEquals(
                1L,
                activeCredentialCount(nodeId)
        );

        assertEquals(
                latest.credentialId(),

                credentialRepository
                        .findByNode_IdAndRevokedAtIsNull(
                                nodeId
                        )
                        .orElseThrow()
                        .getId()
        );
    }


    @Test
    void shouldRejectRotationWithoutActiveCredential() {

        Node node = createNode();

        assertFailure(
                Reason.ACTIVE_CREDENTIAL_NOT_FOUND,
                () -> service.rotateCredential(node.getId())
        );
    }


    @Test
    void shouldRejectRotationForMissingNode() {

        assertFailure(
                Reason.NODE_NOT_FOUND,
                () -> service.rotateCredential(
                        UUID.randomUUID()
                )
        );
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {"DISABLED", "REMOVED"}
    )
    void shouldRejectRotationForIneligibleNode(
            NodeStatus status
    ) {

        Node node = createNode();

        UUID nodeId = node.getId();

        issueCredential(node);

        changeNodeStatus(nodeId, status);

        assertFailure(
                Reason.NODE_NOT_ELIGIBLE,
                () -> service.rotateCredential(nodeId)
        );
    }


    // ==========================================
    // Credential revocation: 8 tests
    // ==========================================

    @Test
    void shouldPersistCredentialRevocation() {

        Node node = createNode();

        UUID nodeId = node.getId();

        IssuedNodeCredential issued =
                issueCredential(node);

        service.revokeCredential(
                nodeId,
                "  Security incident  "
        );

        NodeCredential persisted =
                reloadCredential(
                        issued.credentialId()
                );

        assertTrue(persisted.isRevoked());

        assertNotNull(persisted.getRevokedAt());

        assertEquals(
                "Security incident",
                persisted.getRevocationReason()
        );

        assertEquals(
                0L,
                activeCredentialCount(nodeId)
        );

        assertEquals(
                1L,
                credentialRepository.countByNode_Id(nodeId)
        );
    }


    @Test
    void shouldPreserveOriginalRevocationOnRepeatedCalls() {

        Node node = createNode();

        UUID nodeId = node.getId();

        IssuedNodeCredential issued =
                issueCredential(node);

        service.revokeCredential(
                nodeId,
                "Original revocation"
        );

        NodeCredential first =
                reloadCredential(
                        issued.credentialId()
                );

        Instant originalTimestamp =
                first.getRevokedAt();

        service.revokeCredential(
                nodeId,
                "Repeated revocation"
        );

        NodeCredential second =
                reloadCredential(
                        issued.credentialId()
                );

        assertEquals(
                originalTimestamp,
                second.getRevokedAt()
        );

        assertEquals(
                "Original revocation",
                second.getRevocationReason()
        );

        assertEquals(
                0L,
                activeCredentialCount(nodeId)
        );
    }


    @Test
    void shouldExcludeRevokedCredentialFromActiveLookup() {

        Node node = createNode();

        IssuedNodeCredential issued =
                issueCredential(node);

        service.revokeCredential(
                node.getId(),
                "Credential revoked"
        );

        entityManager.flush();

        entityManager.clear();

        assertTrue(
                credentialRepository
                        .findActiveByCredentialHash(
                                secretHasher.hash(
                                        issued.rawCredential()
                                )
                        )
                        .isEmpty()
        );
    }


    @Test
    void shouldAllowRevocationWithoutActiveCredential() {

        Node node = createNode();

        UUID nodeId = node.getId();

        assertDoesNotThrow(
                () -> service.revokeCredential(
                        nodeId,
                        "No credential exists"
                )
        );

        assertEquals(
                0L,
                credentialRepository.countByNode_Id(nodeId)
        );
    }


    @Test
    void shouldRejectRevocationForMissingNode() {

        assertFailure(
                Reason.NODE_NOT_FOUND,
                () -> service.revokeCredential(
                        UUID.randomUUID(),
                        "Security incident"
                )
        );
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {"DISABLED", "REMOVED"}
    )
    void shouldRevokeCredentialForInactiveNode(
            NodeStatus status
    ) {

        Node node = createNode();

        UUID nodeId = node.getId();

        IssuedNodeCredential issued =
                issueCredential(node);

        changeNodeStatus(nodeId, status);

        service.revokeCredential(
                nodeId,
                "Inactive node credential revoked"
        );

        NodeCredential persisted =
                reloadCredential(
                        issued.credentialId()
                );

        assertTrue(persisted.isRevoked());

        assertEquals(
                0L,
                activeCredentialCount(nodeId)
        );

        assertEquals(
                status,
                reloadNode(nodeId).getStatus()
        );
    }


    @Test
    void shouldPreserveLastUsageDuringRevocation() {

        Node node = createNode();

        UUID nodeId = node.getId();

        IssuedNodeCredential issued =
                issueCredential(node);

        Instant lastUsedAt =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);

        int updated =
                credentialRepository.updateLastUsedIfDue(
                        issued.credentialId(),
                        lastUsedAt,
                        lastUsedAt.minusSeconds(60)
                );

        assertEquals(1, updated);

        // Do not clear the persistence context here.
        // The service must refresh stale credential state.

        service.revokeCredential(
                nodeId,
                "Credential revoked after use"
        );

        NodeCredential persisted =
                reloadCredential(
                        issued.credentialId()
                );

        assertEquals(
                lastUsedAt,
                persisted.getLastUsedAt()
        );

        assertTrue(persisted.isRevoked());

        assertFalse(
                persisted.getRevokedAt()
                        .isBefore(lastUsedAt)
        );
    }
}
