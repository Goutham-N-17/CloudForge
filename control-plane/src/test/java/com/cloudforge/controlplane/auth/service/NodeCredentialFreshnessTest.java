
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException.Reason;
import com.cloudforge.controlplane.auth.repository.NodeCredentialRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;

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

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that credential lifecycle operations
 * do not rely on stale persistence-context state.
 */
@SpringBootTest
@ActiveProfiles("test")
class NodeCredentialFreshnessTest {

    @Autowired
    private NodeCredentialService service;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeCredentialRepository credentialRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private Clock clock;

    private TransactionTemplate outerTransaction;

    private TransactionTemplate independentTransaction;

    private UUID nodeId;

    private UUID credentialId;

    private boolean safeDatabase;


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

        safeDatabase = true;

        outerTransaction =
                new TransactionTemplate(
                        transactionManager
                );

        outerTransaction.setTimeout(20);

        independentTransaction =
                new TransactionTemplate(
                        transactionManager
                );

        independentTransaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        independentTransaction.setTimeout(15);
    }


    @AfterEach
    void cleanUp() {

        if (!safeDatabase || nodeId == null) {
            return;
        }

        outerTransaction.executeWithoutResult(status -> {

            configureTimeouts();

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
    // Test helpers
    // ==========================================

    private void configureTimeouts() {

        jdbcTemplate.execute(
                "SET LOCAL lock_timeout = '5s'"
        );

        jdbcTemplate.execute(
                "SET LOCAL statement_timeout = '10s'"
        );
    }


    private void createFixture(
            boolean issueCredential
    ) {

        outerTransaction.executeWithoutResult(status -> {

            configureTimeouts();

            Instant createdAt =
                    clock.instant()
                            .minusSeconds(60)
                            .truncatedTo(ChronoUnit.MICROS);

            Node node = new Node(
                    "credential-freshness-" + UUID.randomUUID(),
                    "freshness-test-host",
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

            nodeId = saved.getId();

            if (issueCredential) {

                IssuedNodeCredential issued =
                        service.issueInitialCredential(
                                saved
                        );

                credentialId =
                        issued.credentialId();
            }
        });
    }


    private int backendPid() {

        return jdbcTemplate.queryForObject(
                "SELECT pg_backend_pid()",
                Integer.class
        );
    }


    private NodeCredential loadCredential() {

        return credentialRepository.findById(
                credentialId
        ).orElseThrow();
    }


    private void commitUsageUpdate(
            Instant usedAt,
            int outerPid
    ) {

        independentTransaction.executeWithoutResult(
                status -> {

                    configureTimeouts();

                    assertNotEquals(
                            outerPid,
                            backendPid()
                    );

                    int updated =
                            credentialRepository
                                    .updateLastUsedIfDue(
                                            credentialId,
                                            usedAt,
                                            usedAt.minusSeconds(60)
                                    );

                    assertEquals(1, updated);
                }
        );
    }


    private void commitIndependentRevocation(
            int outerPid
    ) {

        independentTransaction.executeWithoutResult(
                status -> {

                    configureTimeouts();

                    assertNotEquals(
                            outerPid,
                            backendPid()
                    );

                    service.revokeCredential(
                            nodeId,
                            "Independent revocation"
                    );
                }
        );
    }


    private void commitNodeDisable(
            int outerPid
    ) {

        independentTransaction.executeWithoutResult(
                status -> {

                    configureTimeouts();

                    assertNotEquals(
                            outerPid,
                            backendPid()
                    );

                    Instant now =
                            clock.instant()
                                    .truncatedTo(
                                            ChronoUnit.MICROS
                                    );

                    int updated =
                            jdbcTemplate.update(
                                    """
                                    UPDATE nodes
                                    SET status = 'DISABLED',
                                        status_changed_at = ?,
                                        updated_at = ?,
                                        version = version + 1
                                    WHERE id = ?
                                    """,
                                    Timestamp.from(now),
                                    Timestamp.from(now),
                                    nodeId
                            );

                    assertEquals(1, updated);
                }
        );
    }


    private Instant readTimestamp(String column) {

        // Only fixed internal column names are allowed.

        String sql = switch (column) {

            case "last_used_at" ->
                    """
                    SELECT last_used_at
                    FROM node_credentials
                    WHERE id = ?
                    """;

            case "revoked_at" ->
                    """
                    SELECT revoked_at
                    FROM node_credentials
                    WHERE id = ?
                    """;

            default ->
                    throw new IllegalArgumentException(
                            "Unsupported timestamp column"
                    );
        };

        Timestamp timestamp =
                jdbcTemplate.queryForObject(
                        sql,
                        Timestamp.class,
                        credentialId
                );

        return timestamp == null
                ? null
                : timestamp.toInstant();
    }


    private long totalCredentials() {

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


    private long activeCredentials() {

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


    private String readRevocationReason() {

        return jdbcTemplate.queryForObject(
                """
                SELECT revocation_reason
                FROM node_credentials
                WHERE id = ?
                """,
                String.class,
                credentialId
        );
    }


    private String readNodeStatus() {

        return jdbcTemplate.queryForObject(
                """
                SELECT status
                FROM nodes
                WHERE id = ?
                """,
                String.class,
                nodeId
        );
    }


    // ==========================================
    // Credential usage freshness
    // ==========================================

    @Test
    void shouldPreserveCommittedUsageDuringRevocation() {

        createFixture(true);

        Instant usedAt =
                outerTransaction.execute(status -> {

                    configureTimeouts();

                    NodeCredential cached =
                            loadCredential();

                    assertNull(cached.getLastUsedAt());

                    Instant now =
                            clock.instant()
                                    .truncatedTo(
                                            ChronoUnit.MICROS
                                    );

                    commitUsageUpdate(
                            now,
                            backendPid()
                    );

                    // The outer persistence context
                    // still contains the original state.

                    assertTrue(
                            entityManager.contains(cached)
                    );

                    assertNull(cached.getLastUsedAt());

                    assertEquals(
                            now,
                            readTimestamp("last_used_at")
                    );

                    // Production service must refresh
                    // before modifying the credential.

                    service.revokeCredential(
                            nodeId,
                            "Freshness revocation"
                    );

                    assertEquals(
                            now,
                            cached.getLastUsedAt()
                    );

                    return now;
                });

        assertEquals(
                usedAt,
                readTimestamp("last_used_at")
        );

        assertNotNull(
                readTimestamp("revoked_at")
        );

        assertFalse(
                readTimestamp("revoked_at")
                        .isBefore(usedAt)
        );

        assertEquals(1L, totalCredentials());

        assertEquals(0L, activeCredentials());

        System.out.println(
                "[FRESHNESS PASSED] Revocation preserves usage"
        );
    }


    @Test
    void shouldPreserveCommittedUsageDuringRotation() {

        createFixture(true);

        Instant usedAt =
                outerTransaction.execute(status -> {

                    configureTimeouts();

                    NodeCredential cached =
                            loadCredential();

                    assertNull(cached.getLastUsedAt());

                    Instant now =
                            clock.instant()
                                    .truncatedTo(
                                            ChronoUnit.MICROS
                                    );

                    commitUsageUpdate(
                            now,
                            backendPid()
                    );

                    assertNull(cached.getLastUsedAt());

                    assertEquals(
                            now,
                            readTimestamp("last_used_at")
                    );

                    IssuedNodeCredential replacement =
                            service.rotateCredential(nodeId);

                    assertNotEquals(
                            credentialId,
                            replacement.credentialId()
                    );

                    assertEquals(
                            now,
                            cached.getLastUsedAt()
                    );

                    assertTrue(cached.isRevoked());

                    return now;
                });

        assertEquals(
                usedAt,
                readTimestamp("last_used_at")
        );

        assertEquals(
                "Credential rotated",
                readRevocationReason()
        );

        assertFalse(
                readTimestamp("revoked_at")
                        .isBefore(usedAt)
        );

        assertEquals(2L, totalCredentials());

        assertEquals(1L, activeCredentials());

        System.out.println(
                "[FRESHNESS PASSED] Rotation preserves usage"
        );
    }


    // ==========================================
    // Credential lifecycle freshness
    // ==========================================

    @Test
    void shouldRejectRotationAfterIndependentRevocation() {

        createFixture(true);

        CredentialConflictException exception =
                assertThrows(
                        CredentialConflictException.class,

                        () -> outerTransaction.executeWithoutResult(
                                status -> {

                                    configureTimeouts();

                                    NodeCredential cached =
                                            loadCredential();

                                    assertTrue(
                                            cached.isActive()
                                    );

                                    commitIndependentRevocation(
                                            backendPid()
                                    );

                                    // Cached entity remains stale.

                                    assertTrue(
                                            cached.isActive()
                                    );

                                    assertNotNull(
                                            readTimestamp(
                                                    "revoked_at"
                                            )
                                    );

                                    service.rotateCredential(
                                            nodeId
                                    );
                                }
                        )
                );

        assertEquals(
                Reason.ACTIVE_CREDENTIAL_NOT_FOUND,
                exception.getReason()
        );

        assertEquals(1L, totalCredentials());

        assertEquals(0L, activeCredentials());

        assertEquals(
                "Independent revocation",
                readRevocationReason()
        );

        System.out.println(
                "[FRESHNESS PASSED] Revoked credential rejected"
        );
    }


    @Test
    void shouldPreserveIndependentRevocation() {

        createFixture(true);

        Instant originalTimestamp =
                outerTransaction.execute(status -> {

                    configureTimeouts();

                    NodeCredential cached =
                            loadCredential();

                    assertTrue(cached.isActive());

                    commitIndependentRevocation(
                            backendPid()
                    );

                    assertTrue(cached.isActive());

                    Instant committedTimestamp =
                            readTimestamp("revoked_at");

                    assertNotNull(committedTimestamp);

                    service.revokeCredential(
                            nodeId,
                            "Repeated revocation"
                    );

                    return committedTimestamp;
                });

        assertEquals(
                originalTimestamp,
                readTimestamp("revoked_at")
        );

        assertEquals(
                "Independent revocation",
                readRevocationReason()
        );

        assertEquals(1L, totalCredentials());

        assertEquals(0L, activeCredentials());

        System.out.println(
                "[FRESHNESS PASSED] Original revocation preserved"
        );
    }


    // ==========================================
    // Node lifecycle freshness
    // ==========================================

    @Test
    void shouldRejectRotationAfterIndependentNodeDisable() {

        createFixture(true);

        CredentialConflictException exception =
                assertThrows(
                        CredentialConflictException.class,

                        () -> outerTransaction.executeWithoutResult(
                                status -> {

                                    configureTimeouts();

                                    Node cachedNode =
                                            nodeRepository.findById(
                                                    nodeId
                                            ).orElseThrow();

                                    assertEquals(
                                            NodeStatus.REGISTERING,
                                            cachedNode.getStatus()
                                    );

                                    commitNodeDisable(
                                            backendPid()
                                    );

                                    assertEquals(
                                            NodeStatus.REGISTERING,
                                            cachedNode.getStatus()
                                    );

                                    assertEquals(
                                            "DISABLED",
                                            readNodeStatus()
                                    );

                                    service.rotateCredential(
                                            nodeId
                                    );
                                }
                        )
                );

        assertEquals(
                Reason.NODE_NOT_ELIGIBLE,
                exception.getReason()
        );

        assertEquals("DISABLED", readNodeStatus());

        assertEquals(1L, totalCredentials());

        assertEquals(1L, activeCredentials());

        System.out.println(
                "[FRESHNESS PASSED] Disabled node rotation rejected"
        );
    }


    @Test
    void shouldRejectIssuanceAfterIndependentNodeDisable() {

        createFixture(false);

        CredentialConflictException exception =
                assertThrows(
                        CredentialConflictException.class,

                        () -> outerTransaction.executeWithoutResult(
                                status -> {

                                    configureTimeouts();

                                    Node cachedNode =
                                            nodeRepository.findById(
                                                    nodeId
                                            ).orElseThrow();

                                    assertEquals(
                                            NodeStatus.REGISTERING,
                                            cachedNode.getStatus()
                                    );

                                    commitNodeDisable(
                                            backendPid()
                                    );

                                    assertEquals(
                                            NodeStatus.REGISTERING,
                                            cachedNode.getStatus()
                                    );

                                    assertEquals(
                                            "DISABLED",
                                            readNodeStatus()
                                    );

                                    service.issueInitialCredential(
                                            cachedNode
                                    );
                                }
                        )
                );

        assertEquals(
                Reason.NODE_NOT_ELIGIBLE,
                exception.getReason()
        );

        assertEquals("DISABLED", readNodeStatus());

        assertEquals(0L, totalCredentials());

        assertEquals(0L, activeCredentials());

        System.out.println(
                "[FRESHNESS PASSED] Disabled node issuance rejected"
        );
    }
}
