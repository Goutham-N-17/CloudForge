package com.cloudforge.controlplane.auth.repository;

import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class EnrollmentTokenRepositoryTest {

    @Autowired
    private EnrollmentTokenRepository tokenRepository;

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

    private static final Instant EXPIRATION_TIME =
            TEST_TIME.plusSeconds(900);

    @BeforeEach
    void verifyTestDatabase() {

        assertThat(
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        ).isEqualTo("cloudforge_test");
    }

    // ========================================================
    // B. Test data helpers
    // ========================================================

    private String createTestHash() {

        return UUID.randomUUID()
                .toString()
                .replace("-", "")
                + UUID.randomUUID()
                .toString()
                .replace("-", "");
    }

    private EnrollmentToken createToken() {

        return new EnrollmentToken(
                createTestHash(),
                "Test enrollment token",
                TEST_TIME,
                EXPIRATION_TIME
        );
    }

    private EnrollmentToken saveToken() {

        return tokenRepository.saveAndFlush(
                createToken()
        );
    }

    private EnrollmentToken persistAndReload(
            EnrollmentToken token
    ) {

        EnrollmentToken saved =
                tokenRepository.saveAndFlush(token);

        UUID tokenId = saved.getId();

        entityManager.clear();

        return tokenRepository
                .findById(tokenId)
                .orElseThrow();
    }

    private Node createNode() {

        return nodeRepository.saveAndFlush(
                new Node(
                        "enrollment-node-" + UUID.randomUUID(),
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

    // ========================================================
    // C. Entity persistence tests
    // ========================================================

    @Test
    void shouldGenerateEnrollmentTokenUuid() {

        EnrollmentToken token = createToken();

        assertThat(token.getId())
                .isNull();

        EnrollmentToken saved =
                persistAndReload(token);

        assertThat(saved.getId())
                .isNotNull();
    }

    @Test
    void shouldPersistTokenHashAndDescription() {

        EnrollmentToken token = createToken();

        String expectedHash = token.getTokenHash();

        EnrollmentToken saved =
                persistAndReload(token);

        assertThat(saved.getTokenHash())
                .isEqualTo(expectedHash)
                .matches("^[0-9a-f]{64}$");

        assertThat(saved.getDescription())
                .isEqualTo("Test enrollment token");
    }

    @Test
    void shouldPersistTokenTimestamps() {

        EnrollmentToken saved =
                persistAndReload(createToken());

        assertThat(saved.getCreatedAt())
                .isEqualTo(TEST_TIME);

        assertThat(saved.getExpiresAt())
                .isEqualTo(EXPIRATION_TIME);
    }

    @Test
    void shouldInitializeUnusedTokenState() {

        EnrollmentToken saved =
                persistAndReload(createToken());

        assertThat(saved.getConsumedAt())
                .isNull();

        assertThat(saved.getRevokedAt())
                .isNull();

        assertThat(saved.getConsumedByNode())
                .isNull();

        assertThat(saved.isConsumed())
                .isFalse();

        assertThat(saved.isRevoked())
                .isFalse();

        assertThat(saved.isUsable(TEST_TIME))
                .isTrue();
    }

    // ========================================================
    // D. Constructor validation
    // ========================================================

    @Test
    void shouldRejectInvalidTokenHashes() {

        assertThatThrownBy(() ->
                new EnrollmentToken(
                        "invalid-hash",
                        "Invalid token",
                        TEST_TIME,
                        EXPIRATION_TIME
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                new EnrollmentToken(
                        "G".repeat(64),
                        "Invalid hexadecimal token",
                        TEST_TIME,
                        EXPIRATION_TIME
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectInvalidExpirationTimestamps() {

        assertThatThrownBy(() ->
                new EnrollmentToken(
                        createTestHash(),
                        "Invalid expiration",
                        TEST_TIME,
                        TEST_TIME
                )
        ).isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() ->
                new EnrollmentToken(
                        createTestHash(),
                        "Invalid expiration",
                        TEST_TIME,
                        TEST_TIME.minusSeconds(1)
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    // ========================================================
    // E. Token validity and expiration
    // ========================================================

    @Test
    void shouldValidateTokenUsabilityBoundaries() {

        EnrollmentToken token = createToken();

        assertThat(
                token.isUsable(TEST_TIME.minusSeconds(1))
        ).isFalse();

        assertThat(
                token.isUsable(TEST_TIME)
        ).isTrue();

        assertThat(
                token.isUsable(
                        EXPIRATION_TIME.minusNanos(1)
                )
        ).isTrue();

        assertThat(
                token.isUsable(EXPIRATION_TIME)
        ).isFalse();

        assertThat(
                token.isExpired(EXPIRATION_TIME)
        ).isTrue();

        assertThat(
                token.isExpired(
                        EXPIRATION_TIME.plusSeconds(1)
                )
        ).isTrue();
    }

    @Test
    void shouldRejectExpiredTokenConsumption() {

        EnrollmentToken token = saveToken();

        Node node = createNode();

        assertThatThrownBy(() ->
                token.consume(node, EXPIRATION_TIME)
        ).isInstanceOf(IllegalStateException.class);

        assertThat(token.isConsumed())
                .isFalse();

        assertThat(token.getConsumedByNode())
                .isNull();
    }

    // ========================================================
    // F. Token consumption
    // ========================================================

    @Test
    void shouldConsumeAndPersistToken() {

        EnrollmentToken token = saveToken();

        Node node = createNode();

        UUID nodeId = node.getId();

        Instant consumedAt =
                TEST_TIME.plusSeconds(60);

        token.consume(node, consumedAt);

        EnrollmentToken saved =
                persistAndReload(token);

        assertThat(saved.isConsumed())
                .isTrue();

        assertThat(saved.getConsumedAt())
                .isEqualTo(consumedAt);

        assertThat(saved.getConsumedByNode().getId())
                .isEqualTo(nodeId);

        assertThat(saved.isUsable(consumedAt))
                .isFalse();

        assertThat(saved.getRevokedAt())
                .isNull();
    }

    @Test
    void shouldRejectRepeatedTokenConsumption() {

        EnrollmentToken token = saveToken();

        Node firstNode = createNode();
        Node secondNode = createNode();

        Instant firstConsumption =
                TEST_TIME.plusSeconds(60);

        token.consume(firstNode, firstConsumption);

        assertThatThrownBy(() ->
                token.consume(
                        secondNode,
                        TEST_TIME.plusSeconds(120)
                )
        ).isInstanceOf(IllegalStateException.class);

        assertThat(token.getConsumedAt())
                .isEqualTo(firstConsumption);

        assertThat(token.getConsumedByNode().getId())
                .isEqualTo(firstNode.getId());
    }

    // ========================================================
    // G. Token revocation
    // ========================================================

    @Test
    void shouldRevokeAndPersistToken() {

        EnrollmentToken token = saveToken();

        Instant revokedAt =
                TEST_TIME.plusSeconds(60);

        token.revoke(revokedAt);

        EnrollmentToken saved =
                persistAndReload(token);

        assertThat(saved.isRevoked())
                .isTrue();

        assertThat(saved.getRevokedAt())
                .isEqualTo(revokedAt);

        assertThat(saved.isUsable(revokedAt))
                .isFalse();

        assertThat(saved.isConsumed())
                .isFalse();

        assertThat(saved.getConsumedByNode())
                .isNull();
    }

    @Test
    void shouldRejectConsumptionOfRevokedToken() {

        EnrollmentToken token = saveToken();

        Node node = createNode();

        token.revoke(
                TEST_TIME.plusSeconds(60)
        );

        assertThatThrownBy(() ->
                token.consume(
                        node,
                        TEST_TIME.plusSeconds(120)
                )
        ).isInstanceOf(IllegalStateException.class);

        assertThat(token.isConsumed())
                .isFalse();

        assertThat(token.isRevoked())
                .isTrue();
    }

    @Test
    void shouldRejectRevocationOfConsumedToken() {

        EnrollmentToken token = saveToken();

        Node node = createNode();

        token.consume(
                node,
                TEST_TIME.plusSeconds(60)
        );

        assertThatThrownBy(() ->
                token.revoke(
                        TEST_TIME.plusSeconds(120)
                )
        ).isInstanceOf(IllegalStateException.class);

        assertThat(token.isConsumed())
                .isTrue();

        assertThat(token.isRevoked())
                .isFalse();
    }

    // ========================================================
    // H. Repository lookup queries
    // ========================================================

    @Test
    void shouldRetrieveTokenByHash() {

        EnrollmentToken saved =
                persistAndReload(createToken());

        EnrollmentToken found =
                tokenRepository.findByTokenHash(
                        saved.getTokenHash()
                ).orElseThrow();

        assertThat(found.getId())
                .isEqualTo(saved.getId());

        assertThat(
                tokenRepository.findByTokenHash(
                        createTestHash()
                )
        ).isEmpty();
    }

    @Test
    void shouldCheckTokenHashExistence() {

        EnrollmentToken saved = saveToken();

        assertThat(
                tokenRepository.existsByTokenHash(
                        saved.getTokenHash()
                )
        ).isTrue();

        assertThat(
                tokenRepository.existsByTokenHash(
                        createTestHash()
                )
        ).isFalse();
    }

    // ========================================================
    // I. Pessimistic locking queries
    // ========================================================

    @Test
    void shouldRetrieveAndLockTokenByHash() {

        EnrollmentToken saved = saveToken();

        UUID tokenId = saved.getId();

        String tokenHash = saved.getTokenHash();

        entityManager.clear();

        EnrollmentToken locked =
                tokenRepository.findByHashForUpdate(
                        tokenHash
                ).orElseThrow();

        assertThat(locked.getId())
                .isEqualTo(tokenId);

        assertThat(
                entityManager.getLockMode(locked)
        ).isEqualTo(
                LockModeType.PESSIMISTIC_WRITE
        );
    }

    @Test
    void shouldRetrieveAndLockTokenById() {

        EnrollmentToken saved = saveToken();

        UUID tokenId = saved.getId();

        entityManager.clear();

        EnrollmentToken locked =
                tokenRepository.findByIdForUpdate(
                        tokenId
                ).orElseThrow();

        assertThat(locked.getId())
                .isEqualTo(tokenId);

        assertThat(
                entityManager.getLockMode(locked)
        ).isEqualTo(
                LockModeType.PESSIMISTIC_WRITE
        );
    }

    // ========================================================
    // J. Usable and expired token queries
    // ========================================================

    @Test
    void shouldRetrieveAndCountUsableTokens() {

        assertThat(tokenRepository.count())
                .as("Requires an empty token test table")
                .isZero();

        EnrollmentToken usable = saveToken();

        EnrollmentToken consumed = saveToken();

        EnrollmentToken revoked = saveToken();

        Node node = createNode();

        consumed.consume(
                node,
                TEST_TIME.plusSeconds(30)
        );

        revoked.revoke(
                TEST_TIME.plusSeconds(30)
        );

        EnrollmentToken expired =
                tokenRepository.saveAndFlush(
                        new EnrollmentToken(
                                createTestHash(),
                                "Expired token",
                                TEST_TIME.minusSeconds(600),
                                TEST_TIME
                        )
                );

        EnrollmentToken future =
                tokenRepository.saveAndFlush(
                        new EnrollmentToken(
                                createTestHash(),
                                "Future token",
                                TEST_TIME.plusSeconds(120),
                                TEST_TIME.plusSeconds(1020)
                        )
                );

        entityManager.flush();
        entityManager.clear();

        Instant now = TEST_TIME.plusSeconds(60);

        Page<EnrollmentToken> result =
                tokenRepository.findUsableTokens(
                        now,
                        PageRequest.of(0, 20)
                );

        assertThat(result.getContent())
                .extracting(EnrollmentToken::getId)
                .containsExactly(usable.getId());

        assertThat(result.getContent())
                .extracting(EnrollmentToken::getId)
                .doesNotContain(
                        consumed.getId(),
                        revoked.getId(),
                        expired.getId(),
                        future.getId()
                );

        assertThat(
                tokenRepository.countUsableTokens(now)
        ).isEqualTo(1L);
    }

    @Test
    void shouldRetrieveExpiredUnusedTokens() {

        assertThat(tokenRepository.count())
                .as("Requires an empty token test table")
                .isZero();

        EnrollmentToken expired = saveToken();

        EnrollmentToken consumed = saveToken();

        EnrollmentToken revoked = saveToken();

        Node node = createNode();

        consumed.consume(
                node,
                TEST_TIME.plusSeconds(60)
        );

        revoked.revoke(
                TEST_TIME.plusSeconds(60)
        );

        EnrollmentToken stillUsable =
                tokenRepository.saveAndFlush(
                        new EnrollmentToken(
                                createTestHash(),
                                "Long-lived test token",
                                TEST_TIME,
                                EXPIRATION_TIME.plusSeconds(600)
                        )
                );

        entityManager.flush();
        entityManager.clear();

        Page<EnrollmentToken> result =
                tokenRepository.findExpiredUnusedTokens(
                        EXPIRATION_TIME,
                        PageRequest.of(0, 20)
                );

        assertThat(result.getContent())
                .extracting(EnrollmentToken::getId)
                .containsExactly(expired.getId());

        assertThat(result.getContent())
                .extracting(EnrollmentToken::getId)
                .doesNotContain(
                        consumed.getId(),
                        revoked.getId(),
                        stillUsable.getId()
                );
    }

    // ========================================================
    // K. Registration auditing
    // ========================================================

    @Test
    void shouldVerifyRegistrationAuditQueries() {

        long initialConsumed =
                tokenRepository.countByConsumedAtIsNotNull();

        long initialRevoked =
                tokenRepository.countByRevokedAtIsNotNull();

        EnrollmentToken consumed = saveToken();

        EnrollmentToken revoked = saveToken();

        Node node = createNode();

        UUID nodeId = node.getId();

        consumed.consume(
                node,
                TEST_TIME.plusSeconds(60)
        );

        revoked.revoke(
                TEST_TIME.plusSeconds(120)
        );

        entityManager.flush();
        entityManager.clear();

        EnrollmentToken audited =
                tokenRepository.findByConsumedByNode_Id(
                        nodeId
                ).orElseThrow();

        assertThat(audited.getId())
                .isEqualTo(consumed.getId());

        assertThat(
                tokenRepository.countByConsumedAtIsNotNull()
        ).isEqualTo(initialConsumed + 1);

        assertThat(
                tokenRepository.countByRevokedAtIsNotNull()
        ).isEqualTo(initialRevoked + 1);

        assertThat(
                tokenRepository.findByConsumedByNode_Id(
                        UUID.randomUUID()
                )
        ).isEmpty();
    }
}