
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.entity.EnrollmentToken;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException.Reason;
import com.cloudforge.controlplane.auth.repository.EnrollmentTokenRepository;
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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies enrollment service concurrency using
 * independent PostgreSQL transactions.
 *
 * Database lock contention is explicitly observed
 * using pg_blocking_pids().
 *
 * All committed test records are tracked and removed
 * using their exact identifiers.
 */
@SpringBootTest
@ActiveProfiles("test")
class EnrollmentTokenConcurrencyTest {

    @Autowired
    private EnrollmentTokenService service;

    @Autowired
    private EnrollmentTokenRepository tokenRepository;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Clock clock;

    private TransactionTemplate transactionTemplate;

    private ExecutorService executor;

    private final Queue<UUID> tokenIds =
            new ConcurrentLinkedQueue<>();

    private final Queue<UUID> nodeIds =
            new ConcurrentLinkedQueue<>();


    // ==========================================
    // Scenario definitions
    // ==========================================

    enum Scenario {

        TWO_REGISTRATIONS,

        REGISTRATION_WINS,

        REVOCATION_WINS,

        FIRST_REGISTRATION_ROLLS_BACK
    }


    enum Outcome {

        COMMITTED,

        ROLLED_BACK,

        TOKEN_CONSUMED,

        TOKEN_REVOKED,

        REVOCATION_NOT_ALLOWED
    }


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
                new TransactionTemplate(
                        transactionManager
                );

        transactionTemplate.setTimeout(20);

        executor =
                Executors.newFixedThreadPool(2);
    }


    // ==========================================
    // Targeted cleanup
    // ==========================================

    @AfterEach
    void cleanUp() throws InterruptedException {

        if (executor != null) {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            25,
                            TimeUnit.SECONDS
                    ),
                    "Concurrent workers did not terminate"
            );
        }

        if (transactionTemplate == null) {
            return;
        }

        transactionTemplate.executeWithoutResult(
                status -> {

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
    // Transaction helper methods
    // ==========================================

    private void configureTransactionTimeouts() {

        jdbcTemplate.execute(
                "SET LOCAL lock_timeout = '10s'"
        );

        jdbcTemplate.execute(
                "SET LOCAL statement_timeout = '15s'"
        );
    }


    private int currentBackendPid() {

        Integer pid =
                jdbcTemplate.queryForObject(
                        "SELECT pg_backend_pid()",
                        Integer.class
                );

        assertNotNull(pid);

        return pid;
    }


    private void awaitLatch(
            CountDownLatch latch
    ) {

        try {

            assertTrue(
                    latch.await(
                            15,
                            TimeUnit.SECONDS
                    ),
                    "Timed out waiting for transaction signal"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Concurrent test worker interrupted",
                    exception
            );
        }
    }


    /**
     * Observes an actual database lock dependency.
     */
    private void awaitDatabaseBlocking(
            int blockedPid,
            int blockingPid
    ) throws InterruptedException {

        long deadline =
                System.nanoTime()
                        + TimeUnit.SECONDS.toNanos(5);

        while (System.nanoTime() < deadline) {

            Boolean blocked =
                    jdbcTemplate.queryForObject(
                            """
                            SELECT CAST(? AS integer)
                                = ANY(
                                    pg_blocking_pids(
                                        CAST(? AS integer)
                                    )
                                )
                            """,
                            Boolean.class,
                            blockingPid,
                            blockedPid
                    );

            if (Boolean.TRUE.equals(blocked)) {

                return;
            }

            Thread.sleep(25);
        }

        fail(
                "Expected PostgreSQL lock contention "
                        + "was not observed"
        );
    }


    // ==========================================
    // Enrollment fixture helpers
    // ==========================================

    private IssuedEnrollmentToken issueTrackedToken() {

        IssuedEnrollmentToken issued =
                service.issueToken(
                        "Concurrency test token",
                        null
                );

        tokenIds.add(
                issued.tokenId()
        );

        return issued;
    }


    private Node persistTrackedNode() {

        String suffix =
                UUID.randomUUID().toString();

        Instant now =
                clock.instant()
                        .truncatedTo(ChronoUnit.MICROS);

        Node node = new Node(
                "concurrent-node-" + suffix,
                "concurrent-host-" + suffix,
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


    private void registerNode(
            IssuedEnrollmentToken issued
    ) {

        EnrollmentToken locked =
                service.lockUsableToken(
                        issued.rawToken()
                );

        Node node = persistTrackedNode();

        service.consumeLockedToken(
                locked,
                node
        );
    }


    private Outcome rejectionOutcome(
            EnrollmentTokenException exception
    ) {

        Reason reason = exception.getReason();

        return switch (reason) {

            case TOKEN_CONSUMED ->
                    Outcome.TOKEN_CONSUMED;

            case TOKEN_REVOKED ->
                    Outcome.TOKEN_REVOKED;

            case REVOCATION_NOT_ALLOWED ->
                    Outcome.REVOCATION_NOT_ALLOWED;

            default ->
                    throw exception;
        };
    }


    // ==========================================
    // Concurrent transaction tests
    // ==========================================

    @ParameterizedTest(name = "{0}")
    @EnumSource(Scenario.class)
    void shouldSerializeConflictingEnrollmentOperations(
            Scenario scenario
    ) throws Exception {

        IssuedEnrollmentToken issued =
                issueTrackedToken();

        CountDownLatch firstOperationComplete =
                new CountDownLatch(1);

        CountDownLatch releaseFirstTransaction =
                new CountDownLatch(1);

        CountDownLatch secondTransactionStarted =
                new CountDownLatch(1);

        AtomicInteger firstBackendPid =
                new AtomicInteger();

        AtomicInteger secondBackendPid =
                new AtomicInteger();


        // --------------------------------------
        // Worker A: acquire lock and modify token.
        // Keep transaction open until released.
        // --------------------------------------

        Future<Outcome> first =
                executor.submit(() -> {

                    return transactionTemplate.execute(
                            status -> {

                                configureTransactionTimeouts();

                                firstBackendPid.set(
                                        currentBackendPid()
                                );

                                if (scenario
                                        == Scenario.REVOCATION_WINS) {

                                    service.revokeToken(
                                            issued.tokenId()
                                    );

                                } else {

                                    registerNode(issued);
                                }

                                firstOperationComplete
                                        .countDown();

                                awaitLatch(
                                        releaseFirstTransaction
                                );

                                if (scenario
                                        == Scenario
                                        .FIRST_REGISTRATION_ROLLS_BACK) {

                                    status.setRollbackOnly();

                                    return Outcome.ROLLED_BACK;
                                }

                                return Outcome.COMMITTED;
                            }
                    );
                });


        Outcome firstOutcome;
        Outcome secondOutcome;

        try {

            // Ensure worker A has already modified
            // the token while holding its row lock.

            awaitLatch(firstOperationComplete);


            // ----------------------------------
            // Worker B: attempt conflicting action.
            // ----------------------------------

            Future<Outcome> second =
                    executor.submit(() -> {

                        try {

                            return transactionTemplate.execute(
                                    status -> {

                                        configureTransactionTimeouts();

                                        secondBackendPid.set(
                                                currentBackendPid()
                                        );

                                        secondTransactionStarted
                                                .countDown();

                                        if (scenario
                                                == Scenario.REGISTRATION_WINS) {

                                            service.revokeToken(
                                                    issued.tokenId()
                                            );

                                        } else {

                                            registerNode(issued);
                                        }

                                        return Outcome.COMMITTED;
                                    }
                            );

                        } catch (EnrollmentTokenException exception) {

                            // Catch outside the transaction,
                            // after Spring has rolled it back.

                            return rejectionOutcome(
                                    exception
                            );
                        }
                    });


            // Confirm independent database sessions.

            awaitLatch(secondTransactionStarted);

            assertNotEquals(
                    firstBackendPid.get(),
                    secondBackendPid.get()
            );


            // Verify worker B is genuinely waiting
            // for a lock held by worker A.

            awaitDatabaseBlocking(
                    secondBackendPid.get(),
                    firstBackendPid.get()
            );

            assertFalse(
                    second.isDone(),
                    "Second transaction completed before lock release"
            );


            // Let worker A commit or roll back.

            releaseFirstTransaction.countDown();

            firstOutcome =
                    first.get(
                            20,
                            TimeUnit.SECONDS
                    );

            secondOutcome =
                    second.get(
                            20,
                            TimeUnit.SECONDS
                    );

        } finally {

            // Prevent a stranded worker if an
            // assertion fails before lock release.

            releaseFirstTransaction.countDown();
        }


        // --------------------------------------
        // Verify committed database state.
        // --------------------------------------

        verifyFinalState(
                scenario,
                issued,
                firstOutcome,
                secondOutcome
        );
    }


    // ==========================================
    // Final database state verification
    // ==========================================

    private void verifyFinalState(
            Scenario scenario,
            IssuedEnrollmentToken issued,
            Outcome first,
            Outcome second
    ) {

        EnrollmentToken persisted =
                tokenRepository
                        .findById(issued.tokenId())
                        .orElseThrow();

        switch (scenario) {

            case TWO_REGISTRATIONS -> {

                assertEquals(
                        Outcome.COMMITTED,
                        first
                );

                assertEquals(
                        Outcome.TOKEN_CONSUMED,
                        second
                );

                assertTrue(persisted.isConsumed());

                assertFalse(persisted.isRevoked());
            }

            case REGISTRATION_WINS -> {

                assertEquals(
                        Outcome.COMMITTED,
                        first
                );

                assertEquals(
                        Outcome.REVOCATION_NOT_ALLOWED,
                        second
                );

                assertTrue(persisted.isConsumed());

                assertFalse(persisted.isRevoked());
            }

            case REVOCATION_WINS -> {

                assertEquals(
                        Outcome.COMMITTED,
                        first
                );

                assertEquals(
                        Outcome.TOKEN_REVOKED,
                        second
                );

                assertFalse(persisted.isConsumed());

                assertTrue(persisted.isRevoked());
            }

            case FIRST_REGISTRATION_ROLLS_BACK -> {

                assertEquals(
                        Outcome.ROLLED_BACK,
                        first
                );

                assertEquals(
                        Outcome.COMMITTED,
                        second
                );

                assertTrue(persisted.isConsumed());

                assertFalse(persisted.isRevoked());
            }
        }


        // Count only nodes created by this test.

        long persistedNodes =
                nodeIds.stream()

                        .filter(
                                nodeRepository::existsById
                        )

                        .count();

        long expectedNodes =
                scenario == Scenario.REVOCATION_WINS
                        ? 0
                        : 1;

        assertEquals(
                expectedNodes,
                persistedNodes
        );


        // Verify the consumed token references
        // an actual surviving test node.

        if (persisted.isConsumed()) {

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

            assertNotNull(consumedByNodeId);

            assertTrue(
                    nodeIds.contains(consumedByNodeId)
            );

            assertTrue(
                    nodeRepository.existsById(
                            consumedByNodeId
                    )
            );

        } else {

            assertNull(
                    persisted.getConsumedAt()
            );
        }
    }
}
