
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.repository.EnrollmentTokenRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies real transaction boundaries for enrollment
 * token issuance, consumption and revocation.
 *
 * This class deliberately does not use a class-level
 * Transactional annotation.
 *
 * Committed test fixtures are explicitly cleaned up
 * using their exact identifiers.
 */
@SpringBootTest
@ActiveProfiles("test")
class EnrollmentTokenTransactionTest {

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
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    private TransactionTemplate transactionTemplate;

    private final List<UUID> tokenIds =
            new ArrayList<>();

    private final List<UUID> nodeIds =
            new ArrayList<>();


    // ==========================================
    // Test initialization
    // ==========================================

    @BeforeEach
    void setUp() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive(),
                "Tests must begin outside a transaction"
        );

        transactionTemplate =
                new TransactionTemplate(
                        transactionManager
                );

        transactionTemplate.setTimeout(20);
    }


    // ==========================================
    // Targeted cleanup
    // ==========================================

    @AfterEach
    void cleanUp() {

        if (transactionTemplate == null) {
            return;
        }

        transactionTemplate.executeWithoutResult(
                status -> {

                    // Remove enrollment tokens first
                    // because they may reference nodes.

                    for (UUID tokenId : tokenIds) {

                        jdbcTemplate.update(
                                """
                                DELETE FROM enrollment_tokens
                                WHERE id = ?
                                """,
                                tokenId
                        );
                    }

                    for (UUID nodeId : nodeIds) {

                        jdbcTemplate.update(
                                """
                                DELETE FROM nodes
                                WHERE id = ?
                                """,
                                nodeId
                        );
                    }
                }
        );
    }


    // ==========================================
    // Test fixture helpers
    // ==========================================

    private IssuedEnrollmentToken issueTrackedToken() {

        IssuedEnrollmentToken issued =
                service.issueToken(
                        "Transaction test token",
                        null
                );

        tokenIds.add(issued.tokenId());

        return issued;
    }


    private Node persistTrackedNode() {

        String suffix = UUID.randomUUID()
                .toString();

        Instant now =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);

        Node node = new Node(
                "transaction-node-" + suffix,
                "transaction-host-" + suffix,
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                8192L,
                102400L,
                now
        );

        Node saved =
                nodeRepository.saveAndFlush(node);

        nodeIds.add(saved.getId());

        return saved;
    }


    private EnrollmentToken readToken(UUID tokenId) {

        return transactionTemplate.execute(
                status -> tokenRepository
                        .findById(tokenId)
                        .orElseThrow()
        );
    }


    private static final class SimulatedFailure
            extends RuntimeException {
    }


    // ==========================================
    // 1. Mandatory transaction propagation
    // ==========================================

    @Test
    void shouldRejectLockWithoutTransaction() {

        IssuedEnrollmentToken issued =
                issueTrackedToken();

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        assertThrows(
                IllegalTransactionStateException.class,

                () -> service.lockUsableToken(
                        issued.rawToken()
                )
        );
    }


    @Test
    void shouldRejectConsumptionWithoutTransaction() {

        Instant now =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);

        EnrollmentToken token =
                new EnrollmentToken(
                        secretHasher.hash(
                                secretGenerator.generateSecret()
                        ),
                        "Transient test token",
                        now,
                        now.plus(Duration.ofMinutes(15))
                );

        Node node = new Node(
                "transient-node",
                "transient-host",
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                8192L,
                102400L,
                now
        );

        assertThrows(
                IllegalTransactionStateException.class,

                () -> service.consumeLockedToken(
                        token,
                        node
                )
        );
    }


    // ==========================================
    // 2. Issuance commit and rollback
    // ==========================================

    @Test
    void shouldCommitIssuedToken() {

        IssuedEnrollmentToken issued =
                issueTrackedToken();

        EnrollmentToken persisted =
                readToken(issued.tokenId());

        assertEquals(
                issued.tokenId(),
                persisted.getId()
        );

        assertTrue(
                secretHasher.hash(issued.rawToken())
                        .equals(persisted.getTokenHash()),
                "Persisted hash must match issued token"
        );

        assertFalse(persisted.isConsumed());

        assertFalse(persisted.isRevoked());
    }


    @Test
    void shouldRollbackIssuedTokenOnFailure() {

        assertThrows(
                SimulatedFailure.class,

                () -> transactionTemplate
                        .executeWithoutResult(status -> {

                            IssuedEnrollmentToken issued =
                                    issueTrackedToken();

                            assertTrue(
                                    tokenRepository.existsById(
                                            issued.tokenId()
                                    )
                            );

                            throw new SimulatedFailure();
                        })
        );

        assertEquals(1, tokenIds.size());

        UUID rolledBackId = tokenIds.get(0);

        assertFalse(
                tokenRepository.existsById(
                        rolledBackId
                )
        );
    }


    // ==========================================
    // 3. Consumption commit and rollback
    // ==========================================

    @Test
    void shouldCommitTokenConsumption() {

        IssuedEnrollmentToken issued =
                issueTrackedToken();

        UUID registeredNodeId =
                transactionTemplate.execute(status -> {

                    EnrollmentToken locked =
                            service.lockUsableToken(
                                    issued.rawToken()
                            );

                    Node node = persistTrackedNode();

                    service.consumeLockedToken(
                            locked,
                            node
                    );

                    return node.getId();
                });

        assertNotNull(registeredNodeId);

        assertTrue(
                nodeRepository.existsById(
                        registeredNodeId
                )
        );

        EnrollmentToken persisted =
                readToken(issued.tokenId());

        assertTrue(persisted.isConsumed());

        UUID consumedByNodeId =
                jdbcTemplate.queryForObject(
                        """
                        SELECT consumed_by_node_id
                        FROM enrollment_tokens
                        WHERE id = ?
                        """,
                        UUID.class,
                        issued.tokenId()
                );

        assertEquals(
                registeredNodeId,
                consumedByNodeId
        );
    }


    @Test
    void shouldRollbackFailedRegistration() {

        // Token issuance commits independently.
        IssuedEnrollmentToken issued =
                issueTrackedToken();

        assertThrows(
                SimulatedFailure.class,

                () -> transactionTemplate
                        .executeWithoutResult(status -> {

                            EnrollmentToken locked =
                                    service.lockUsableToken(
                                            issued.rawToken()
                                    );

                            Node node =
                                    persistTrackedNode();

                            service.consumeLockedToken(
                                    locked,
                                    node
                            );

                            assertTrue(
                                    locked.isConsumed()
                            );

                            // Simulate a later registration
                            // operation failing.
                            throw new SimulatedFailure();
                        })
        );

        assertEquals(1, nodeIds.size());

        UUID failedNodeId = nodeIds.get(0);

        assertFalse(
                nodeRepository.existsById(failedNodeId),
                "Failed registration must not leave a node"
        );

        EnrollmentToken persisted =
                readToken(issued.tokenId());

        assertFalse(persisted.isConsumed());

        assertFalse(persisted.isRevoked());

        assertNull(persisted.getConsumedAt());

        assertTrue(
                persisted.isUsable(clock.instant())
        );

        // Verify that the same token can be locked
        // again in a fresh transaction.

        transactionTemplate.executeWithoutResult(
                status -> {

                    EnrollmentToken locked =
                            service.lockUsableToken(
                                    issued.rawToken()
                            );

                    assertEquals(
                            issued.tokenId(),
                            locked.getId()
                    );
                }
        );
    }


    // ==========================================
    // 4. Revocation commit and rollback
    // ==========================================

    @Test
    void shouldCommitTokenRevocation() {

        IssuedEnrollmentToken issued =
                issueTrackedToken();

        service.revokeToken(
                issued.tokenId()
        );

        EnrollmentToken persisted =
                readToken(issued.tokenId());

        assertTrue(persisted.isRevoked());

        assertNotNull(persisted.getRevokedAt());

        assertFalse(persisted.isConsumed());
    }


    @Test
    void shouldRollbackTokenRevocationOnFailure() {

        IssuedEnrollmentToken issued =
                issueTrackedToken();

        assertThrows(
                SimulatedFailure.class,

                () -> transactionTemplate
                        .executeWithoutResult(status -> {

                            service.revokeToken(
                                    issued.tokenId()
                            );

                            EnrollmentToken revoked =
                                    tokenRepository
                                            .findById(
                                                issued.tokenId()
                                            )
                                            .orElseThrow();

                            assertTrue(revoked.isRevoked());

                            throw new SimulatedFailure();
                        })
        );

        EnrollmentToken persisted =
                readToken(issued.tokenId());

        assertFalse(persisted.isRevoked());

        assertNull(persisted.getRevokedAt());

        assertFalse(persisted.isConsumed());

        assertTrue(
                persisted.isUsable(clock.instant())
        );
    }
}
