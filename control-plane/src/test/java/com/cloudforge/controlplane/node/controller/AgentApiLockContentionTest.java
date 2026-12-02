
package com.cloudforge.controlplane.node.controller;

import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;


@SpringBootTest(properties = {
        "cloudforge.node.metrics-sample-interval-seconds=60",
        "cloudforge.security.credential.usage-update-interval-seconds=60"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(NodeHeartbeatApiIntegrationTest.ClockConfiguration.class)
class AgentApiLockContentionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EnrollmentTokenService tokenService;

    @Autowired
    private NodeCredentialService credentialService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private NodeHeartbeatApiIntegrationTest.MutableClock clock;


    private record RegisteredNode(
            UUID nodeId,
            String credential
    ) {

        @Override
        public String toString() {

            return "RegisteredNode[nodeId="
                    + nodeId
                    + ", credential=REDACTED]";
        }
    }


    @BeforeEach
    void setUp() {

        cleanDatabase();

        clock.reset();
    }


    @AfterEach
    void tearDown() {

        cleanDatabase();

        clock.reset();
    }


    private void cleanDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Refusing to clean a non-test database"
        );

        jdbcTemplate.update("DELETE FROM node_metrics");

        jdbcTemplate.update("DELETE FROM node_credentials");

        jdbcTemplate.update("DELETE FROM enrollment_tokens");

        jdbcTemplate.update("DELETE FROM nodes");
    }


    private RegisteredNode registerNode(
            String nodeName
    ) throws Exception {

        String token = tokenService.issueToken(
                "Database contention integration test",
                Duration.ofMinutes(15)
        ).rawToken();

        String json = """
                {
                    "enrollmentToken": "%s",
                    "nodeName": "%s",
                    "hostname": "worker-host",
                    "platform": "linux",
                    "architecture": "amd64",
                    "agentVersion": "0.1.0",
                    "cpuCapacityMillicores": 4000,
                    "memoryCapacityMib": 8192,
                    "diskCapacityMib": 100000
                }
                """.formatted(token, nodeName);

        String response = mockMvc.perform(
                post("/api/v1/agents/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json)
        )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        var body = objectMapper.readTree(response);

        return new RegisteredNode(
                UUID.fromString(
                        body.path("nodeId").asText()
                ),
                body.path("credential").asText()
        );
    }


    private MvcResult heartbeat(
            RegisteredNode node,
            long sequence
    ) throws Exception {

        String json = """
                {
                    "registrationEpoch": 1,
                    "sequence": %d,
                    "cpuUsagePercent": 25.5,
                    "memoryUsedMib": 2048,
                    "diskFreeMib": 50000,
                    "runningWorkloads": 3
                }
                """.formatted(sequence);

        return mockMvc.perform(
                post(
                        "/api/v1/agents/{nodeId}/heartbeat",
                        node.nodeId()
                )
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + node.credential()
                        )
                        .content(json)
        ).andReturn();
    }


    private void lockNode(UUID nodeId) {

        UUID lockedId = jdbcTemplate.queryForObject(
                """
                SELECT id
                FROM nodes
                WHERE id = ?
                FOR UPDATE
                """,
                UUID.class,
                nodeId
        );

        assertEquals(nodeId, lockedId);
    }


    private int currentBackendPid() {

        return jdbcTemplate.queryForObject(
                "SELECT pg_backend_pid()",
                Integer.class
        );
    }


    private void awaitBlockedTransaction(
            int blockingPid,
            Future<?> blockedRequest
    ) {

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(10);

        while (System.nanoTime() < deadline) {

            assertFalse(
                    blockedRequest.isDone(),
                    "Request completed before lock contention was observed"
            );

            // PostgreSQL may cache activity statistics
            // for the current transaction.

            jdbcTemplate.execute(
                    "SELECT pg_stat_clear_snapshot()"
            );

            Long blockedCount =
                    jdbcTemplate.queryForObject(
                            """
                            SELECT COUNT(*)
                            FROM pg_stat_activity
                            WHERE datname = current_database()
                              AND pid <> pg_backend_pid()
                              AND wait_event_type = 'Lock'
                              AND ? = ANY(pg_blocking_pids(pid))
                            """,
                            Long.class,
                            blockingPid
                    );

            if (blockedCount != null
                    && blockedCount > 0) {

                System.out.println(
                        "DATABASE LOCK CONTENTION VERIFIED"
                );

                return;
            }

            try {

                Thread.sleep(25);

            } catch (InterruptedException exception) {

                Thread.currentThread().interrupt();

                throw new IllegalStateException(
                        "Contention verification interrupted",
                        exception
                );
            }
        }

        fail(
                "PostgreSQL lock contention was not observed "
                        + "within the verification deadline"
        );
    }


    private void assertResponse(
            MvcResult result,
            int expectedStatus,
            String expectedErrorCode
    ) throws Exception {

        var response = result.getResponse();

        assertEquals(
                expectedStatus,
                response.getStatus()
        );

        assertEquals(
                "no-store",
                response.getHeader(
                        HttpHeaders.CACHE_CONTROL
                )
        );

        var body = objectMapper.readTree(
                response.getContentAsString()
        );

        if (expectedErrorCode != null) {

            assertEquals(
                    expectedErrorCode,
                    body.path("code").asText()
            );
        }

        assertFalse(
                body.has("credential")
        );
    }


    private long lastSequence(UUID nodeId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT last_heartbeat_sequence
                FROM nodes
                WHERE id = ?
                """,
                Long.class,
                nodeId
        );
    }


    private long metricCount(UUID nodeId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM node_metrics
                WHERE node_id = ?
                """,
                Long.class,
                nodeId
        );
    }


    private void shutdownExecutor(
            ExecutorService executor
    ) throws InterruptedException {

        executor.shutdownNow();

        assertTrue(
                executor.awaitTermination(
                        30,
                        TimeUnit.SECONDS
                ),
                "Executor failed to terminate"
        );
    }


    @Test
    void shouldWaitForNodeLockBeforeAcceptingHeartbeat()
            throws Exception {

        RegisteredNode node =
                registerNode("locked-worker");

        clock.advanceSeconds(10);

        ExecutorService executor =
                Executors.newSingleThreadExecutor();

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        try {

            Future<MvcResult> request =
                    transaction.execute(tx -> {

                        lockNode(node.nodeId());

                        int blockingPid =
                                currentBackendPid();

                        Future<MvcResult> future =
                                executor.submit(
                                        () -> heartbeat(node, 1)
                                );

                        awaitBlockedTransaction(
                                blockingPid,
                                future
                        );

                        assertFalse(future.isDone());

                        return future;
                    });

            assertNotNull(request);

            MvcResult result = request.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertResponse(result, 200, null);

            assertEquals(
                    1L,
                    lastSequence(node.nodeId())
            );

            assertEquals(
                    1L,
                    metricCount(node.nodeId())
            );

        } finally {

            shutdownExecutor(executor);
        }
    }


    @Test
    void shouldObserveNewerSequenceAfterLockRelease()
            throws Exception {

        RegisteredNode node =
                registerNode("sequence-worker");

        clock.advanceSeconds(10);

        ExecutorService executor =
                Executors.newSingleThreadExecutor();

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        try {

            Future<MvcResult> request =
                    transaction.execute(tx -> {

                        lockNode(node.nodeId());

                        int blockingPid =
                                currentBackendPid();

                        Future<MvcResult> future =
                                executor.submit(
                                        () -> heartbeat(node, 1)
                                );

                        awaitBlockedTransaction(
                                blockingPid,
                                future
                        );

                        // Commit a newer heartbeat while
                        // the older request is waiting.

                        try {

                            MvcResult newer =
                                    heartbeat(node, 5);

                            assertEquals(
                                    200,
                                    newer.getResponse()
                                            .getStatus()
                            );

                        } catch (Exception exception) {

                            throw new IllegalStateException(
                                    "Newer heartbeat failed",
                                    exception
                            );
                        }

                        return future;
                    });

            assertNotNull(request);

            MvcResult result = request.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertResponse(
                    result,
                    409,
                    "STALE_HEARTBEAT"
            );

            assertEquals(
                    5L,
                    lastSequence(node.nodeId())
            );

            assertEquals(
                    1L,
                    metricCount(node.nodeId())
            );

        } finally {

            shutdownExecutor(executor);
        }
    }


    @Test
    void shouldObserveCredentialRevocationAfterLockRelease()
            throws Exception {

        RegisteredNode node =
                registerNode("revocation-worker");

        clock.advanceSeconds(10);

        ExecutorService executor =
                Executors.newSingleThreadExecutor();

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        try {

            Future<MvcResult> request =
                    transaction.execute(tx -> {

                        lockNode(node.nodeId());

                        int blockingPid =
                                currentBackendPid();

                        Future<MvcResult> future =
                                executor.submit(
                                        () -> heartbeat(node, 1)
                                );

                        awaitBlockedTransaction(
                                blockingPid,
                                future
                        );

                        credentialService.revokeCredential(
                                node.nodeId(),
                                "Deterministic contention test"
                        );

                        return future;
                    });

            assertNotNull(request);

            MvcResult result = request.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertResponse(
                    result,
                    401,
                    "AUTHENTICATION_FAILED"
            );

            assertEquals(
                    "Bearer",
                    result.getResponse().getHeader(
                            HttpHeaders.WWW_AUTHENTICATE
                    )
            );

            assertEquals(
                    0L,
                    lastSequence(node.nodeId())
            );

            assertEquals(
                    0L,
                    metricCount(node.nodeId())
            );

            assertEquals(
                    1L,
                    jdbcTemplate.queryForObject(
                            """
                            SELECT COUNT(*)
                            FROM node_credentials
                            WHERE node_id = ?
                            AND revoked_at IS NOT NULL
                            """,
                            Long.class,
                            node.nodeId()
                    )
            );

        } finally {

            shutdownExecutor(executor);
        }
    }


    @Test
    void shouldAllowIndependentNodeWhileAnotherNodeIsLocked()
            throws Exception {

        RegisteredNode first =
                registerNode("locked-worker");

        RegisteredNode second =
                registerNode("independent-worker");

        clock.advanceSeconds(10);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        try {

            Future<MvcResult> blockedRequest =
                    transaction.execute(tx -> {

                        lockNode(first.nodeId());

                        int blockingPid =
                                currentBackendPid();

                        Future<MvcResult> blocked =
                                executor.submit(
                                        () -> heartbeat(first, 1)
                                );

                        awaitBlockedTransaction(
                                blockingPid,
                                blocked
                        );

                        Future<MvcResult> independent =
                                executor.submit(
                                        () -> heartbeat(second, 5)
                                );

                        try {

                            MvcResult result =
                                    independent.get(
                                            10,
                                            TimeUnit.SECONDS
                                    );

                            assertResponse(
                                    result,
                                    200,
                                    null
                            );

                            assertEquals(
                                    5L,
                                    lastSequence(second.nodeId())
                            );

                            assertFalse(
                                    blocked.isDone()
                            );

                        } catch (Exception exception) {

                            throw new IllegalStateException(
                                    "Independent heartbeat failed",
                                    exception
                            );
                        }

                        return blocked;
                    });

            assertNotNull(blockedRequest);

            MvcResult result =
                    blockedRequest.get(
                            30,
                            TimeUnit.SECONDS
                    );

            assertResponse(result, 200, null);

            assertEquals(
                    1L,
                    lastSequence(first.nodeId())
            );

            assertEquals(
                    5L,
                    lastSequence(second.nodeId())
            );

            assertEquals(
                    1L,
                    metricCount(first.nodeId())
            );

            assertEquals(
                    1L,
                    metricCount(second.nodeId())
            );

        } finally {

            shutdownExecutor(executor);
        }
    }
}
