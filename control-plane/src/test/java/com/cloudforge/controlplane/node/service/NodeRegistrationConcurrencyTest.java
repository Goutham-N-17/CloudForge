
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;

import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationResponse;
import com.cloudforge.controlplane.node.exception.NodeRegistrationException;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;


import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class NodeRegistrationConcurrencyTest {

    @Autowired
    private NodeRegistrationService registrationService;

    @Autowired
    private EnrollmentTokenService enrollmentTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;


    // ==========================================
    // Result representation
    // ==========================================

    enum Outcome {

        SUCCESS,

        TOKEN_CONSUMED,

        NODE_NAME_CONFLICT
    }


    record RegistrationResult(

            int requestIndex,

            Outcome outcome,

            UUID nodeId

    ) {
    }


    // ==========================================
    // Database safety and cleanup
    // ==========================================

    @BeforeEach
    void prepareDatabase() {

        verifyTestDatabase();

        cleanDatabase();
    }


    @AfterEach
    void cleanupDatabase() {

        verifyTestDatabase();

        cleanDatabase();
    }


    private void verifyTestDatabase() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        if (!"cloudforge_test".equals(database)) {

            throw new IllegalStateException(
                    "Concurrency tests require cloudforge_test"
            );
        }
    }


    private void cleanDatabase() {

        jdbcTemplate.update(
                "DELETE FROM node_metrics"
        );

        jdbcTemplate.update(
                "DELETE FROM node_credentials"
        );

        jdbcTemplate.update(
                "DELETE FROM enrollment_tokens"
        );

        jdbcTemplate.update(
                "DELETE FROM nodes"
        );
    }


    // ==========================================
    // Registration helpers
    // ==========================================

    private IssuedEnrollmentToken issueToken() {

        return enrollmentTokenService.issueToken(

                "Registration concurrency test",

                Duration.ofMinutes(15)
        );
    }


    private NodeRegistrationRequest request(
            String token,
            String nodeName
    ) {

        return new NodeRegistrationRequest(

                token,

                nodeName,

                "worker-host",

                "linux",

                "amd64",

                "Ubuntu 24.04",

                "0.1.0",

                4000,

                4096L,

                51200L
        );
    }


    private RegistrationResult attemptRegistration(
            int requestIndex,
            NodeRegistrationRequest request
    ) {

        try {

            NodeRegistrationResponse response =
                    registrationService.register(request);

            return new RegistrationResult(

                    requestIndex,

                    Outcome.SUCCESS,

                    response.nodeId()
            );

        } catch (EnrollmentTokenException exception) {

            if (exception.getReason()
                    == EnrollmentTokenException.Reason
                            .TOKEN_CONSUMED) {

                return new RegistrationResult(

                        requestIndex,

                        Outcome.TOKEN_CONSUMED,

                        null
                );
            }

            throw exception;

        } catch (NodeRegistrationException exception) {

            if (exception.getReason()
                    == NodeRegistrationException.Reason
                            .NODE_NAME_CONFLICT) {

                return new RegistrationResult(

                        requestIndex,

                        Outcome.NODE_NAME_CONFLICT,

                        null
                );
            }

            throw exception;
        }
    }


    // ==========================================
    // Concurrent execution infrastructure
    // ==========================================

    private List<RegistrationResult> executeConcurrently(
            List<NodeRegistrationRequest> requests
    ) throws Exception {

        int requestCount = requests.size();

        ExecutorService executor =
                Executors.newFixedThreadPool(
                        requestCount
                );

        CountDownLatch ready =
                new CountDownLatch(requestCount);

        CountDownLatch start =
                new CountDownLatch(1);

        List<Future<RegistrationResult>> futures =
                new ArrayList<>();

        try {

            for (int i = 0; i < requestCount; i++) {

                final int requestIndex = i;

                final NodeRegistrationRequest request =
                        requests.get(i);

                Future<RegistrationResult> future =
                        executor.submit(() -> {

                            ready.countDown();

                            if (!start.await(
                                    10,
                                    TimeUnit.SECONDS
                            )) {

                                throw new IllegalStateException(
                                        "Start signal timed out"
                                );
                            }

                            return attemptRegistration(

                                    requestIndex,

                                    request
                            );
                        });

                futures.add(future);
            }


            assertTrue(

                    ready.await(
                            10,
                            TimeUnit.SECONDS
                    ),

                    "All registration workers must be ready"
            );


            // Release all worker threads together.

            start.countDown();


            List<RegistrationResult> results =
                    new ArrayList<>();

            for (Future<RegistrationResult> future
                    : futures) {

                results.add(
                        future.get(
                                30,
                                TimeUnit.SECONDS
                        )
                );
            }

            return results;

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(

                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),

                    "Registration workers must terminate"
            );
        }
    }


    private long countOutcome(
            List<RegistrationResult> results,
            Outcome outcome
    ) {

        return results.stream()

                .filter(result ->
                        result.outcome() == outcome
                )

                .count();
    }


    private void assertOutcomes(

            List<RegistrationResult> results,

            long successes,

            long consumedTokens,

            long nameConflicts

    ) {

        assertEquals(

                successes,

                countOutcome(
                        results,
                        Outcome.SUCCESS
                )
        );

        assertEquals(

                consumedTokens,

                countOutcome(
                        results,
                        Outcome.TOKEN_CONSUMED
                )
        );

        assertEquals(

                nameConflicts,

                countOutcome(
                        results,
                        Outcome.NODE_NAME_CONFLICT
                )
        );

        assertEquals(

                successes
                        + consumedTokens
                        + nameConflicts,

                results.size()
        );
    }


    // ==========================================
    // Independent database verification
    // ==========================================

    private long queryCount(String sql) {

        return jdbcTemplate.queryForObject(
                sql,
                Long.class
        );
    }


    private void assertDatabaseState(

            long nodes,

            long credentials,

            long totalTokens,

            long consumedTokens

    ) {

        assertEquals(

                nodes,

                queryCount(
                        "SELECT COUNT(*) FROM nodes"
                )
        );

        assertEquals(

                credentials,

                queryCount(
                        "SELECT COUNT(*) FROM node_credentials"
                )
        );

        assertEquals(

                totalTokens,

                queryCount(
                        "SELECT COUNT(*) FROM enrollment_tokens"
                )
        );

        assertEquals(

                consumedTokens,

                queryCount(
                        """
                        SELECT COUNT(*)
                        FROM enrollment_tokens
                        WHERE consumed_at IS NOT NULL
                        """
                )
        );

        assertEquals(

                0L,

                queryCount(
                        """
                        SELECT COUNT(*)
                        FROM node_metrics
                        """
                )
        );


        // Every registered node must have exactly
        // one active credential.

        assertEquals(

                0L,

                queryCount(
                        """
                        SELECT COUNT(*)
                        FROM nodes n
                        WHERE (
                            SELECT COUNT(*)
                            FROM node_credentials c
                            WHERE c.node_id = n.id
                            AND c.revoked_at IS NULL
                        ) <> 1
                        """
                )
        );
    }


    private void assertTokenRemainsUsable(UUID tokenId) {

        var row = jdbcTemplate.queryForMap(

                """
                SELECT consumed_at,
                       consumed_by_node_id,
                       revoked_at,
                       expires_at > CURRENT_TIMESTAMP AS unexpired
                FROM enrollment_tokens
                WHERE id = ?
                """,

                tokenId
        );

        assertNull(
                row.get("consumed_at")
        );

        assertNull(
                row.get("consumed_by_node_id")
        );

        assertNull(
                row.get("revoked_at")
        );

        assertEquals(

                Boolean.TRUE,

                row.get("unexpired")
        );
    }


    // ==========================================
    // Test 1: Same token, different names
    // ==========================================

    @Test
    void shouldAllowOnlyOneRegistrationPerToken()
            throws Exception {

        var token = issueToken();

        var results = executeConcurrently(

                List.of(

                        request(
                                token.rawToken(),
                                "worker-01"
                        ),

                        request(
                                token.rawToken(),
                                "worker-02"
                        )
                )
        );

        assertOutcomes(
                results,
                1,
                1,
                0
        );

        assertDatabaseState(
                1,
                1,
                1,
                1
        );
    }


    // ==========================================
    // Test 2: Different tokens, same node name
    // ==========================================

    @Test
    void shouldPreventConcurrentDuplicateNodeNames()
            throws Exception {

        var firstToken = issueToken();

        var secondToken = issueToken();

        var results = executeConcurrently(

                List.of(

                        request(
                                firstToken.rawToken(),
                                "worker-01"
                        ),

                        request(
                                secondToken.rawToken(),
                                "worker-01"
                        )
                )
        );

        assertOutcomes(
                results,
                1,
                0,
                1
        );

        assertDatabaseState(
                1,
                1,
                2,
                1
        );

        var rejected = results.stream()

                .filter(result ->
                        result.outcome()
                                == Outcome.NODE_NAME_CONFLICT
                )

                .findFirst()

                .orElseThrow();

        var unusedToken = rejected.requestIndex() == 0

                ? firstToken

                : secondToken;

        assertTokenRemainsUsable(
                unusedToken.tokenId()
        );
    }


    // ==========================================
    // Test 3: Independent concurrent registration
    // ==========================================

    @Test
    void shouldAllowIndependentRegistrations()
            throws Exception {

        var firstToken = issueToken();

        var secondToken = issueToken();

        var results = executeConcurrently(

                List.of(

                        request(
                                firstToken.rawToken(),
                                "worker-01"
                        ),

                        request(
                                secondToken.rawToken(),
                                "worker-02"
                        )
                )
        );

        assertOutcomes(
                results,
                2,
                0,
                0
        );

        assertNotEquals(

                results.get(0).nodeId(),

                results.get(1).nodeId()
        );

        assertDatabaseState(
                2,
                2,
                2,
                2
        );
    }


    // ==========================================
    // Test 4: Same token and same node name
    // ==========================================

    @Test
    void shouldRejectIdenticalConcurrentRegistration()
            throws Exception {

        var token = issueToken();

        var registrationRequest = request(

                token.rawToken(),

                "worker-01"
        );

        var results = executeConcurrently(

                List.of(
                        registrationRequest,
                        registrationRequest
                )
        );

        // Token validation occurs before name lookup.

        assertOutcomes(
                results,
                1,
                1,
                0
        );

        assertDatabaseState(
                1,
                1,
                1,
                1
        );
    }


    // ==========================================
    // Test 5: Eight requests sharing one token
    // ==========================================

    @Test
    void shouldConsumeSharedTokenExactlyOnceUnderLoad()
            throws Exception {

        var token = issueToken();

        List<NodeRegistrationRequest> requests =
                new ArrayList<>();

        for (int i = 1; i <= 8; i++) {

            requests.add(

                    request(

                            token.rawToken(),

                            "worker-" + i
                    )
            );
        }

        var results = executeConcurrently(requests);

        assertOutcomes(
                results,
                1,
                7,
                0
        );

        assertDatabaseState(
                1,
                1,
                1,
                1
        );
    }


    // ==========================================
    // Test 6: Retry with unused token
    // ==========================================

    @Test
    void shouldAllowRetryAfterConcurrentNameConflict()
            throws Exception {

        var firstToken = issueToken();

        var secondToken = issueToken();

        var results = executeConcurrently(

                List.of(

                        request(
                                firstToken.rawToken(),
                                "worker-01"
                        ),

                        request(
                                secondToken.rawToken(),
                                "worker-01"
                        )
                )
        );

        assertOutcomes(
                results,
                1,
                0,
                1
        );

        assertDatabaseState(
                1,
                1,
                2,
                1
        );

        var rejected = results.stream()

                .filter(result ->
                        result.outcome()
                                == Outcome.NODE_NAME_CONFLICT
                )

                .findFirst()

                .orElseThrow();

        var unusedToken = rejected.requestIndex() == 0

                ? firstToken

                : secondToken;

        assertTokenRemainsUsable(
                unusedToken.tokenId()
        );


        var retryResponse =
                registrationService.register(

                        request(

                                unusedToken.rawToken(),

                                "worker-02"
                        )
                );

        assertNotNull(
                retryResponse.nodeId()
        );

        assertEquals(

                "worker-02",

                retryResponse.nodeName()
        );

        assertDatabaseState(
                2,
                2,
                2,
                2
        );
    }

    @Test
    void shouldTranslateActualDatabaseUniqueConstraintViolation()
            throws Exception {

        var token = issueToken();

        ExecutorService executor =
            Executors.newSingleThreadExecutor();

        TransactionTemplate transaction =
            new TransactionTemplate(transactionManager);

        try {

        Future<RegistrationResult> future =
                transaction.execute(status -> {

                    jdbcTemplate.execute(
                            "SET LOCAL statement_timeout = '20s'"
                    );

                    Node existingNode = new Node(

                            "contended-worker",

                            "existing-host",

                            "linux",

                            "amd64",

                            null,

                            "0.1.0",

                            4000,

                            4096L,

                            null,

                            Instant.now().truncatedTo(
                                    ChronoUnit.MICROS
                            )
                    );

                    nodeRepository.saveAndFlush(
                            existingNode
                    );

                    // This insertion is not committed yet.

                    Future<RegistrationResult> pending =
                            executor.submit(() ->
                                    attemptRegistration(
                                            0,
                                            request(
                                                    token.rawToken(),
                                                    "contended-worker"
                                            )
                                    )
                            );

                        // Wait until PostgreSQL confirms that
                        // the competing INSERT is blocked.

                        
Integer blockingBackendPid =
        jdbcTemplate.queryForObject(
                "SELECT pg_backend_pid()",
                Integer.class
        );

assertNotNull(blockingBackendPid);

long deadline = System.nanoTime()
        + TimeUnit.SECONDS.toNanos(15);

boolean insertBlocked = false;

while (System.nanoTime() < deadline) {

    // Clear cached PostgreSQL statistics.

    jdbcTemplate.execute(
            "SELECT pg_stat_clear_snapshot()"
    );

    // Identify a connection that is waiting
    // for our uncommitted transaction.

    Long blocked = jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*)
            FROM pg_stat_activity
            WHERE datname = current_database()
            AND pid <> pg_backend_pid()
            AND wait_event_type = 'Lock'
            AND query ILIKE '%insert%into%nodes%'
            AND ? = ANY(pg_blocking_pids(pid))
            """,
            Long.class,
            blockingBackendPid
    );

    if (blocked != null && blocked > 0) {

        insertBlocked = true;

        System.out.println(
                "DATABASE INSERT CONTENTION VERIFIED"
        );

        break;
    }

    if (pending.isDone()) {

        fail(
                "Registration finished before "
                + "database contention occurred"
        );
    }

    try {

        Thread.sleep(50);

    } catch (InterruptedException exception) {

        Thread.currentThread().interrupt();

        throw new IllegalStateException(
                "Contention test interrupted",
                exception
        );
    }
}


                        assertTrue(
                                insertBlocked,
                                "Competing INSERT must wait for the unique key"
                        );

                        // Returning commits the first transaction
                        // and releases the competing INSERT.

                        return pending;
                    });

            assertNotNull(future);

            RegistrationResult result =
                    future.get(30, TimeUnit.SECONDS);

            assertEquals(
                    Outcome.NODE_NAME_CONFLICT,
                    result.outcome()
            );

            assertNull(result.nodeId());

            assertEquals(
                    1L,
                    queryCount("SELECT COUNT(*) FROM nodes")
            );

            assertEquals(
                    0L,
                    queryCount(
                            "SELECT COUNT(*) FROM node_credentials"
                    )
            );

            assertTokenRemainsUsable(
                    token.tokenId()
            );

            // The rejected registration must be retryable
            // using another node name.

            var retryResponse = registrationService.register(
                    request(
                            token.rawToken(),
                            "retry-worker"
                    )
            );

            assertNotNull(retryResponse.nodeId());

            assertEquals(
                    "retry-worker",
                    retryResponse.nodeName()
            );

            assertEquals(
                    2L,
                    queryCount("SELECT COUNT(*) FROM nodes")
            );

            assertEquals(
                    1L,
                    queryCount(
                            "SELECT COUNT(*) FROM node_credentials"
                    )
            );

            assertEquals(
                    1L,
                    queryCount(
                            """
                            SELECT COUNT(*)
                            FROM enrollment_tokens
                            WHERE consumed_at IS NOT NULL
                            """
                    )
            );

        } finally {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    ),
                    "Contention worker must terminate"
            );
        }
    }

}
