
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;
import com.cloudforge.controlplane.auth.repository.NodeCredentialRepository;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "cloudforge.security.credential.usage-update-interval-seconds=60"
})
@ActiveProfiles("test")
class NodeAuthenticationTransactionTest {

    @Autowired
    private NodeAuthenticationService authenticationService;

    @Autowired
    private NodeCredentialService credentialService;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeCredentialRepository credentialRepository;

    @Autowired
    private SecretGenerator secretGenerator;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;


    private TransactionTemplate transactionTemplate;

    private UUID nodeId;

    private UUID credentialId;

    private String rawCredential;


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
                        .isActualTransactionActive()
        );

        transactionTemplate =
                new TransactionTemplate(
                        transactionManager
                );

        transactionTemplate.setTimeout(20);

        transactionTemplate.setIsolationLevel(
                TransactionDefinition
                        .ISOLATION_READ_COMMITTED
        );

        rawCredential =
                secretGenerator.generateSecret();

        transactionTemplate.executeWithoutResult(status -> {

            Instant createdAt =
                    Instant.now()
                            .minusSeconds(3600)
                            .truncatedTo(
                                    ChronoUnit.MICROS
                            );

            String suffix =
                    UUID.randomUUID().toString();

            Node node = new Node(
                    "auth-tx-" + suffix,
                    "host-" + suffix,
                    "linux",
                    "amd64",
                    "Ubuntu 24.04",
                    "0.1.0",
                    4000,
                    8192L,
                    102400L,
                    createdAt
            );

            nodeRepository.saveAndFlush(node);

            nodeId = node.getId();

            NodeCredential credential =
                    new NodeCredential(
                            node,
                            secretHasher.hash(rawCredential),
                            createdAt
                    );

            credentialRepository.saveAndFlush(
                    credential
            );

            credentialId =
                    credential.getId();
        });

        assertNotNull(nodeId);

        assertNotNull(credentialId);

        assertNull(readLastUsedAt());
    }


    // ==========================================
    // Explicit fixture cleanup
    // ==========================================

    @AfterEach
    void cleanUp() {

        if (nodeId == null
                || transactionTemplate == null) {

            return;
        }

        transactionTemplate.executeWithoutResult(status -> {

            // Remove only records owned by this test.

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
        });
    }


    // ==========================================
    // Helper methods
    // ==========================================

    private AuthenticatedNode authenticate() {

        return authenticationService.authenticate(
                nodeId,
                rawCredential
        );
    }


    private Instant readLastUsedAt() {

        return readLastUsedAt(credentialId);
    }


    private Instant readLastUsedAt(UUID id) {

        return jdbcTemplate.queryForObject(
                """
                SELECT last_used_at
                FROM node_credentials
                WHERE id = ?
                """,

                (resultSet, rowNumber) -> {

                    Timestamp timestamp =
                            resultSet.getTimestamp(
                                    "last_used_at"
                            );

                    return timestamp == null
                            ? null
                            : timestamp.toInstant();
                },

                id
        );
    }


    private void setLastUsedAt(Instant timestamp) {

        transactionTemplate.executeWithoutResult(status -> {

            int updated = jdbcTemplate.update(
                    """
                    UPDATE node_credentials
                    SET last_used_at = ?
                    WHERE id = ?
                    """,
                    Timestamp.from(timestamp),
                    credentialId
            );

            assertEquals(1, updated);
        });
    }


    private boolean isCredentialRevoked(UUID id) {

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT revoked_at IS NOT NULL
                        FROM node_credentials
                        WHERE id = ?
                        """,
                        Boolean.class,
                        id
                )
        );
    }


    // ==========================================
    // Commit verification
    // ==========================================

    @Test
    void shouldCommitUsageAfterSuccessfulAuthentication() {

        assertNull(readLastUsedAt());

        AuthenticatedNode authenticated =
                authenticate();

        assertEquals(
                nodeId,
                authenticated.nodeId()
        );

        assertEquals(
                credentialId,
                authenticated.credentialId()
        );

        // The authentication transaction has ended.

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        Instant persistedUsage =
                readLastUsedAt();

        assertNotNull(persistedUsage);

        assertEquals(
                persistedUsage,
                persistedUsage.truncatedTo(
                        ChronoUnit.MICROS
                )
        );
    }


    // ==========================================
    // Rollback verification
    // ==========================================

    @Test
    void shouldRollbackFirstUsageWithOuterTransaction() {

        assertNull(readLastUsedAt());

        transactionTemplate.executeWithoutResult(status -> {

            AuthenticatedNode authenticated =
                    authenticate();

            assertEquals(
                    nodeId,
                    authenticated.nodeId()
            );

            assertNotNull(
                    readLastUsedAt()
            );

            status.setRollbackOnly();
        });

        // Read outside the rolled-back transaction.

        assertNull(readLastUsedAt());
    }


    @Test
    void shouldRestorePreviousUsageAfterRollback() {

        Instant previousUsage =
                Instant.now()
                        .minusSeconds(120)
                        .truncatedTo(
                                ChronoUnit.MICROS
                        );

        setLastUsedAt(previousUsage);

        transactionTemplate.executeWithoutResult(status -> {

            authenticate();

            Instant updatedUsage =
                    readLastUsedAt();

            assertNotNull(updatedUsage);

            assertTrue(
                    updatedUsage.isAfter(
                            previousUsage
                    )
            );

            status.setRollbackOnly();
        });

        assertEquals(
                previousUsage,
                readLastUsedAt()
        );
    }


    // ==========================================
    // Cross-transaction throttling
    // ==========================================

    @Test
    void shouldThrottleUsageAcrossCommittedTransactions() {

        authenticate();

        Instant firstUsage =
                readLastUsedAt();

        assertNotNull(firstUsage);

        // A second independent authentication.

        authenticate();

        assertEquals(
                firstUsage,
                readLastUsedAt()
        );
    }


    // ==========================================
    // Failed authentication
    // ==========================================

    @Test
    void shouldNotPersistUsageForUnknownCredential() {

        String unknownCredential =
                secretGenerator.generateSecret();

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,

                        () -> authenticationService
                                .authenticate(
                                        nodeId,
                                        unknownCredential
                                )
                );

        assertEquals(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,
                exception.getReason()
        );

        assertNull(readLastUsedAt());

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }


    @Test
    void shouldNotPersistUsageForCrossNodeAccess() {

        UUID requestedNodeId =
                UUID.randomUUID();

        NodeAccessDeniedException exception =
                assertThrows(
                        NodeAccessDeniedException.class,

                        () -> authenticationService
                                .authenticate(
                                        requestedNodeId,
                                        rawCredential
                                )
                );

        assertEquals(
                NodeAccessDeniedException.Reason
                        .NODE_MISMATCH,
                exception.getReason()
        );

        assertNull(readLastUsedAt());
    }


    // ==========================================
    // Committed revocation
    // ==========================================

    @Test
    void shouldRejectCredentialAfterCommittedRevocation() {

        authenticate();

        Instant previousUsage =
                readLastUsedAt();

        assertNotNull(previousUsage);

        credentialService.revokeCredential(
                nodeId,
                "Transaction test revocation"
        );

        assertTrue(
                isCredentialRevoked(
                        credentialId
                )
        );

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        this::authenticate
                );

        assertEquals(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,
                exception.getReason()
        );

        assertEquals(
                previousUsage,
                readLastUsedAt()
        );
    }


    // ==========================================
    // Committed rotation
    // ==========================================

    @Test
    void shouldAuthenticateOnlyReplacementAfterRotation() {

        authenticate();

        Instant originalUsage =
                readLastUsedAt();

        assertNotNull(originalUsage);

        IssuedNodeCredential replacement =
                credentialService.rotateCredential(
                        nodeId
                );

        assertTrue(
                isCredentialRevoked(
                        credentialId
                )
        );

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        this::authenticate
                );

        assertEquals(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,
                exception.getReason()
        );

        AuthenticatedNode authenticated =
                authenticationService.authenticate(
                        nodeId,
                        replacement.rawCredential()
                );

        assertEquals(
                replacement.credentialId(),
                authenticated.credentialId()
        );

        assertNotEquals(
                credentialId,
                authenticated.credentialId()
        );

        assertNotNull(
                readLastUsedAt(
                        replacement.credentialId()
                )
        );

        assertEquals(
                originalUsage,
                readLastUsedAt()
        );

        assertEquals(
                2L,
                credentialRepository
                        .countByNode_Id(nodeId)
        );

        assertEquals(
                1L,
                credentialRepository
                        .countByNode_IdAndRevokedAtIsNotNull(
                                nodeId
                        )
        );
    }
}
