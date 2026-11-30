
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "cloudforge.security.credential.usage-update-interval-seconds=60"
})
@ActiveProfiles("test")
class NodeAuthenticationConcurrencyTest {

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


    private ExecutorService executor;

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

        transactionTemplate =
                createTransactionTemplate();

        executor =
                Executors.newSingleThreadExecutor();

        rawCredential =
                secretGenerator.generateSecret();

        transactionTemplate.executeWithoutResult(status -> {

            Instant createdAt = Instant.now()
                    .minusSeconds(3600)
                    .truncatedTo(ChronoUnit.MICROS);

            String suffix =
                    UUID.randomUUID().toString();

            Node node = new Node(
                    "auth-concurrency-" + suffix,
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


    private TransactionTemplate
    createTransactionTemplate() {

        TransactionTemplate template =
                new TransactionTemplate(
                        transactionManager
                );

        template.setTimeout(25);

        template.setIsolationLevel(
                TransactionDefinition
                        .ISOLATION_READ_COMMITTED
        );

        return template;
    }


    // ==========================================
    // Fixture cleanup
    // ==========================================

    @AfterEach
    void cleanUp() throws InterruptedException {

        if (executor != null) {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Worker transaction did not terminate"
            );
        }

        if (nodeId == null
                || transactionTemplate == null) {

            return;
        }

        transactionTemplate.executeWithoutResult(status -> {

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
    // Database helpers
    // ==========================================

    private void configureTransactionTimeouts() {

        jdbcTemplate.execute(
                "SET LOCAL lock_timeout = '15s'"
        );

        jdbcTemplate.execute(
                "SET LOCAL statement_timeout = '20s'"
        );
    }


    private int backendPid() {

        return jdbcTemplate.queryForObject(
                "SELECT pg_backend_pid()",
                Integer.class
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


    private boolean isRevoked() {

        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(
                        """
                        SELECT revoked_at IS NOT NULL
                        FROM node_credentials
                        WHERE id = ?
                        """,
                        Boolean.class,
                        credentialId
                )
        );
    }


    private AuthenticatedNode authenticate() {

        return authenticationService.authenticate(
                nodeId,
                rawCredential
        );
    }


    // ==========================================
    // Concurrent worker helpers
    // ==========================================

    private record Worker<T>(

            CompletableFuture<Integer> backendPid,

            Future<T> result

    ) {}


    private <T> Worker<T> startWorker(
            Supplier<T> operation
    ) {

        CompletableFuture<Integer> workerPid =
                new CompletableFuture<>();

        Future<T> result = executor.submit(() -> {

            try {

                return createTransactionTemplate()
                        .execute(status -> {

                            configureTransactionTimeouts();

                            workerPid.complete(
                                    backendPid()
                            );

                            return operation.get();
                        });

            } catch (RuntimeException | Error exception) {

                workerPid.completeExceptionally(
                        exception
                );

                throw exception;
            }
        });

        return new Worker<>(
                workerPid,
                result
        );
    }


    private <T> T await(
            Future<T> future
    ) {

        try {

            return future.get(
                    25,
                    TimeUnit.SECONDS
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new AssertionError(
                    "Interrupted while waiting for worker",
                    exception
            );

        } catch (
                ExecutionException
                | TimeoutException exception
        ) {

            throw new AssertionError(
                    "Worker did not complete successfully",
                    exception
            );
        }
    }


    /**
     * Verifies that PostgreSQL reports the worker
     * as blocked by the current test transaction.
     */
    private void awaitDatabaseBlocking(
            int blockerPid,
            Worker<?> worker
    ) {

        int waitingPid =
                await(worker.backendPid());

        assertNotEquals(
                blockerPid,
                waitingPid,
                "Workers must use separate database sessions"
        );

        long deadline =
                System.nanoTime()
                        + TimeUnit.SECONDS.toNanos(8);

        while (System.nanoTime() < deadline) {

            Boolean blocked =
                    jdbcTemplate.queryForObject(
                            """
                            SELECT CAST(? AS INTEGER)
                                = ANY(
                                    pg_blocking_pids(
                                        CAST(? AS INTEGER)
                                    )
                                )
                            """,
                            Boolean.class,
                            blockerPid,
                            waitingPid
                    );

            if (Boolean.TRUE.equals(blocked)) {

                System.out.printf(
                        "[LOCK VERIFIED] backend %d waits for backend %d%n",
                        waitingPid,
                        blockerPid
                );

                return;
            }

            assertFalse(
                    worker.result().isDone(),
                    "Worker completed before blocking was observed"
            );

            try {

                Thread.sleep(25);

            } catch (InterruptedException exception) {

                Thread.currentThread().interrupt();

                throw new AssertionError(
                        "Lock observation interrupted",
                        exception
                );
            }
        }

        fail(
                "Expected PostgreSQL blocking was not observed"
        );
    }


    private void assertWorkerAuthenticationRejected(
            Worker<AuthenticatedNode> worker
    ) {

        ExecutionException exception =
                assertThrows(
                        ExecutionException.class,

                        () -> worker.result().get(
                                25,
                                TimeUnit.SECONDS
                        )
                );

        AuthenticationException failure =
                assertInstanceOf(
                        AuthenticationException.class,
                        exception.getCause()
                );

        assertEquals(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,
                failure.getReason()
        );
    }


    // ==========================================
    // Scenario 1: Two concurrent authentications
    // ==========================================

    @Test
    void shouldThrottleConcurrentAuthenticationUpdates() {

        AtomicReference<Worker<AuthenticatedNode>>
                secondWorker = new AtomicReference<>();

        Instant firstUsage =
                transactionTemplate.execute(status -> {

                    configureTransactionTimeouts();

                    int firstPid = backendPid();

                    AuthenticatedNode first =
                            authenticate();

                    assertEquals(
                            nodeId,
                            first.nodeId()
                    );

                    Instant usage =
                            readLastUsedAt();

                    assertNotNull(usage);

                    Worker<AuthenticatedNode> second =
                            startWorker(
                                    this::authenticate
                            );

                    secondWorker.set(second);

                    awaitDatabaseBlocking(
                            firstPid,
                            second
                    );

                    // Commit when the callback returns.

                    return usage;
                });

        AuthenticatedNode second =
                await(
                        secondWorker.get().result()
                );

        assertEquals(
                nodeId,
                second.nodeId()
        );

        assertEquals(
                credentialId,
                second.credentialId()
        );

        assertEquals(
                firstUsage,
                readLastUsedAt(),
                "Concurrent request must not replace the timestamp"
        );

        assertFalse(isRevoked());

        System.out.println(
                "[SCENARIO PASSED] TWO_AUTHENTICATIONS"
        );
    }


    // ==========================================
    // Scenario 2: Revocation wins
    // ==========================================

    @Test
    void shouldRejectAuthenticationWhenRevocationWins() {

        AtomicReference<Worker<AuthenticatedNode>>
                authenticationWorker =
                        new AtomicReference<>();

        transactionTemplate.executeWithoutResult(status -> {

            configureTransactionTimeouts();

            int revocationPid = backendPid();

            credentialService.revokeCredential(
                    nodeId,
                    "Concurrent revocation test"
            );

            assertTrue(isRevoked());

            Worker<AuthenticatedNode> worker =
                    startWorker(this::authenticate);

            authenticationWorker.set(worker);

            awaitDatabaseBlocking(
                    revocationPid,
                    worker
            );

            // Commit revocation and release row lock.
        });

        assertWorkerAuthenticationRejected(
                authenticationWorker.get()
        );

        assertTrue(isRevoked());

        assertNull(readLastUsedAt());

        System.out.println(
                "[SCENARIO PASSED] REVOCATION_WINS"
        );
    }


    // ==========================================
    // Scenario 3: Authentication wins
    // ==========================================

    @Test
    void shouldPreserveUsageWhenAuthenticationWins() {

        AtomicReference<Worker<Void>>
                revocationWorker =
                        new AtomicReference<>();

        Instant authenticatedUsage =
                transactionTemplate.execute(status -> {

                    configureTransactionTimeouts();

                    int authenticationPid =
                            backendPid();

                    AuthenticatedNode authenticated =
                            authenticate();

                    assertEquals(
                            nodeId,
                            authenticated.nodeId()
                    );

                    Instant usage =
                            readLastUsedAt();

                    assertNotNull(usage);

                    Worker<Void> worker =
                            startWorker(() -> {

                                credentialService
                                        .revokeCredential(
                                                nodeId,
                                                "Revocation after authentication"
                                        );

                                return null;
                            });

                    revocationWorker.set(worker);

                    awaitDatabaseBlocking(
                            authenticationPid,
                            worker
                    );

                    return usage;
                });

        await(
                revocationWorker.get().result()
        );

        assertTrue(isRevoked());

        assertEquals(
                authenticatedUsage,
                readLastUsedAt()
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

        System.out.println(
                "[SCENARIO PASSED] AUTHENTICATION_WINS"
        );
    }


    // ==========================================
    // Scenario 4: First authentication rolls back
    // ==========================================

    @Test
    void shouldRecordUsageAfterFirstAuthenticationRollsBack() {

        AtomicReference<Worker<AuthenticatedNode>>
                secondWorker = new AtomicReference<>();

        Instant rolledBackUsage =
                transactionTemplate.execute(status -> {

                    configureTransactionTimeouts();

                    int firstPid = backendPid();

                    authenticate();

                    Instant firstUsage =
                            readLastUsedAt();

                    assertNotNull(firstUsage);

                    Worker<AuthenticatedNode> second =
                            startWorker(
                                    this::authenticate
                            );

                    secondWorker.set(second);

                    awaitDatabaseBlocking(
                            firstPid,
                            second
                    );

                    status.setRollbackOnly();

                    return firstUsage;
                });

        AuthenticatedNode second =
                await(
                        secondWorker.get().result()
                );

        assertEquals(
                nodeId,
                second.nodeId()
        );

        Instant committedUsage =
                readLastUsedAt();

        assertNotNull(committedUsage);

        assertFalse(
                committedUsage.isBefore(
                        rolledBackUsage
                )
        );

        assertFalse(isRevoked());

        System.out.println(
                "[SCENARIO PASSED] FIRST_AUTHENTICATION_ROLLS_BACK"
        );
    }
}
