
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException.Reason;
import com.cloudforge.controlplane.auth.repository.EnrollmentTokenRepository;
import com.cloudforge.controlplane.config.SecurityProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PostgreSQL integration tests for the production
 * enrollment token service.
 *
 * All tests execute within test-managed transactions.
 * Spring rolls back those transactions after each test.
 *
 * Actual commit and cross-transaction behavior are
 * verified in separate transaction integration tests.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class EnrollmentTokenServiceIntegrationTest {

    @Autowired
    private EnrollmentTokenService service;

    @Autowired
    private EnrollmentTokenRepository tokenRepository;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private SecretGenerator secretGenerator;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private SecurityProperties securityProperties;

    @Autowired
    private Clock clock;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @PersistenceContext
    private EntityManager entityManager;


    // ==========================================
    // Database safety verification
    // ==========================================

    @BeforeEach
    void verifyTestDatabase() {

        String database =
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                );

        assertEquals(
                "cloudforge_test",
                database,
                "Integration tests must use the test database"
        );
    }


    // ==========================================
    // Test fixture helpers
    // ==========================================

    private EnrollmentToken reloadToken(UUID tokenId) {

        entityManager.flush();

        entityManager.clear();

        return tokenRepository.findById(tokenId)
                .orElseThrow();
    }


    private Node persistNode() {

        String suffix = UUID.randomUUID()
                .toString()
                .substring(0, 12);

        Instant now = clock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        Node node = new Node(
                "integration-node-" + suffix,
                "integration-host-" + suffix,
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                8192L,
                102400L,
                now
        );

        return nodeRepository.saveAndFlush(node);
    }


    private IssuedEnrollmentToken issueDefaultToken() {

        return service.issueToken(
                "Integration test enrollment",
                null
        );
    }


    private String persistExpiredToken() {

        String rawToken =
                secretGenerator.generateSecret();

        Instant now =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);

        EnrollmentToken expired =
                new EnrollmentToken(
                        secretHasher.hash(rawToken),
                        "Expired integration test token",
                        now.minus(Duration.ofMinutes(20)),
                        now.minus(Duration.ofMinutes(5))
                );

        tokenRepository.saveAndFlush(expired);

        entityManager.clear();

        return rawToken;
    }


    // ==========================================
    // 1. Database verification
    // ==========================================

    @Test
    void shouldUseDedicatedTestDatabase() {

        String database =
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                );

        assertEquals("cloudforge_test", database);
    }


    // ==========================================
    // 2. Token issuance and persistence
    // ==========================================

    @Test
    void shouldPersistTokenWithDefaultLifetime() {

        IssuedEnrollmentToken issued =
                issueDefaultToken();

        EnrollmentToken persisted =
                reloadToken(issued.tokenId());

        assertNotNull(persisted.getId());

        assertEquals(
                issued.tokenId(),
                persisted.getId()
        );

        assertEquals(
                issued.createdAt(),
                persisted.getCreatedAt()
        );

        assertEquals(
                issued.expiresAt(),
                persisted.getExpiresAt()
        );

        assertEquals(
                securityProperties.enrollment()
                        .defaultLifetime(),

                Duration.between(
                        persisted.getCreatedAt(),
                        persisted.getExpiresAt()
                )
        );

        assertFalse(persisted.isConsumed());

        assertFalse(persisted.isRevoked());

        assertNull(persisted.getConsumedByNode());
    }


    @Test
    void shouldPersistTokenWithCustomLifetime() {

        Duration requestedLifetime =
                Duration.ofMinutes(30);

        IssuedEnrollmentToken issued =
                service.issueToken(
                        "Custom lifetime",
                        requestedLifetime
                );

        EnrollmentToken persisted =
                reloadToken(issued.tokenId());

        assertEquals(
                requestedLifetime,

                Duration.between(
                        persisted.getCreatedAt(),
                        persisted.getExpiresAt()
                )
        );
    }


    @Test
    void shouldStoreOnlyHashInTokenHashColumn() {

        IssuedEnrollmentToken issued =
                issueDefaultToken();

        String storedHash =
                jdbcTemplate.queryForObject(
                        """
                        SELECT token_hash
                        FROM enrollment_tokens
                        WHERE id = ?
                        """,
                        String.class,
                        issued.tokenId()
                );

        assertNotNull(storedHash);

        assertEquals(64, storedHash.length());

        assertTrue(
                storedHash.matches("[0-9a-f]{64}")
        );

        assertTrue(
                secretHasher.hash(issued.rawToken())
                        .equals(storedHash),
                "Persisted token hash does not match"
        );

        assertFalse(
                issued.rawToken().equals(storedHash),
                "Database contains raw token"
        );
    }


    @Test
    void shouldGenerateUniqueTokens() {

        IssuedEnrollmentToken first =
                issueDefaultToken();

        IssuedEnrollmentToken second =
                issueDefaultToken();

        assertNotEquals(
                first.tokenId(),
                second.tokenId()
        );

        assertFalse(
                first.rawToken().equals(second.rawToken()),
                "Generated tokens must differ"
        );

        EnrollmentToken firstPersisted =
                reloadToken(first.tokenId());

        EnrollmentToken secondPersisted =
                reloadToken(second.tokenId());

        assertFalse(
                firstPersisted.getTokenHash()
                        .equals(secondPersisted.getTokenHash()),
                "Persisted hashes must differ"
        );
    }


    @Test
    void shouldPersistNormalizedDescription() {

        IssuedEnrollmentToken issued =
                service.issueToken(
                        "   Local worker enrollment   ",
                        null
                );

        EnrollmentToken persisted =
                reloadToken(issued.tokenId());

        assertEquals(
                "Local worker enrollment",
                persisted.getDescription()
        );
    }


    // ==========================================
    // 3. Lock acquisition
    // ==========================================

    @Test
    void shouldAcquirePessimisticWriteLock() {

        IssuedEnrollmentToken issued =
                issueDefaultToken();

        entityManager.clear();

        EnrollmentToken locked =
                service.lockUsableToken(
                        issued.rawToken()
                );

        assertEquals(
                issued.tokenId(),
                locked.getId()
        );

        assertTrue(
                entityManager.contains(locked)
        );

        assertEquals(
                LockModeType.PESSIMISTIC_WRITE,
                entityManager.getLockMode(locked)
        );

        assertTrue(
                locked.isUsable(clock.instant())
        );
    }


    // ==========================================
    // 4. Token consumption
    // ==========================================

    @Test
    void shouldPersistTokenConsumption() {

        IssuedEnrollmentToken issued =
                issueDefaultToken();

        entityManager.clear();

        EnrollmentToken locked =
                service.lockUsableToken(
                        issued.rawToken()
                );

        Node node = persistNode();

        UUID nodeId = node.getId();

        service.consumeLockedToken(
                locked,
                node
        );

        EnrollmentToken persisted =
                reloadToken(issued.tokenId());

        assertTrue(persisted.isConsumed());

        assertFalse(persisted.isRevoked());

        assertNotNull(persisted.getConsumedAt());

        assertNotNull(persisted.getConsumedByNode());

        assertEquals(
                nodeId,
                persisted.getConsumedByNode().getId()
        );

        assertFalse(
                persisted.getConsumedAt()
                        .isBefore(persisted.getCreatedAt())
        );

        assertTrue(
                persisted.getConsumedAt()
                        .isBefore(persisted.getExpiresAt())
        );

        UUID storedNodeId =
                jdbcTemplate.queryForObject(
                        """
                        SELECT consumed_by_node_id
                        FROM enrollment_tokens
                        WHERE id = ?
                        """,
                        UUID.class,
                        issued.tokenId()
                );

        assertEquals(nodeId, storedNodeId);
    }


    // ==========================================
    // 5. Token revocation
    // ==========================================

    @Test
    void shouldPersistTokenRevocation() {

        IssuedEnrollmentToken issued =
                issueDefaultToken();

        entityManager.clear();

        service.revokeToken(issued.tokenId());

        EnrollmentToken persisted =
                reloadToken(issued.tokenId());

        assertTrue(persisted.isRevoked());

        assertNotNull(persisted.getRevokedAt());

        assertFalse(persisted.isConsumed());

        assertNull(persisted.getConsumedByNode());

        assertFalse(
                persisted.isUsable(clock.instant())
        );
    }


    @Test
    void shouldPreserveRevocationTimestamp() {

        IssuedEnrollmentToken issued =
                issueDefaultToken();

        entityManager.clear();

        service.revokeToken(issued.tokenId());

        EnrollmentToken first =
                reloadToken(issued.tokenId());

        Instant originalRevocation =
                first.getRevokedAt();

        assertNotNull(originalRevocation);

        entityManager.clear();

        service.revokeToken(issued.tokenId());

        EnrollmentToken second =
                reloadToken(issued.tokenId());

        assertEquals(
                originalRevocation,
                second.getRevokedAt()
        );
    }


    @Test
    void shouldRevokeExpiredUnusedToken() {

        String rawToken =
                persistExpiredToken();

        UUID tokenId =
                tokenRepository.findByTokenHash(
                        secretHasher.hash(rawToken)
                ).orElseThrow().getId();

        entityManager.clear();

        service.revokeToken(tokenId);

        EnrollmentToken persisted =
                reloadToken(tokenId);

        assertTrue(
                persisted.isExpired(clock.instant())
        );

        assertTrue(persisted.isRevoked());

        assertFalse(persisted.isConsumed());
    }


    // ==========================================
    // 6. Invalid lifecycle operations
    // ==========================================

    @Test
    void shouldRejectRevokedToken() {

        IssuedEnrollmentToken issued =
                issueDefaultToken();

        entityManager.clear();

        service.revokeToken(issued.tokenId());

        entityManager.clear();

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                issued.rawToken()
                        )
                );

        assertEquals(
                Reason.TOKEN_REVOKED,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectConsumedToken() {

        IssuedEnrollmentToken issued =
                issueDefaultToken();

        entityManager.clear();

        EnrollmentToken locked =
                service.lockUsableToken(
                        issued.rawToken()
                );

        Node node = persistNode();

        service.consumeLockedToken(locked, node);

        entityManager.clear();

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                issued.rawToken()
                        )
                );

        assertEquals(
                Reason.TOKEN_CONSUMED,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectExpiredToken() {

        String rawToken =
                persistExpiredToken();

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                rawToken
                        )
                );

        assertEquals(
                Reason.TOKEN_EXPIRED,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectRevocationOfConsumedToken() {

        IssuedEnrollmentToken issued =
                issueDefaultToken();

        entityManager.clear();

        EnrollmentToken locked =
                service.lockUsableToken(
                        issued.rawToken()
                );

        Node node = persistNode();

        service.consumeLockedToken(locked, node);

        entityManager.clear();

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.revokeToken(
                                issued.tokenId()
                        )
                );

        assertEquals(
                Reason.REVOCATION_NOT_ALLOWED,
                exception.getReason()
        );
    }


    // ==========================================
    // 7. Invalid request handling
    // ==========================================

    @Test
    void shouldRejectMalformedToken() {

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                "malformed-integration-token"
                        )
                );

        assertEquals(
                Reason.INVALID_TOKEN,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectUnknownToken() {

        String unknownToken =
                secretGenerator.generateSecret();

        assertFalse(
                tokenRepository.existsByTokenHash(
                        secretHasher.hash(unknownToken)
                )
        );

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.lockUsableToken(
                                unknownToken
                        )
                );

        assertEquals(
                Reason.INVALID_TOKEN,
                exception.getReason()
        );
    }


    @Test
    void shouldRejectInvalidIssuanceLifetime() {

        EnrollmentTokenException exception =
                assertThrows(
                        EnrollmentTokenException.class,

                        () -> service.issueToken(
                                "Invalid lifetime",
                                Duration.ofSeconds(30)
                        )
                );

        assertEquals(
                Reason.INVALID_LIFETIME,
                exception.getReason()
        );
    }
}
