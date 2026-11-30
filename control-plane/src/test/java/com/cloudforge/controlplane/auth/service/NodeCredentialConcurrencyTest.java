
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException;
import com.cloudforge.controlplane.auth.exception.CredentialConflictException.Reason;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class NodeCredentialConcurrencyTest {

    @Autowired
    private NodeCredentialService service;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    private TransactionTemplate tx;

    private ExecutorService executor;

    private UUID nodeId;

    private UUID originalCredentialId;

    private boolean safeDatabase;


    // ==========================================
    // Concurrency scenarios
    // ==========================================

    enum Operation {

        ISSUE,
        ROTATE,
        REVOKE
    }


    enum Scenario {

        TWO_INITIAL_ISSUANCES(
                Operation.ISSUE,
                Operation.ISSUE,
                false,
                false
        ),

        TWO_ROTATIONS(
                Operation.ROTATE,
                Operation.ROTATE,
                true,
                false
        ),

        ROTATION_THEN_REVOCATION(
                Operation.ROTATE,
                Operation.REVOKE,
                true,
                false
        ),

        REVOCATION_THEN_ROTATION(
                Operation.REVOKE,
                Operation.ROTATE,
                true,
                false
        ),

        TWO_REVOCATIONS(
                Operation.REVOKE,
                Operation.REVOKE,
                true,
                false
        ),

        FIRST_ROTATION_ROLLS_BACK(
                Operation.ROTATE,
                Operation.ROTATE,
                true,
                true
        );


        final Operation first;

        final Operation second;

        final boolean seedCredential;

        final boolean rollbackFirst;


        Scenario(
                Operation first,
                Operation second,
                boolean seedCredential,
                boolean rollbackFirst
        ) {

            this.first = first;

            this.second = second;

            this.seedCredential = seedCredential;

            this.rollbackFirst = rollbackFirst;
        }
    }


    /**
     * Contains test outcome metadata only.
     * Raw credential values are not retained.
     */
    private record OperationResult(
            UUID credentialId,
            Reason failure
    ) {

        static OperationResult success(UUID id) {

            return new OperationResult(id, null);
        }

        static OperationResult rejected(Reason reason) {

            return new OperationResult(null, reason);
        }
    }


    // ==========================================
    // Setup and cleanup
    // ==========================================

    @BeforeEach
    void setUp() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertEquals("cloudforge_test", database);

        safeDatabase = true;

        tx = new TransactionTemplate(
                transactionManager
        );

        tx.setTimeout(25);

        executor = Executors.newFixedThreadPool(2);
    }


    @AfterEach
    void cleanUp() throws InterruptedException {

        if (executor != null) {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Worker threads did not terminate"
            );
        }

        if (!safeDatabase || nodeId == null) {
            return;
        }

        tx.executeWithoutResult(status -> {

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


    private void createFixture(
            boolean seedCredential
    ) {

        tx.executeWithoutResult(status -> {

            Instant createdAt = clock.instant()
                    .minusSeconds(60)
                    .truncatedTo(ChronoUnit.MICROS);

            Node node = new Node(
                    "credential-race-" + UUID.randomUUID(),
                    "concurrency-test-host",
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

            if (seedCredential) {

                IssuedNodeCredential issued =
                        service.issueInitialCredential(
                                saved
                        );

                originalCredentialId =
                        issued.credentialId();
            }
        });
    }


    // ==========================================
    // Database transaction helpers
    // ==========================================

    private void configureTransactionTimeouts() {

        jdbcTemplate.execute(
                "SET LOCAL lock_timeout = '15s'"
        );

        jdbcTemplate.execute(
                "SET LOCAL statement_timeout = '20s'"
        );
    }


    private int currentBackendPid() {

        return jdbcTemplate.queryForObject(
                "SELECT pg_backend_pid()",
                Integer.class
        );
    }


    private static void awaitLatch(
            CountDownLatch latch,
            String description
    ) {

        try {

            assertTrue(
                    latch.await(20, TimeUnit.SECONDS),
                    description
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Concurrency worker interrupted",
                    exception
            );
        }
    }


    private OperationResult executeOperation(
            Operation operation,
            String revocationReason
    ) {

        return switch (operation) {

            case ISSUE -> {

                Node managedNode =
                        nodeRepository.findById(nodeId)
                                .orElseThrow();

                IssuedNodeCredential issued =
                        service.issueInitialCredential(
                                managedNode
                        );

                yield OperationResult.success(
                        issued.credentialId()
                );
            }

            case ROTATE -> {

                IssuedNodeCredential replacement =
                        service.rotateCredential(nodeId);

                yield OperationResult.success(
                        replacement.credentialId()
                );
            }

            case REVOKE -> {

                service.revokeCredential(
                        nodeId,
                        revocationReason
                );

                yield OperationResult.success(null);
            }
        };
    }


    /**
     * Waits until PostgreSQL confirms that transaction B
     * is blocked by transaction A.
     *
     * Polling does not determine the transaction order.
     * The database blocking relationship is the evidence.
     */
    private void awaitDatabaseBlocking(
            int blockedPid,
            int blockerPid
    ) throws InterruptedException {

        long deadline = System.nanoTime()
                + Duration.ofSeconds(8).toNanos();

        while (System.nanoTime() < deadline) {

            Boolean blocked =
                    jdbcTemplate.queryForObject(
                            """
                            SELECT ? = ANY(
                                pg_blocking_pids(?)
                            )
                            """,
                            Boolean.class,
                            blockerPid,
                            blockedPid
                    );

            if (Boolean.TRUE.equals(blocked)) {

                System.out.println(
                        "[LOCK VERIFIED] backend "
                                + blockedPid
                                + " waits for backend "
                                + blockerPid
                );

                return;
            }

            Thread.sleep(25);
        }

        fail(
                "Expected PostgreSQL blocking relationship "
                        + "was not observed"
        );
    }


    // ==========================================
    // Database verification helpers
    // ==========================================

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


    private boolean isActive(UUID credentialId) {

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


    private long countCredential(UUID credentialId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM node_credentials
                WHERE id = ?
                """,
                Long.class,
                credentialId
        );
    }


    private String revocationReason(
            UUID credentialId
    ) {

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


    private void assertCounts(
            long expectedTotal,
            long expectedActive
    ) {

        assertEquals(
                expectedTotal,
                totalCredentials()
        );

        assertEquals(
                expectedActive,
                activeCredentials()
        );
    }


    // ==========================================
    // Concurrent lifecycle verification
    // ==========================================

    @ParameterizedTest
    @EnumSource(Scenario.class)
    void shouldSerializeCredentialOperations(
            Scenario scenario
    ) throws Exception {

        createFixture(scenario.seedCredential);

        CountDownLatch firstOperationFinished =
                new CountDownLatch(1);

        CountDownLatch releaseFirstTransaction =
                new CountDownLatch(1);

        CompletableFuture<Integer> firstPid =
                new CompletableFuture<>();

        CompletableFuture<Integer> secondPid =
                new CompletableFuture<>();


        // Transaction A completes its operation,
        // but deliberately holds its transaction open.

        Future<OperationResult> firstFuture =
                executor.submit(() -> tx.execute(status -> {

                    configureTransactionTimeouts();

                    firstPid.complete(
                            currentBackendPid()
                    );

                    OperationResult result =
                            executeOperation(
                                    scenario.first,
                                    "First revocation"
                            );

                    firstOperationFinished.countDown();

                    awaitLatch(
                            releaseFirstTransaction,
                            "First transaction was not released"
                    );

                    if (scenario.rollbackFirst) {

                        status.setRollbackOnly();
                    }

                    return result;
                }));


        Future<OperationResult> secondFuture = null;

        OperationResult firstResult;

        OperationResult secondResult;


        try {

            awaitLatch(
                    firstOperationFinished,
                    "First credential operation did not finish"
            );

            // Transaction B starts only after A
            // has executed its operation.

            secondFuture = executor.submit(() -> {

                try {

                    return tx.execute(status -> {

                        configureTransactionTimeouts();

                        secondPid.complete(
                                currentBackendPid()
                        );

                        return executeOperation(
                                scenario.second,
                                "Second revocation"
                        );
                    });

                } catch (
                        CredentialConflictException exception
                ) {

                    // The rejected transaction has already
                    // rolled back when execution reaches here.

                    return OperationResult.rejected(
                            exception.getReason()
                    );
                }
            });


            int backendA =
                    firstPid.get(5, TimeUnit.SECONDS);

            int backendB =
                    secondPid.get(5, TimeUnit.SECONDS);

            assertNotEquals(
                    backendA,
                    backendB,
                    "Transactions must use separate connections"
            );


            // Prove that B is actually blocked by A.

            awaitDatabaseBlocking(
                    backendB,
                    backendA
            );

            assertFalse(
                    secondFuture.isDone(),
                    "Second transaction completed prematurely"
            );


            // Permit A to commit or roll back.

            releaseFirstTransaction.countDown();


            firstResult = firstFuture.get(
                    25,
                    TimeUnit.SECONDS
            );

            secondResult = secondFuture.get(
                    25,
                    TimeUnit.SECONDS
            );

        } finally {

            // Release the worker even when an
            // assertion or database operation fails.

            releaseFirstTransaction.countDown();
        }


        assertNotNull(firstResult);

        assertNotNull(secondResult);

        assertNull(firstResult.failure());


        // ======================================
        // Verify final committed outcomes
        // ======================================

        switch (scenario) {

            case TWO_INITIAL_ISSUANCES -> {

                assertEquals(
                        Reason.ACTIVE_CREDENTIAL_EXISTS,
                        secondResult.failure()
                );

                assertCounts(1, 1);

                assertTrue(
                        isActive(
                                firstResult.credentialId()
                        )
                );
            }


            case TWO_ROTATIONS -> {

                assertNull(secondResult.failure());

                assertCounts(3, 1);

                assertFalse(
                        isActive(originalCredentialId)
                );

                assertFalse(
                        isActive(
                                firstResult.credentialId()
                        )
                );

                assertTrue(
                        isActive(
                                secondResult.credentialId()
                        )
                );
            }


            case ROTATION_THEN_REVOCATION -> {

                assertNull(secondResult.failure());

                assertCounts(2, 0);

                assertFalse(
                        isActive(originalCredentialId)
                );

                assertFalse(
                        isActive(
                                firstResult.credentialId()
                        )
                );

                assertEquals(
                        "Second revocation",
                        revocationReason(
                                firstResult.credentialId()
                        )
                );
            }


            case REVOCATION_THEN_ROTATION -> {

                assertEquals(
                        Reason.ACTIVE_CREDENTIAL_NOT_FOUND,
                        secondResult.failure()
                );

                assertCounts(1, 0);

                assertEquals(
                        "First revocation",
                        revocationReason(
                                originalCredentialId
                        )
                );
            }


            case TWO_REVOCATIONS -> {

                assertNull(secondResult.failure());

                assertCounts(1, 0);

                assertEquals(
                        "First revocation",
                        revocationReason(
                                originalCredentialId
                        )
                );
            }


            case FIRST_ROTATION_ROLLS_BACK -> {

                assertNull(secondResult.failure());

                assertCounts(2, 1);

                // The first replacement must not exist.

                assertEquals(
                        0L,
                        countCredential(
                                firstResult.credentialId()
                        )
                );

                assertFalse(
                        isActive(originalCredentialId)
                );

                assertTrue(
                        isActive(
                                secondResult.credentialId()
                        )
                );
            }
        }

        System.out.println(
                "[SCENARIO PASSED] " + scenario
        );
    }
}
