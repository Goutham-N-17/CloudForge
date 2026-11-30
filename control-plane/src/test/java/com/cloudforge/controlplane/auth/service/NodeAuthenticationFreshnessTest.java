
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.common.enums.NodeStatus;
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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "cloudforge.security.credential.usage-update-interval-seconds=60"
})
@ActiveProfiles("test")
class NodeAuthenticationFreshnessTest {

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
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate outerTransaction;

    private TransactionTemplate independentTransaction;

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

        outerTransaction =
                createTemplate(
                        TransactionDefinition.PROPAGATION_REQUIRED,
                        20
                );

        independentTransaction =
                createTemplate(
                        TransactionDefinition.PROPAGATION_REQUIRES_NEW,
                        15
                );

        rawCredential =
                secretGenerator.generateSecret();

        outerTransaction.executeWithoutResult(status -> {

            Instant createdAt = Instant.now()
                    .minusSeconds(3600)
                    .truncatedTo(ChronoUnit.MICROS);

            String suffix =
                    UUID.randomUUID().toString();

            Node node = new Node(
                    "auth-freshness-" + suffix,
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

            credentialRepository.saveAndFlush(credential);

            credentialId = credential.getId();
        });

        assertNotNull(nodeId);

        assertNotNull(credentialId);
    }


    private TransactionTemplate createTemplate(
            int propagation,
            int timeout
    ) {

        TransactionTemplate template =
                new TransactionTemplate(transactionManager);

        template.setPropagationBehavior(propagation);

        template.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        template.setTimeout(timeout);

        return template;
    }


    // ==========================================
    // Fixture cleanup
    // ==========================================

    @AfterEach
    void cleanUp() {

        if (nodeId == null || outerTransaction == null) {

            return;
        }

        outerTransaction.executeWithoutResult(status -> {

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
    // Transaction helpers
    // ==========================================

    private void configureTimeouts() {

        jdbcTemplate.execute(
                "SET LOCAL lock_timeout = '5s'"
        );

        jdbcTemplate.execute(
                "SET LOCAL statement_timeout = '10s'"
        );
    }


    private int backendPid() {

        return jdbcTemplate.queryForObject(
                "SELECT pg_backend_pid()",
                Integer.class
        );
    }


    private <T> T independentlyCommit(
            Supplier<T> operation
    ) {

        int outerPid = backendPid();

        T result =
                independentTransaction.execute(status -> {

                    configureTimeouts();

                    int innerPid = backendPid();

                    assertNotEquals(
                            outerPid,
                            innerPid,
                            "Independent transaction must use a separate session"
                    );

                    System.out.printf(
                            "[SESSION VERIFIED] outer=%d inner=%d%n",
                            outerPid,
                            innerPid
                    );

                    return operation.get();
                });

        assertEquals(
                outerPid,
                backendPid(),
                "Original database session must resume"
        );

        return result;
    }


    // ==========================================
    // Database and entity helpers
    // ==========================================

    private Node loadCachedNode() {

        Node node =
                nodeRepository.findById(nodeId)
                        .orElseThrow();

        assertTrue(entityManager.contains(node));

        return node;
    }


    private NodeCredential loadCachedCredential() {

        NodeCredential credential =
                credentialRepository
                        .findById(credentialId)
                        .orElseThrow();

        assertTrue(
                entityManager.contains(credential)
        );

        return credential;
    }


    private AuthenticatedNode authenticate() {

        return authenticationService.authenticate(
                nodeId,
                rawCredential
        );
    }


    private Instant readLastUsedAt() {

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

                credentialId
        );
    }


    private void updateNodeStatus(
            NodeStatus nodeStatus
    ) {

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        Timestamp timestamp = Timestamp.from(now);

        Timestamp removedAt =
                nodeStatus == NodeStatus.REMOVED
                        ? timestamp
                        : null;

        int updated = jdbcTemplate.update(
                """
                UPDATE nodes
                SET status = ?,
                    status_changed_at = ?,
                    updated_at = ?,
                    removed_at = ?,
                    version = version + 1
                WHERE id = ?
                """,
                nodeStatus.name(),
                timestamp,
                timestamp,
                removedAt,
                nodeId
        );

        assertEquals(1, updated);
    }


    // ==========================================
    // Scenario 1: Independent credential revocation
    // ==========================================

    @Test
    void shouldRejectIndependentlyRevokedCredential() {

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,

                        () -> outerTransaction
                                .executeWithoutResult(status -> {

                                    configureTimeouts();

                                    NodeCredential cached =
                                            loadCachedCredential();

                                    assertTrue(cached.isActive());

                                    independentlyCommit(() -> {

                                        credentialService
                                                .revokeCredential(
                                                        nodeId,
                                                        "Freshness test revocation"
                                                );

                                        return null;
                                    });

                                    // Outer persistence context remains stale.

                                    assertTrue(cached.isActive());

                                    authenticate();
                                })
                );

        assertEquals(
                AuthenticationException.Reason.INVALID_CREDENTIAL,
                exception.getReason()
        );

        assertNull(readLastUsedAt());

        System.out.println(
                "[FRESHNESS PASSED] Independently revoked credential rejected"
        );
    }


    // ==========================================
    // Scenario 2: Independent credential rotation
    // ==========================================

    @Test
    void shouldRejectIndependentlyRotatedCredential() {

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,

                        () -> outerTransaction
                                .executeWithoutResult(status -> {

                                    configureTimeouts();

                                    NodeCredential cached =
                                            loadCachedCredential();

                                    assertTrue(cached.isActive());

                                    IssuedNodeCredential replacement =
                                            independentlyCommit(
                                                    () -> credentialService
                                                            .rotateCredential(nodeId)
                                            );

                                    assertNotNull(replacement);

                                    assertNotEquals(
                                            credentialId,
                                            replacement.credentialId()
                                    );

                                    assertTrue(cached.isActive());

                                    authenticate();
                                })
                );

        assertEquals(
                AuthenticationException.Reason.INVALID_CREDENTIAL,
                exception.getReason()
        );

        assertEquals(
                2L,
                credentialRepository.countByNode_Id(nodeId)
        );

        assertEquals(
                1L,
                credentialRepository
                        .countByNode_IdAndRevokedAtIsNotNull(nodeId)
        );

        assertNull(readLastUsedAt());

        System.out.println(
                "[FRESHNESS PASSED] Independently rotated credential rejected"
        );
    }


    // ==========================================
    // Scenario 3: Independent node disabling
    // ==========================================

    @Test
    void shouldRejectIndependentlyDisabledNode() {

        NodeAccessDeniedException exception =
                assertThrows(
                        NodeAccessDeniedException.class,

                        () -> outerTransaction
                                .executeWithoutResult(status -> {

                                    configureTimeouts();

                                    Node cachedNode =
                                            loadCachedNode();

                                    assertEquals(
                                            NodeStatus.REGISTERING,
                                            cachedNode.getStatus()
                                    );

                                    independentlyCommit(() -> {

                                        updateNodeStatus(
                                                NodeStatus.DISABLED
                                        );

                                        return null;
                                    });

                                    assertEquals(
                                            NodeStatus.REGISTERING,
                                            cachedNode.getStatus()
                                    );

                                    authenticate();
                                })
                );

        assertEquals(
                NodeAccessDeniedException.Reason.NODE_DISABLED,
                exception.getReason()
        );

        assertNull(readLastUsedAt());

        System.out.println(
                "[FRESHNESS PASSED] Independently disabled node rejected"
        );
    }


    // ==========================================
    // Scenario 4: Independent node removal
    // ==========================================

    @Test
    void shouldRejectIndependentlyRemovedNode() {

        NodeAccessDeniedException exception =
                assertThrows(
                        NodeAccessDeniedException.class,

                        () -> outerTransaction
                                .executeWithoutResult(status -> {

                                    configureTimeouts();

                                    Node cachedNode =
                                            loadCachedNode();

                                    independentlyCommit(() -> {

                                        updateNodeStatus(
                                                NodeStatus.REMOVED
                                        );

                                        return null;
                                    });

                                    assertEquals(
                                            NodeStatus.REGISTERING,
                                            cachedNode.getStatus()
                                    );

                                    authenticate();
                                })
                );

        assertEquals(
                NodeAccessDeniedException.Reason.NODE_REMOVED,
                exception.getReason()
        );

        assertNull(readLastUsedAt());

        System.out.println(
                "[FRESHNESS PASSED] Independently removed node rejected"
        );
    }


    // ==========================================
    // Scenario 5: Independent registration epoch
    // ==========================================

    @Test
    void shouldReturnIndependentlyUpdatedEpoch() {

        AuthenticatedNode authenticated =
                outerTransaction.execute(status -> {

                    configureTimeouts();

                    Node cachedNode =
                            loadCachedNode();

                    assertEquals(
                            1L,
                            cachedNode.getRegistrationEpoch()
                    );

                    independentlyCommit(() -> {

                        int updated = jdbcTemplate.update(
                                """
                                UPDATE nodes
                                SET registration_epoch = 9,
                                    last_heartbeat_sequence = 0,
                                    version = version + 1
                                WHERE id = ?
                                """,
                                nodeId
                        );

                        assertEquals(1, updated);

                        return null;
                    });

                    assertEquals(
                            1L,
                            cachedNode.getRegistrationEpoch()
                    );

                    AuthenticatedNode result =
                            authenticate();

                    assertEquals(
                            9L,
                            cachedNode.getRegistrationEpoch()
                    );

                    return result;
                });

        assertNotNull(authenticated);

        assertEquals(
                9L,
                authenticated.registrationEpoch()
        );

        assertNotNull(readLastUsedAt());

        System.out.println(
                "[FRESHNESS PASSED] Updated registration epoch returned"
        );
    }


    // ==========================================
    // Scenario 6: Independent credential usage
    // ==========================================

    @Test
    void shouldPreserveIndependentlyUpdatedUsage() {

        Instant independentlyRecordedUsage =
                outerTransaction.execute(status -> {

                    configureTimeouts();

                    NodeCredential cached =
                            loadCachedCredential();

                    assertNull(cached.getLastUsedAt());

                    Instant recordedUsage =
                            independentlyCommit(() -> {

                                AuthenticatedNode result =
                                        authenticate();

                                assertEquals(
                                        credentialId,
                                        result.credentialId()
                                );

                                Instant usage =
                                        readLastUsedAt();

                                assertNotNull(usage);

                                return usage;
                            });

                    assertNull(cached.getLastUsedAt());

                    AuthenticatedNode result =
                            authenticate();

                    assertEquals(
                            credentialId,
                            result.credentialId()
                    );

                    assertEquals(
                            recordedUsage,
                            cached.getLastUsedAt()
                    );

                    assertEquals(
                            recordedUsage,
                            readLastUsedAt()
                    );

                    return recordedUsage;
                });

        assertNotNull(independentlyRecordedUsage);

        assertEquals(
                independentlyRecordedUsage,
                readLastUsedAt()
        );

        System.out.println(
                "[FRESHNESS PASSED] Independently updated usage preserved"
        );
    }
}
