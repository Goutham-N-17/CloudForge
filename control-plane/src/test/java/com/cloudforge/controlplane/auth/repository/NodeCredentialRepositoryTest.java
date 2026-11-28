package com.cloudforge.controlplane.auth.repository;

import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceUnitUtil;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class NodeCredentialRepositoryTest {

    @Autowired
    private NodeCredentialRepository credentialRepository;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ========================================================
    // A. Deterministic test configuration
    // ========================================================

    private static final Instant TEST_TIME =
            Instant.parse("2026-11-28T10:00:00Z");

    private static final Duration USAGE_INTERVAL =
            Duration.ofSeconds(60);

    private Node node;

    @BeforeEach
    void setUp() {

        assertThat(
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        ).isEqualTo("cloudforge_test");

        node = createNode();
    }

    // ========================================================
    // B. Test data helpers
    // ========================================================

    private Node createNode() {

        return nodeRepository.saveAndFlush(
                new Node(
                        "credential-node-" + UUID.randomUUID(),
                        "test-host",
                        "linux",
                        "amd64",
                        "Ubuntu 24.04",
                        "0.1.0",
                        4000,
                        8192L,
                        102400L,
                        TEST_TIME
                )
        );
    }

    private String createTestHash() {

        return UUID.randomUUID()
                .toString()
                .replace("-", "")
                + UUID.randomUUID()
                .toString()
                .replace("-", "");
    }

    private NodeCredential createCredential() {

        return new NodeCredential(
                node,
                createTestHash(),
                TEST_TIME
        );
    }

    private NodeCredential saveCredential() {

        return credentialRepository.saveAndFlush(
                createCredential()
        );
    }

    private NodeCredential reloadCredential(UUID id) {

        entityManager.flush();
        entityManager.clear();

        return credentialRepository
                .findById(id)
                .orElseThrow();
    }

    private int recordUsage(UUID id, Instant now) {

        return credentialRepository.updateLastUsedIfDue(
                id,
                now,
                now.minus(USAGE_INTERVAL)
        );
    }

    // ========================================================
    // C. Entity persistence tests
    // ========================================================

    @Test
    void shouldGenerateCredentialUuid() {

        NodeCredential credential = createCredential();

        assertThat(credential.getId())
                .isNull();

        NodeCredential saved =
                credentialRepository.saveAndFlush(
                        credential
                );

        assertThat(saved.getId())
                .isNotNull();

        assertThat(
                reloadCredential(saved.getId()).getId()
        ).isEqualTo(saved.getId());
    }

    @Test
    void shouldPersistCredentialHashAndNodeRelationship() {

        NodeCredential credential = createCredential();

        String expectedHash =
                credential.getCredentialHash();

        UUID nodeId = node.getId();

        NodeCredential saved =
                credentialRepository.saveAndFlush(
                        credential
                );

        NodeCredential reloaded =
                reloadCredential(saved.getId());

        assertThat(reloaded.getCredentialHash())
                .isEqualTo(expectedHash)
                .matches("^[0-9a-f]{64}$");

        assertThat(reloaded.getNode().getId())
                .isEqualTo(nodeId);

        assertThat(reloaded.getCreatedAt())
                .isEqualTo(TEST_TIME);
    }

    @Test
    void shouldInitializeActiveCredentialState() {

        NodeCredential saved = saveCredential();

        NodeCredential reloaded =
                reloadCredential(saved.getId());

        assertThat(reloaded.isActive())
                .isTrue();

        assertThat(reloaded.isRevoked())
                .isFalse();

        assertThat(reloaded.getRevokedAt())
                .isNull();

        assertThat(reloaded.getRevocationReason())
                .isNull();

        assertThat(reloaded.getLastUsedAt())
                .isNull();
    }

    @Test
    void shouldRejectInvalidCredentialHashes() {

        assertThatThrownBy(() ->
                new NodeCredential(
                        node,
                        "invalid-hash",
                        TEST_TIME
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                new NodeCredential(
                        node,
                        "G".repeat(64),
                        TEST_TIME
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldVerifyNodeOwnership() {

        NodeCredential saved = saveCredential();

        Node otherNode = createNode();

        assertThat(
                saved.belongsToNode(node.getId())
        ).isTrue();

        assertThat(
                saved.belongsToNode(otherNode.getId())
        ).isFalse();
    }

    // ========================================================
    // D. Credential lookup tests
    // ========================================================

    @Test
    void shouldRetrieveCredentialByHash() {

        NodeCredential saved = saveCredential();

        entityManager.clear();

        NodeCredential found =
                credentialRepository.findByCredentialHash(
                        saved.getCredentialHash()
                ).orElseThrow();

        assertThat(found.getId())
                .isEqualTo(saved.getId());

        assertThat(
                credentialRepository.findByCredentialHash(
                        createTestHash()
                )
        ).isEmpty();
    }

    @Test
    void shouldCheckCredentialHashExistence() {

        NodeCredential saved = saveCredential();

        assertThat(
                credentialRepository.existsByCredentialHash(
                        saved.getCredentialHash()
                )
        ).isTrue();

        assertThat(
                credentialRepository.existsByCredentialHash(
                        createTestHash()
                )
        ).isFalse();
    }

    @Test
    void shouldRetrieveActiveCredentialWithNodeLoaded() {

        NodeCredential saved = saveCredential();

        UUID nodeId = node.getId();

        entityManager.clear();

        NodeCredential found =
                credentialRepository
                        .findActiveByCredentialHash(
                                saved.getCredentialHash()
                        ).orElseThrow();

        PersistenceUnitUtil persistenceUnitUtil =
                entityManager.getEntityManagerFactory()
                        .getPersistenceUnitUtil();

        assertThat(
                persistenceUnitUtil.isLoaded(
                        found,
                        "node"
                )
        ).isTrue();

        assertThat(found.getNode().getId())
                .isEqualTo(nodeId);

        assertThat(found.isActive())
                .isTrue();
    }

    @Test
    void shouldRetrieveActiveCredentialByNodeId() {

        NodeCredential saved = saveCredential();

        NodeCredential active =
                credentialRepository
                        .findByNode_IdAndRevokedAtIsNull(
                                node.getId()
                        ).orElseThrow();

        assertThat(active.getId())
                .isEqualTo(saved.getId());

        assertThat(
                credentialRepository
                        .existsByNode_IdAndRevokedAtIsNull(
                                node.getId()
                        )
        ).isTrue();

        assertThat(
                credentialRepository
                        .existsByNode_IdAndRevokedAtIsNull(
                                UUID.randomUUID()
                        )
        ).isFalse();
    }

    // ========================================================
    // E. Credential revocation
    // ========================================================

    @Test
    void shouldRevokeAndPersistCredential() {

        NodeCredential saved = saveCredential();

        Instant revokedAt =
                TEST_TIME.plusSeconds(120);

        saved.revoke(
                "Administrative revocation",
                revokedAt
        );

        NodeCredential reloaded =
                reloadCredential(saved.getId());

        assertThat(reloaded.isRevoked())
                .isTrue();

        assertThat(reloaded.isActive())
                .isFalse();

        assertThat(reloaded.getRevokedAt())
                .isEqualTo(revokedAt);

        assertThat(reloaded.getRevocationReason())
                .isEqualTo("Administrative revocation");
    }

    @Test
    void shouldExcludeRevokedCredentialFromAuthentication() {

        NodeCredential saved = saveCredential();

        saved.revoke(
                "Security revocation",
                TEST_TIME.plusSeconds(60)
        );

        entityManager.flush();
        entityManager.clear();

        assertThat(
                credentialRepository
                        .findActiveByCredentialHash(
                                saved.getCredentialHash()
                        )
        ).isEmpty();

        assertThat(
                credentialRepository
                        .findByNode_IdAndRevokedAtIsNull(
                                node.getId()
                        )
        ).isEmpty();

        assertThat(
                credentialRepository
                        .existsByNode_IdAndRevokedAtIsNull(
                                node.getId()
                        )
        ).isFalse();

        // Historical credential remains available for auditing.
        assertThat(
                credentialRepository.findByCredentialHash(
                        saved.getCredentialHash()
                )
        ).isPresent();
    }

    @Test
    void shouldRejectInvalidRevocationArguments() {

        NodeCredential credential = createCredential();

        assertThatThrownBy(() ->
                credential.revoke(
                        " ",
                        TEST_TIME.plusSeconds(60)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                credential.revoke(
                        "X".repeat(256),
                        TEST_TIME.plusSeconds(60)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                credential.revoke(
                        "Invalid timestamp",
                        TEST_TIME.minusSeconds(1)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThat(credential.isActive())
                .isTrue();
    }

    @Test
    void shouldPreserveOriginalRevocationDetails() {

        NodeCredential saved = saveCredential();

        Instant originalRevocation =
                TEST_TIME.plusSeconds(60);

        saved.revoke(
                "Original reason",
                originalRevocation
        );

        saved.revoke(
                "Another reason",
                TEST_TIME.plusSeconds(120)
        );

        NodeCredential reloaded =
                reloadCredential(saved.getId());

        assertThat(reloaded.getRevokedAt())
                .isEqualTo(originalRevocation);

        assertThat(reloaded.getRevocationReason())
                .isEqualTo("Original reason");
    }

    // ========================================================
    // F. Pessimistic locking
    // ========================================================

    @Test
    void shouldAcquireCredentialLocks() {

        NodeCredential saved = saveCredential();

        UUID credentialId = saved.getId();
        UUID nodeId = node.getId();

        entityManager.clear();

        NodeCredential lockedByNode =
                credentialRepository
                        .findActiveByNodeIdForUpdate(
                                nodeId
                        ).orElseThrow();

        assertThat(lockedByNode.getId())
                .isEqualTo(credentialId);

        assertThat(
                entityManager.getLockMode(lockedByNode)
        ).isEqualTo(
                LockModeType.PESSIMISTIC_WRITE
        );

        entityManager.clear();

        NodeCredential lockedById =
                credentialRepository.findByIdForUpdate(
                        credentialId
                ).orElseThrow();

        assertThat(lockedById.getId())
                .isEqualTo(credentialId);

        assertThat(
                entityManager.getLockMode(lockedById)
        ).isEqualTo(
                LockModeType.PESSIMISTIC_WRITE
        );
    }

    // ========================================================
    // G. Credential rotation and history
    // ========================================================

    @Test
    void shouldRotateCredentialSuccessfully() {

        NodeCredential original = saveCredential();

        UUID nodeId = node.getId();
        UUID originalId = original.getId();

        entityManager.clear();

        Node lockedNode =
                nodeRepository.findByIdForUpdate(
                        nodeId
                ).orElseThrow();

        NodeCredential current =
                credentialRepository
                        .findActiveByNodeIdForUpdate(
                                nodeId
                        ).orElseThrow();

        assertThat(current.getId())
                .isEqualTo(originalId);

        Instant rotationTime =
                TEST_TIME.plusSeconds(120);

        current.revoke(
                "Credential rotation",
                rotationTime
        );

        credentialRepository.flush();

        NodeCredential replacement =
                credentialRepository.saveAndFlush(
                        new NodeCredential(
                                lockedNode,
                                createTestHash(),
                                rotationTime
                        )
                );

        UUID replacementId = replacement.getId();

        entityManager.clear();

        NodeCredential active =
                credentialRepository
                        .findByNode_IdAndRevokedAtIsNull(
                                nodeId
                        ).orElseThrow();

        assertThat(active.getId())
                .isEqualTo(replacementId)
                .isNotEqualTo(originalId);

        assertThat(
                credentialRepository.findById(originalId)
                        .orElseThrow()
                        .isRevoked()
        ).isTrue();

        assertThat(
                credentialRepository
                        .findActiveByCredentialHash(
                                original.getCredentialHash()
                        )
        ).isEmpty();

        assertThat(
                credentialRepository.countByNode_Id(nodeId)
        ).isEqualTo(2L);
    }

    @Test
    void shouldRetrieveCredentialHistoryAndCounts() {

        long initialActiveCount =
                credentialRepository.countByRevokedAtIsNull();

        NodeCredential original = saveCredential();

        original.revoke(
                "Rotation test",
                TEST_TIME.plusSeconds(60)
        );

        credentialRepository.flush();

        NodeCredential replacement =
                credentialRepository.saveAndFlush(
                        new NodeCredential(
                                node,
                                createTestHash(),
                                TEST_TIME.plusSeconds(60)
                        )
                );

        entityManager.clear();

        Page<NodeCredential> history =
                credentialRepository
                        .findByNode_IdOrderByCreatedAtDescIdDesc(
                                node.getId(),
                                PageRequest.of(0, 10)
                        );

        assertThat(history.getContent())
                .extracting(NodeCredential::getId)
                .containsExactly(
                        replacement.getId(),
                        original.getId()
                );

        assertThat(history.getTotalElements())
                .isEqualTo(2L);

        assertThat(
                credentialRepository.countByNode_Id(
                        node.getId()
                )
        ).isEqualTo(2L);

        assertThat(
                credentialRepository
                        .countByNode_IdAndRevokedAtIsNotNull(
                                node.getId()
                        )
        ).isEqualTo(1L);

        assertThat(
                credentialRepository.countByRevokedAtIsNull()
        ).isEqualTo(initialActiveCount + 1);
    }

    // ========================================================
    // H. Credential usage timestamp management
    // ========================================================

    @Test
    void shouldValidateUsageTimestampEligibility() {

        NodeCredential saved = saveCredential();

        Instant firstUsage =
                TEST_TIME.plusSeconds(10);

        assertThat(
                saved.shouldUpdateLastUsed(
                        TEST_TIME.minusSeconds(1),
                        USAGE_INTERVAL
                )
        ).isFalse();

        assertThat(
                saved.shouldUpdateLastUsed(
                        firstUsage,
                        USAGE_INTERVAL
                )
        ).isTrue();

        assertThat(recordUsage(
                saved.getId(),
                firstUsage
        )).isEqualTo(1);

        NodeCredential reloaded =
                reloadCredential(saved.getId());

        assertThat(
                reloaded.shouldUpdateLastUsed(
                        firstUsage.plusSeconds(59),
                        USAGE_INTERVAL
                )
        ).isFalse();

        assertThat(
                reloaded.shouldUpdateLastUsed(
                        firstUsage.plusSeconds(60),
                        USAGE_INTERVAL
                )
        ).isTrue();

        reloaded.revoke(
                "Usage eligibility test",
                firstUsage.plusSeconds(60)
        );

        assertThat(
                reloaded.shouldUpdateLastUsed(
                        firstUsage.plusSeconds(120),
                        USAGE_INTERVAL
                )
        ).isFalse();
    }

    @Test
    void shouldRecordFirstCredentialUsage() {

        NodeCredential saved = saveCredential();

        UUID credentialId = saved.getId();

        Instant usedAt =
                TEST_TIME.plusSeconds(10);

        int updatedRows =
                recordUsage(credentialId, usedAt);

        assertThat(updatedRows)
                .isEqualTo(1);

        NodeCredential reloaded =
                reloadCredential(credentialId);

        assertThat(reloaded.getLastUsedAt())
                .isEqualTo(usedAt);
    }

    @Test
    void shouldEnforceUsageUpdateInterval() {

        NodeCredential saved = saveCredential();

        UUID credentialId = saved.getId();

        Instant firstUsage =
                TEST_TIME.plusSeconds(10);

        assertThat(
                recordUsage(credentialId, firstUsage)
        ).isEqualTo(1);

        assertThat(
                recordUsage(
                        credentialId,
                        firstUsage.plusSeconds(30)
                )
        ).isZero();

        assertThat(
                recordUsage(
                        credentialId,
                        firstUsage.plusSeconds(59)
                )
        ).isZero();

        assertThat(
                reloadCredential(credentialId)
                        .getLastUsedAt()
        ).isEqualTo(firstUsage);

        Instant nextUsage =
                firstUsage.plusSeconds(60);

        assertThat(
                recordUsage(credentialId, nextUsage)
        ).isEqualTo(1);

        assertThat(
                reloadCredential(credentialId)
                        .getLastUsedAt()
        ).isEqualTo(nextUsage);

        assertThat(
                recordUsage(credentialId, nextUsage)
        ).isZero();
    }

    @Test
    void shouldPreventInvalidAndRevokedUsageUpdates() {

        NodeCredential saved = saveCredential();

        UUID credentialId = saved.getId();

        assertThat(
                recordUsage(
                        credentialId,
                        TEST_TIME.minusSeconds(1)
                )
        ).isZero();

        assertThat(
                recordUsage(
                        UUID.randomUUID(),
                        TEST_TIME.plusSeconds(10)
                )
        ).isZero();

        Instant firstUsage =
                TEST_TIME.plusSeconds(120);

        assertThat(
                recordUsage(credentialId, firstUsage)
        ).isEqualTo(1);

        assertThat(
                recordUsage(
                        credentialId,
                        firstUsage.minusSeconds(60)
                )
        ).isZero();

        NodeCredential reloaded =
                reloadCredential(credentialId);

        assertThat(reloaded.getLastUsedAt())
                .isEqualTo(firstUsage);

        reloaded.revoke(
                "Usage update revocation test",
                TEST_TIME.plusSeconds(180)
        );

        credentialRepository.flush();

        assertThat(
                recordUsage(
                        credentialId,
                        TEST_TIME.plusSeconds(300)
                )
        ).isZero();

        NodeCredential finalState =
                reloadCredential(credentialId);

        assertThat(finalState.isRevoked())
                .isTrue();

        assertThat(finalState.getLastUsedAt())
                .isEqualTo(firstUsage);
    }
}