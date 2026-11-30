
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Verifies actual credential transaction boundaries.
 *
 * Unlike ordinary integration tests, this class does
 * not use class-level @Transactional.
 *
 * Transactions are explicitly committed or rolled
 * back using TransactionTemplate.
 */
@SpringBootTest
@ActiveProfiles("test")
class NodeCredentialTransactionTest {

    @Autowired
    private NodeCredentialService service;

    @Autowired
    private EnrollmentTokenService enrollmentService;

    @Autowired
    private NodeRepository nodeRepository;


    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private Clock clock;

    // Real generator except during controlled
    // replacement collision testing.

    @MockitoSpyBean
    private SecretGenerator secretGenerator;

    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdNodeIds =
            new ArrayList<>();

    private final List<UUID> createdTokenIds =
            new ArrayList<>();


    // ==========================================
    // Test initialization and cleanup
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

        transactionTemplate =
                new TransactionTemplate(
                        transactionManager
                );

        transactionTemplate.setTimeout(20);

        createdNodeIds.clear();

        createdTokenIds.clear();
    }


    @AfterEach
    void cleanUp() {

        if (transactionTemplate == null) {
            return;
        }

        transactionTemplate.executeWithoutResult(
                status -> {

                    for (UUID tokenId : createdTokenIds) {

                        jdbcTemplate.update(
                                """
                                DELETE FROM enrollment_tokens
                                WHERE id = ?
                                """,
                                tokenId
                        );
                    }

                    for (UUID nodeId : createdNodeIds) {

                        jdbcTemplate.update(
                                """
                                DELETE FROM node_credentials
                                WHERE node_id = ?
                                """,
                                nodeId
                        );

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
    // Test helpers
    // ==========================================

    private Node createManagedNode() {

        Instant createdAt =
                clock.instant()
                        .minusSeconds(60)
                        .truncatedTo(ChronoUnit.MICROS);

        Node node = new Node(
                "credential-tx-" + UUID.randomUUID(),
                "transaction-test-host",
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                8192L,
                102400L,
                createdAt
        );

        Node saved =
                nodeRepository.saveAndFlush(node);

        createdNodeIds.add(saved.getId());

        return saved;
    }


    private IssuedNodeCredential createCommittedCredential() {

        return transactionTemplate.execute(
                status -> {

                    Node node =
                            createManagedNode();

                    return service.issueInitialCredential(
                            node
                    );
                }
        );
    }


    private IssuedEnrollmentToken createCommittedToken() {

        IssuedEnrollmentToken issued =
                enrollmentService.issueToken(
                        "Registration transaction test",
                        null
                );

        createdTokenIds.add(issued.tokenId());

        return issued;
    }


    private long countCredentials(UUID nodeId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM node_credentials
                WHERE node_id = ?
                """,
                Long.class,
                nodeId
        );
    }


    private long countActiveCredentials(UUID nodeId) {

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


    private boolean isCredentialActive(UUID credentialId) {

        return Boolean.TRUE.equals(

                jdbcTemplate.queryForObject(
                        """
                        SELECT revoked_at IS NULL
                        FROM node_credentials
                        WHERE id = ?
                        """,
                        Boolean.class,
                        credentialId
                )
        );
    }


    private boolean isTokenConsumed(UUID tokenId) {

        return Boolean.TRUE.equals(

                jdbcTemplate.queryForObject(
                        """
                        SELECT consumed_at IS NOT NULL
                        FROM enrollment_tokens
                        WHERE id = ?
                        """,
                        Boolean.class,
                        tokenId
                )
        );
    }


    private long countNodes(UUID nodeId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM nodes
                WHERE id = ?
                """,
                Long.class,
                nodeId
        );
    }


    /**
     * Deliberate failure used to verify rollback
     * of an encompassing transaction.
     */
    private static final class SimulatedFailure
            extends RuntimeException {

        SimulatedFailure() {

            super("Simulated transaction failure");
        }
    }


    // ==========================================
    // Initial credential issuance
    // ==========================================

    @Test
    void shouldRequireTransactionForInitialIssuance() {

        // MANDATORY propagation must reject the call
        // before the service method body executes.

        assertThrows(
                IllegalTransactionStateException.class,

                () -> service.issueInitialCredential(null)
        );
    }


    @Test
    void shouldCommitInitialCredentialIssuance() {

        IssuedNodeCredential issued =
                createCommittedCredential();

        assertNotNull(issued);

        assertEquals(
                1L,
                countNodes(issued.nodeId())
        );

        assertEquals(
                1L,
                countCredentials(issued.nodeId())
        );

        assertTrue(
                isCredentialActive(
                        issued.credentialId()
                )
        );

        String persistedHash =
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
                persistedHash
        );
    }


    @Test
    void shouldRollbackInitialIssuanceWithNodeCreation() {

        assertThrows(
                SimulatedFailure.class,

                () -> transactionTemplate.executeWithoutResult(
                        status -> {

                            Node node =
                                    createManagedNode();

                            service.issueInitialCredential(
                                    node
                            );

                            assertEquals(
                                    1L,
                                    countCredentials(
                                            node.getId()
                                    )
                            );

                            throw new SimulatedFailure();
                        }
                )
        );

        UUID nodeId =
                createdNodeIds.getFirst();

        assertEquals(
                0L,
                countNodes(nodeId)
        );

        assertEquals(
                0L,
                countCredentials(nodeId)
        );
    }


    // ==========================================
    // Credential rotation
    // ==========================================

    @Test
    void shouldCommitCredentialRotation() {

        IssuedNodeCredential original =
                createCommittedCredential();

        IssuedNodeCredential replacement =
                service.rotateCredential(
                        original.nodeId()
                );

        assertFalse(
                isCredentialActive(
                        original.credentialId()
                )
        );

        assertTrue(
                isCredentialActive(
                        replacement.credentialId()
                )
        );

        assertEquals(
                2L,
                countCredentials(
                        original.nodeId()
                )
        );

        assertEquals(
                1L,
                countActiveCredentials(
                        original.nodeId()
                )
        );
    }


    @Test
    void shouldRollbackRotationWithOuterTransaction() {

        IssuedNodeCredential original =
                createCommittedCredential();

        assertThrows(
                SimulatedFailure.class,

                () -> transactionTemplate.executeWithoutResult(
                        status -> {

                            IssuedNodeCredential replacement =
                                    service.rotateCredential(
                                            original.nodeId()
                                    );

                            assertFalse(
                                    isCredentialActive(
                                            original.credentialId()
                                    )
                            );

                            assertTrue(
                                    isCredentialActive(
                                            replacement.credentialId()
                                    )
                            );

                            assertEquals(
                                    2L,
                                    countCredentials(
                                            original.nodeId()
                                    )
                            );

                            throw new SimulatedFailure();
                        }
                )
        );

        assertTrue(
                isCredentialActive(
                        original.credentialId()
                )
        );

        assertEquals(
                1L,
                countCredentials(
                        original.nodeId()
                )
        );
    }


    @Test
    void shouldRestoreOriginalAfterFailedReplacementInsert() {

        IssuedNodeCredential original =
                createCommittedCredential();

        // Force the replacement generator to return
        // the original credential's raw value.
        //
        // Its SHA-256 hash already exists in PostgreSQL.
        // This deliberately violates the database's
        // unique credential_hash constraint.

        doReturn(original.rawCredential())
                .when(secretGenerator)
                .generateSecret();

        try {

            org.springframework.dao.DataIntegrityViolationException failure =
                    assertThrows(
                            org.springframework.dao.DataIntegrityViolationException.class,

                            () -> service.rotateCredential(
                                    original.nodeId()
                            )
                    );

            // Verify the failure was an actual
            // PostgreSQL unique constraint violation.

            Throwable cause = failure;

            boolean uniqueViolation = false;

            while (cause != null) {

                if (cause instanceof java.sql.SQLException sqlException
                        && "23505".equals(
                                sqlException.getSQLState()
                        )) {

                    uniqueViolation = true;

                    break;
                }

                cause = cause.getCause();
            }

            assertTrue(
                    uniqueViolation,
                    "Expected PostgreSQL unique constraint violation"
            );

        } finally {

            doCallRealMethod()
                    .when(secretGenerator)
                    .generateSecret();
        }


        // The old credential had already been revoked
        // and flushed before the failed insertion.
        //
        // Transaction rollback must restore it.

        assertTrue(
                isCredentialActive(
                        original.credentialId()
                )
        );

        assertEquals(
                1L,
                countCredentials(
                        original.nodeId()
                )
        );

        assertEquals(
                1L,
                countActiveCredentials(
                        original.nodeId()
                )
        );

        String reason =
                jdbcTemplate.queryForObject(
                        """
                        SELECT revocation_reason
                        FROM node_credentials
                        WHERE id = ?
                        """,
                        String.class,
                        original.credentialId()
                );

        assertNull(reason);
    }


    // ==========================================
    // Credential revocation
    // ==========================================

    @Test
    void shouldCommitCredentialRevocation() {

        IssuedNodeCredential issued =
                createCommittedCredential();

        service.revokeCredential(
                issued.nodeId(),
                "Committed revocation"
        );

        assertFalse(
                isCredentialActive(
                        issued.credentialId()
                )
        );

        assertEquals(
                0L,
                countActiveCredentials(
                        issued.nodeId()
                )
        );

        assertEquals(
                1L,
                countCredentials(
                        issued.nodeId()
                )
        );
    }


    @Test
    void shouldRollbackRevocationWithOuterTransaction() {

        IssuedNodeCredential issued =
                createCommittedCredential();

        assertThrows(
                SimulatedFailure.class,

                () -> transactionTemplate.executeWithoutResult(
                        status -> {

                            service.revokeCredential(
                                    issued.nodeId(),
                                    "Uncommitted revocation"
                            );

                            assertFalse(
                                    isCredentialActive(
                                            issued.credentialId()
                                    )
                            );

                            throw new SimulatedFailure();
                        }
                )
        );

        assertTrue(
                isCredentialActive(
                        issued.credentialId()
                )
        );

        assertEquals(
                1L,
                countActiveCredentials(
                        issued.nodeId()
                )
        );
    }


    // ==========================================
    // Simulated registration transactions
    // ==========================================

    @Test
    void shouldCommitCompleteRegistrationTransaction() {

        IssuedEnrollmentToken issuedToken =
                createCommittedToken();

        IssuedNodeCredential issuedCredential =
                transactionTemplate.execute(
                        status -> {

                            EnrollmentToken lockedToken =
                                    enrollmentService.lockUsableToken(
                                            issuedToken.rawToken()
                                    );

                            Node node =
                                    createManagedNode();

                            IssuedNodeCredential credential =
                                    service.issueInitialCredential(
                                            node
                                    );

                            enrollmentService.consumeLockedToken(
                                    lockedToken,
                                    node
                            );

                            return credential;
                        }
                );

        assertNotNull(issuedCredential);

        assertEquals(
                1L,
                countNodes(
                        issuedCredential.nodeId()
                )
        );

        assertTrue(
                isCredentialActive(
                        issuedCredential.credentialId()
                )
        );

        assertTrue(
                isTokenConsumed(
                        issuedToken.tokenId()
                )
        );

        UUID consumedByNode =
                jdbcTemplate.queryForObject(
                        """
                        SELECT consumed_by_node_id
                        FROM enrollment_tokens
                        WHERE id = ?
                        """,
                        UUID.class,
                        issuedToken.tokenId()
                );

        assertEquals(
                issuedCredential.nodeId(),
                consumedByNode
        );
    }


    @Test
    void shouldRollbackCompleteFailedRegistration() {

        IssuedEnrollmentToken issuedToken =
                createCommittedToken();

        assertThrows(
                SimulatedFailure.class,

                () -> transactionTemplate.executeWithoutResult(
                        status -> {

                            EnrollmentToken lockedToken =
                                    enrollmentService.lockUsableToken(
                                            issuedToken.rawToken()
                                    );

                            Node node =
                                    createManagedNode();

                            service.issueInitialCredential(
                                    node
                            );

                            enrollmentService.consumeLockedToken(
                                    lockedToken,
                                    node
                            );

                            assertTrue(
                                    isTokenConsumed(
                                            issuedToken.tokenId()
                                    )
                            );

                            assertEquals(
                                    1L,
                                    countActiveCredentials(
                                            node.getId()
                                    )
                            );

                            throw new SimulatedFailure();
                        }
                )
        );

        UUID nodeId =
                createdNodeIds.getFirst();

        assertEquals(
                0L,
                countNodes(nodeId)
        );

        assertEquals(
                0L,
                countCredentials(nodeId)
        );

        assertFalse(
                isTokenConsumed(
                        issuedToken.tokenId()
                )
        );

        UUID consumedByNode =
                jdbcTemplate.queryForObject(
                        """
                        SELECT consumed_by_node_id
                        FROM enrollment_tokens
                        WHERE id = ?
                        """,
                        UUID.class,
                        issuedToken.tokenId()
                );

        assertNull(consumedByNode);

        // The original token must remain usable.

        transactionTemplate.executeWithoutResult(
                status -> {

                    EnrollmentToken token =
                            enrollmentService.lockUsableToken(
                                    issuedToken.rawToken()
                            );

                    assertTrue(
                            token.isUsable(
                                    clock.instant()
                            )
                    );
                }
        );
    }
}
