package com.cloudforge.controlplane.database;

import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.repository.EnrollmentTokenRepository;
import com.cloudforge.controlplane.auth.repository.NodeCredentialRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;

import org.hibernate.StaleStateException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles("test")
class DatabaseConcurrencyTest {

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private EnrollmentTokenRepository tokenRepository;

    @Autowired
    private NodeCredentialRepository credentialRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private static final Instant TEST_TIME =
            Instant.parse("2026-11-28T10:00:00Z");

    private TransactionTemplate transactionTemplate;

    private ExecutorService executor;

    private String testPrefix;

    private boolean testDatabaseVerified;

    // ========================================================
    // A. Test environment
    // ========================================================

    @BeforeEach
    void setUp() {

        testDatabaseVerified = false;

        assertThat(
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        ).isEqualTo("cloudforge_test");

        testDatabaseVerified = true;

        testPrefix =
                "concurrency-" + UUID.randomUUID() + "-";

        transactionTemplate =
                new TransactionTemplate(transactionManager);

        transactionTemplate.setTimeout(20);

        executor = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void cleanUp() throws InterruptedException {

        if (executor != null) {

            executor.shutdownNow();

            assertThat(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            ).isTrue();
        }

        if (!testDatabaseVerified || testPrefix == null) {
            return;
        }

        inTransaction(() -> {

            String nodePattern = testPrefix + "%";

            jdbcTemplate.update(
                    """
                    DELETE FROM public.enrollment_tokens
                    WHERE description = ?
                    """,
                    testPrefix
            );

            jdbcTemplate.update(
                    """
                    DELETE FROM public.node_credentials
                    WHERE node_id IN (
                        SELECT id
                        FROM public.nodes
                        WHERE node_name LIKE ?
                    )
                    """,
                    nodePattern
            );

            jdbcTemplate.update(
                    """
                    DELETE FROM public.node_metrics
                    WHERE node_id IN (
                        SELECT id
                        FROM public.nodes
                        WHERE node_name LIKE ?
                    )
                    """,
                    nodePattern
            );

            jdbcTemplate.update(
                    """
                    DELETE FROM public.nodes
                    WHERE node_name LIKE ?
                    """,
                    nodePattern
            );

            return null;
        });
    }

    // ========================================================
    // B. Transaction and concurrency helpers
    // ========================================================

    private <T> T inTransaction(Supplier<T> operation) {

        return transactionTemplate.execute(status -> {

            jdbcTemplate.execute(
                    "SET LOCAL lock_timeout = '10s'"
            );

            jdbcTemplate.execute(
                    "SET LOCAL statement_timeout = '15s'"
            );

            return operation.get();
        });
    }

    private void await(CountDownLatch latch) {

        try {

            if (!latch.await(15, TimeUnit.SECONDS)) {

                throw new AssertionError(
                        "Concurrency coordination timed out"
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Concurrency test interrupted",
                    exception
            );
        }
    }

    private <T> T result(Future<T> future) {

        try {

            return future.get(30, TimeUnit.SECONDS);

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new AssertionError(
                    "Interrupted while awaiting worker",
                    exception
            );

        } catch (Exception exception) {

            throw new AssertionError(
                    "Concurrent worker failed",
                    exception
            );
        }
    }

    private <T> Callable<T> coordinatedTask(
            CountDownLatch ready,
            CountDownLatch start,
            Supplier<T> operation
    ) {

        return () -> {

            ready.countDown();

            await(start);

            return operation.get();
        };
    }

    private String createHash() {

        return UUID.randomUUID()
                .toString()
                .replace("-", "")
                + UUID.randomUUID()
                .toString()
                .replace("-", "");
    }

    private boolean isOptimisticConflict(Throwable error) {

        Throwable current = error;

        while (current != null) {

            if (current instanceof OptimisticLockException
                    || current instanceof
                            OptimisticLockingFailureException
                    || current instanceof StaleStateException) {

                return true;
            }

            current = current.getCause();
        }

        return false;
    }

    // ========================================================
    // C. Test data helpers
    // ========================================================

    private Node createNodeInCurrentTransaction() {

        return nodeRepository.saveAndFlush(
                new Node(
                        testPrefix + UUID.randomUUID(),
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

    private UUID createCommittedNode() {

        return inTransaction(() ->
                createNodeInCurrentTransaction().getId()
        );
    }

    private UUID createCommittedToken() {

        return inTransaction(() ->
                tokenRepository.saveAndFlush(
                        new EnrollmentToken(
                                createHash(),
                                testPrefix,
                                TEST_TIME,
                                TEST_TIME.plusSeconds(900)
                        )
                ).getId()
        );
    }

    private UUID createCommittedCredential(UUID nodeId) {

        return inTransaction(() -> {

            Node node = nodeRepository
                    .findById(nodeId)
                    .orElseThrow();

            return credentialRepository.saveAndFlush(
                    new NodeCredential(
                            node,
                            createHash(),
                            TEST_TIME
                    )
            ).getId();
        });
    }

    private long countTestNodes() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM public.nodes
                WHERE node_name LIKE ?
                """,
                Long.class,
                testPrefix + "%"
        );
    }

    private String getTokenHash(UUID tokenId) {

        return inTransaction(() ->
                tokenRepository.findById(tokenId)
                        .orElseThrow()
                        .getTokenHash()
        );
    }

    // ========================================================
    // D. Optimistic locking
    // ========================================================

    @Test
    void shouldPreventConcurrentOptimisticVersionUpdates() {

        UUID nodeId = createCommittedNode();

        CountDownLatch loaded = new CountDownLatch(2);

        Supplier<Boolean> operation = () -> {

            try {

                inTransaction(() -> {

                    Node node = nodeRepository
                            .findById(nodeId)
                            .orElseThrow();

                    assertThat(node.getVersion())
                            .isEqualTo(0L);

                    loaded.countDown();

                    await(loaded);

                    entityManager.lock(
                            node,
                            LockModeType
                                    .OPTIMISTIC_FORCE_INCREMENT
                    );

                    return null;
                });

                return true;

            } catch (RuntimeException exception) {

                if (isOptimisticConflict(exception)) {
                    return false;
                }

                throw exception;
            }
        };

        Future<Boolean> first =
                executor.submit(operation::get);

        Future<Boolean> second =
                executor.submit(operation::get);

        assertThat(
                new Boolean[]{
                        result(first),
                        result(second)
                }
        ).containsExactlyInAnyOrder(true, false);

        Long finalVersion = inTransaction(() ->
                nodeRepository.findById(nodeId)
                        .orElseThrow()
                        .getVersion()
        );

        assertThat(finalVersion)
                .isEqualTo(1L);
    }

    // ========================================================
    // E. Pessimistic locking
    // ========================================================

    @Test
    void shouldPreventConcurrentAcquisitionOfLockedToken() {

        UUID tokenId = createCommittedToken();

        inTransaction(() -> {

            EnrollmentToken locked = tokenRepository
                    .findByIdForUpdate(tokenId)
                    .orElseThrow();

            assertThat(
                    entityManager.getLockMode(locked)
            ).isEqualTo(
                    LockModeType.PESSIMISTIC_WRITE
            );

            Future<String> competingTransaction =
                    executor.submit(() -> {

                        DataAccessException exception =
                                assertThrows(
                                        DataAccessException.class,
                                        () -> inTransaction(() -> {

                                            jdbcTemplate.queryForObject(
                                                    """
                                                    SELECT id
                                                    FROM public.enrollment_tokens
                                                    WHERE id = ?
                                                    FOR UPDATE NOWAIT
                                                    """,
                                                    UUID.class,
                                                    tokenId
                                            );

                                            return null;
                                        })
                                );

                        Throwable cause =
                                exception.getMostSpecificCause();

                        assertThat(cause)
                                .isInstanceOf(SQLException.class);

                        return ((SQLException) cause)
                                .getSQLState();
                    });

            assertThat(result(competingTransaction))
                    .isEqualTo("55P03");

            return null;
        });

        // The original transaction has committed.
        // The token must now be lockable again.

        inTransaction(() -> {

            assertThat(
                    tokenRepository.findByIdForUpdate(
                            tokenId
                    )
            ).isPresent();

            return null;
        });
    }

    // ========================================================
    // F. Concurrent enrollment token consumption
    // ========================================================

    private boolean attemptEnrollment(String tokenHash) {

        return inTransaction(() -> {

            EnrollmentToken token = tokenRepository
                    .findByHashForUpdate(tokenHash)
                    .orElseThrow();

            Instant now = TEST_TIME.plusSeconds(60);

            if (!token.isUsable(now)) {
                return false;
            }

            Node node = createNodeInCurrentTransaction();

            token.consume(node, now);

            credentialRepository.saveAndFlush(
                    new NodeCredential(
                            node,
                            createHash(),
                            now
                    )
            );

            entityManager.flush();

            return true;
        });
    }

    @Test
    void shouldAllowOnlyOneConcurrentEnrollment() {

        UUID tokenId = createCommittedToken();

        String tokenHash = getTokenHash(tokenId);

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        Future<Boolean> first = executor.submit(
                coordinatedTask(
                        ready,
                        start,
                        () -> attemptEnrollment(tokenHash)
                )
        );

        Future<Boolean> second = executor.submit(
                coordinatedTask(
                        ready,
                        start,
                        () -> attemptEnrollment(tokenHash)
                )
        );

        await(ready);

        start.countDown();

        assertThat(
                new Boolean[]{
                        result(first),
                        result(second)
                }
        ).containsExactlyInAnyOrder(true, false);

        assertThat(countTestNodes())
                .isEqualTo(1L);

        inTransaction(() -> {

            EnrollmentToken token = tokenRepository
                    .findById(tokenId)
                    .orElseThrow();

            assertThat(token.isConsumed())
                    .isTrue();

            UUID registeredNodeId =
                    token.getConsumedByNode().getId();

            assertThat(
                    credentialRepository
                            .countByNode_Id(registeredNodeId)
            ).isEqualTo(1L);

            assertThat(
                    credentialRepository
                            .findByNode_IdAndRevokedAtIsNull(
                                    registeredNodeId
                            )
            ).isPresent();

            return null;
        });
    }

    // ========================================================
    // G. Concurrent usage timestamp updates
    // ========================================================

    private int recordUsage(
            UUID credentialId,
            Instant now
    ) {

        return credentialRepository.updateLastUsedIfDue(
                credentialId,
                now,
                now.minusSeconds(60)
        );
    }

    @Test
    void shouldAllowOnlyOneConcurrentUsageUpdate() {

        UUID nodeId = createCommittedNode();

        UUID credentialId =
                createCommittedCredential(nodeId);

        Instant usedAt = TEST_TIME.plusSeconds(60);

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        Supplier<Integer> operation = () ->
                inTransaction(() ->
                        recordUsage(credentialId, usedAt)
                );

        Future<Integer> first = executor.submit(
                coordinatedTask(
                        ready,
                        start,
                        operation
                )
        );

        Future<Integer> second = executor.submit(
                coordinatedTask(
                        ready,
                        start,
                        operation
                )
        );

        await(ready);

        start.countDown();

        assertThat(
                new Integer[]{
                        result(first),
                        result(second)
                }
        ).containsExactlyInAnyOrder(1, 0);

        Instant finalUsage = inTransaction(() ->
                credentialRepository
                        .findById(credentialId)
                        .orElseThrow()
                        .getLastUsedAt()
        );

        assertThat(finalUsage)
                .isEqualTo(usedAt);
    }

    // ========================================================
    // H. Revocation and usage update race
    // ========================================================

    @Test
    void shouldPreserveUsageTimestampDuringRevocation() {

        UUID nodeId = createCommittedNode();

        UUID credentialId =
                createCommittedCredential(nodeId);

        Instant usedAt = TEST_TIME.plusSeconds(60);

        Instant revokedAt = TEST_TIME.plusSeconds(120);

        CountDownLatch usageWritten =
                new CountDownLatch(1);

        CountDownLatch revocationStarted =
                new CountDownLatch(1);

        Future<Integer> usageTransaction =
                executor.submit(() ->
                        inTransaction(() -> {

                            int updated = recordUsage(
                                    credentialId,
                                    usedAt
                            );

                            usageWritten.countDown();

                            await(revocationStarted);

                            return updated;
                        })
                );

        Future<Boolean> revocationTransaction =
                executor.submit(() -> {

                    await(usageWritten);

                    return inTransaction(() -> {

                        nodeRepository
                                .findByIdForUpdate(nodeId)
                                .orElseThrow();

                        revocationStarted.countDown();

                        NodeCredential credential =
                                credentialRepository
                                        .findByIdForUpdate(
                                                credentialId
                                        )
                                        .orElseThrow();

                        assertThat(
                                credential.getLastUsedAt()
                        ).isEqualTo(usedAt);

                        credential.revoke(
                                "Concurrent revocation test",
                                revokedAt
                        );

                        credentialRepository.flush();

                        return true;
                    });
                });

        assertThat(result(usageTransaction))
                .isEqualTo(1);

        assertThat(result(revocationTransaction))
                .isTrue();

        inTransaction(() -> {

            NodeCredential credential =
                    credentialRepository
                            .findById(credentialId)
                            .orElseThrow();

            assertThat(credential.isRevoked())
                    .isTrue();

            assertThat(credential.getLastUsedAt())
                    .isEqualTo(usedAt);

            assertThat(credential.getRevokedAt())
                    .isEqualTo(revokedAt);

            assertThat(
                    recordUsage(
                            credentialId,
                            revokedAt.plusSeconds(120)
                    )
            ).isZero();

            return null;
        });
    }

    // ========================================================
    // I. Concurrent credential rotation
    // ========================================================

    private UUID rotateCredential(UUID nodeId) {

        return inTransaction(() -> {

            Node lockedNode = nodeRepository
                    .findByIdForUpdate(nodeId)
                    .orElseThrow();

            NodeCredential current =
                    credentialRepository
                            .findActiveByNodeIdForUpdate(nodeId)
                            .orElseThrow();

            Instant rotationTime =
                    current.getCreatedAt().plusSeconds(60);

            current.revoke(
                    "Concurrent rotation test",
                    rotationTime
            );

            credentialRepository.flush();

            return credentialRepository.saveAndFlush(
                    new NodeCredential(
                            lockedNode,
                            createHash(),
                            rotationTime
                    )
            ).getId();
        });
    }

    @Test
    void shouldSerializeConcurrentCredentialRotations() {

        UUID nodeId = createCommittedNode();

        UUID originalCredentialId =
                createCommittedCredential(nodeId);

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        Future<UUID> first = executor.submit(
                coordinatedTask(
                        ready,
                        start,
                        () -> rotateCredential(nodeId)
                )
        );

        Future<UUID> second = executor.submit(
                coordinatedTask(
                        ready,
                        start,
                        () -> rotateCredential(nodeId)
                )
        );

        await(ready);

        start.countDown();

        UUID firstReplacement = result(first);

        UUID secondReplacement = result(second);

        assertThat(firstReplacement)
                .isNotEqualTo(secondReplacement);

        inTransaction(() -> {

            assertThat(
                    credentialRepository.countByNode_Id(
                            nodeId
                    )
            ).isEqualTo(3L);

            assertThat(
                    credentialRepository
                            .countByNode_IdAndRevokedAtIsNotNull(
                                    nodeId
                            )
            ).isEqualTo(2L);

            NodeCredential active =
                    credentialRepository
                            .findByNode_IdAndRevokedAtIsNull(
                                    nodeId
                            )
                            .orElseThrow();

            assertThat(active.getId())
                    .isIn(
                            firstReplacement,
                            secondReplacement
                    );

            assertThat(
                    credentialRepository
                            .findById(originalCredentialId)
                            .orElseThrow()
                            .isRevoked()
            ).isTrue();

            return null;
        });
    }

    // ========================================================
    // J. Registration transaction atomicity
    // ========================================================

    @Test
    void shouldRollbackIncompleteRegistration() {

        UUID tokenId = createCommittedToken();

        assertThrows(
                DataIntegrityViolationException.class,
                () -> inTransaction(() -> {

                    EnrollmentToken token =
                            tokenRepository
                                    .findByIdForUpdate(tokenId)
                                    .orElseThrow();

                    Node node =
                            createNodeInCurrentTransaction();

                    Instant now =
                            TEST_TIME.plusSeconds(60);

                    token.consume(node, now);

                    entityManager.flush();

                    credentialRepository.saveAndFlush(
                            new NodeCredential(
                                    node,
                                    createHash(),
                                    now
                            )
                    );

                    // Deliberately violate the single-active
                    // credential constraint.

                    credentialRepository.saveAndFlush(
                            new NodeCredential(
                                    node,
                                    createHash(),
                                    now
                            )
                    );

                    return null;
                })
        );

        assertThat(countTestNodes())
                .isZero();

        inTransaction(() -> {

            EnrollmentToken token =
                    tokenRepository.findById(tokenId)
                            .orElseThrow();

            assertThat(token.isConsumed())
                    .isFalse();

            assertThat(token.getConsumedByNode())
                    .isNull();

            assertThat(
                    token.isUsable(
                            TEST_TIME.plusSeconds(60)
                    )
            ).isTrue();

            return null;
        });
    }

    // ========================================================
    // K. Credential rotation transaction atomicity
    // ========================================================

    @Test
    void shouldRollbackFailedCredentialRotation() {

        UUID nodeId = createCommittedNode();

        UUID originalId =
                createCommittedCredential(nodeId);

        assertThrows(
                DataIntegrityViolationException.class,
                () -> inTransaction(() -> {

                    Node node = nodeRepository
                            .findByIdForUpdate(nodeId)
                            .orElseThrow();

                    NodeCredential original =
                            credentialRepository
                                    .findActiveByNodeIdForUpdate(
                                            nodeId
                                    )
                                    .orElseThrow();

                    String originalHash =
                            original.getCredentialHash();

                    Instant now =
                            TEST_TIME.plusSeconds(60);

                    original.revoke(
                            "Failed rotation test",
                            now
                    );

                    credentialRepository.flush();

                    // Deliberately reuse a unique hash.
                    // The replacement insertion must fail.

                    credentialRepository.saveAndFlush(
                            new NodeCredential(
                                    node,
                                    originalHash,
                                    now
                            )
                    );

                    return null;
                })
        );

        inTransaction(() -> {

            NodeCredential active =
                    credentialRepository
                            .findByNode_IdAndRevokedAtIsNull(
                                    nodeId
                            )
                            .orElseThrow();

            assertThat(active.getId())
                    .isEqualTo(originalId);

            assertThat(active.isActive())
                    .isTrue();

            assertThat(active.getRevokedAt())
                    .isNull();

            assertThat(active.getRevocationReason())
                    .isNull();

            assertThat(
                    credentialRepository.countByNode_Id(
                            nodeId
                    )
            ).isEqualTo(1L);

            return null;
        });
    }
}