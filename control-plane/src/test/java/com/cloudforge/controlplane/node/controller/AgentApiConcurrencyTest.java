
package com.cloudforge.controlplane.node.controller;

import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.security.SecretHasher;

import com.fasterxml.jackson.databind.JsonNode;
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

import java.time.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;


@SpringBootTest(properties = {
        "cloudforge.node.metrics-sample-interval-seconds=60",
        "cloudforge.security.credential.usage-update-interval-seconds=60"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(NodeHeartbeatApiIntegrationTest.ClockConfiguration.class)
class AgentApiConcurrencyTest {

    private static final String REGISTER_PATH =
            "/api/v1/agents/register";

    private static final String HEARTBEAT_PATH =
            "/api/v1/agents/{nodeId}/heartbeat";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EnrollmentTokenService tokenService;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NodeHeartbeatApiIntegrationTest.MutableClock clock;


    private record ApiResult(
            int status,
            JsonNode body
    ) {

        @Override
        public String toString() {

            return "ApiResult[status="
                    + status
                    + ", body=REDACTED]";
        }
    }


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


    private String issueToken() {

        return tokenService.issueToken(
                "Concurrent API registration test",
                Duration.ofMinutes(15)
        ).rawToken();
    }


    private ApiResult register(
            String token,
            String nodeName
    ) throws Exception {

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

        var response = mockMvc.perform(
                post(REGISTER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content(json)
        )
                .andReturn()
                .getResponse();

        assertEquals(
                "no-store",
                response.getHeader(
                        HttpHeaders.CACHE_CONTROL
                )
        );

        return new ApiResult(
                response.getStatus(),
                objectMapper.readTree(
                        response.getContentAsString()
                )
        );
    }


    private RegisteredNode registerNode(
            String nodeName
    ) throws Exception {

        ApiResult result = register(
                issueToken(),
                nodeName
        );

        assertEquals(201, result.status());

        return new RegisteredNode(
                UUID.fromString(
                        result.body()
                                .path("nodeId")
                                .asText()
                ),
                result.body()
                        .path("credential")
                        .asText()
        );
    }


    private ApiResult heartbeat(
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

        var response = mockMvc.perform(
                post(
                        HEARTBEAT_PATH,
                        node.nodeId()
                )
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + node.credential()
                        )
                        .content(json)
        )
                .andReturn()
                .getResponse();

        assertEquals(
                "no-store",
                response.getHeader(
                        HttpHeaders.CACHE_CONTROL
                )
        );

        JsonNode body = objectMapper.readTree(
                response.getContentAsString()
        );

        assertFalse(
                body.has("credential")
        );

        assertFalse(
                response.getContentAsString()
                        .contains(node.credential())
        );

        return new ApiResult(
                response.getStatus(),
                body
        );
    }


    private <T> List<T> executeConcurrently(
            List<Callable<T>> operations
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(
                        operations.size()
                );

        CountDownLatch ready =
                new CountDownLatch(
                        operations.size()
                );

        CountDownLatch start =
                new CountDownLatch(1);

        List<Future<T>> futures =
                new ArrayList<>();

        try {

            for (Callable<T> operation : operations) {

                futures.add(
                        executor.submit(() -> {

                            ready.countDown();

                            if (!start.await(
                                    15,
                                    TimeUnit.SECONDS
                            )) {

                                throw new IllegalStateException(
                                        "Start barrier timed out"
                                );
                            }

                            return operation.call();
                        })
                );
            }

            assertTrue(
                    ready.await(
                            15,
                            TimeUnit.SECONDS
                    ),
                    "Workers failed to reach start barrier"
            );

            start.countDown();

            List<T> results = new ArrayList<>();

            for (Future<T> future : futures) {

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
                    "Executor failed to terminate"
            );
        }
    }


    private long countStatus(
            List<ApiResult> results,
            int status
    ) {

        return results.stream()
                .filter(
                        result ->
                                result.status() == status
                )
                .count();
    }


    private void assertErrorCode(
            ApiResult result,
            String expectedCode
    ) {

        assertEquals(
                expectedCode,
                result.body()
                        .path("code")
                        .asText()
        );

        assertEquals(
                result.status(),
                result.body()
                        .path("status")
                        .asInt()
        );

        assertFalse(
                result.body().has("credential")
        );

        assertFalse(
                result.body().has("enrollmentToken")
        );
    }


    private void assertRegistrationCounts(
            long expected
    ) {

        assertEquals(
                expected,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM nodes",
                        Long.class
                )
        );

        assertEquals(
                expected,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM node_credentials",
                        Long.class
                )
        );

        assertEquals(
                expected,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM enrollment_tokens
                        WHERE consumed_at IS NOT NULL
                        """,
                        Long.class
                )
        );
    }


    private long lastSequence(
            RegisteredNode node
    ) {

        return jdbcTemplate.queryForObject(
                """
                SELECT last_heartbeat_sequence
                FROM nodes
                WHERE id = ?
                """,
                Long.class,
                node.nodeId()
        );
    }


    private long metricCount(
            RegisteredNode node
    ) {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM node_metrics
                WHERE node_id = ?
                """,
                Long.class,
                node.nodeId()
        );
    }


    private void assertDuplicateHeartbeatResults(
            List<ApiResult> results,
            int expectedConflicts
    ) {

        assertEquals(
                1L,
                countStatus(results, 200)
        );

        assertEquals(
                expectedConflicts,
                countStatus(results, 409)
        );

        for (ApiResult result : results) {

            if (result.status() == 409) {

                assertErrorCode(
                        result,
                        "STALE_HEARTBEAT"
                );
            }
        }
    }


    // Concurrent registration requests

    @Test
    void shouldAllowOnlyOneRegistrationPerToken()
            throws Exception {

        String token = issueToken();

        List<ApiResult> results =
                executeConcurrently(
                        List.of(
                                () -> register(
                                        token,
                                        "worker-01"
                                ),
                                () -> register(
                                        token,
                                        "worker-02"
                                )
                        )
                );

        assertEquals(
                1L,
                countStatus(results, 201)
        );

        assertEquals(
                1L,
                countStatus(results, 401)
        );

        for (ApiResult result : results) {

            if (result.status() == 401) {

                assertErrorCode(
                        result,
                        "INVALID_ENROLLMENT_TOKEN"
                );

                assertFalse(
                        result.body()
                                .toString()
                                .contains(token)
                );
            }
        }

        assertRegistrationCounts(1);
    }


    @Test
    void shouldRejectConcurrentDuplicateNodeName()
            throws Exception {

        String firstToken = issueToken();

        String secondToken = issueToken();

        List<ApiResult> results =
                executeConcurrently(
                        List.of(
                                () -> register(
                                        firstToken,
                                        "shared-worker"
                                ),
                                () -> register(
                                        secondToken,
                                        "shared-worker"
                                )
                        )
                );

        assertEquals(
                1L,
                countStatus(results, 201)
        );

        assertEquals(
                1L,
                countStatus(results, 409)
        );

        int rejectedIndex =
                results.getFirst().status() == 409
                        ? 0
                        : 1;

        ApiResult rejected =
                results.get(rejectedIndex);

        assertErrorCode(
                rejected,
                "NODE_NAME_CONFLICT"
        );

        String reusableToken =
                rejectedIndex == 0
                        ? firstToken
                        : secondToken;

        assertEquals(
                1L,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM enrollment_tokens
                        WHERE token_hash = ?
                        AND consumed_at IS NULL
                        AND revoked_at IS NULL
                        """,
                        Long.class,
                        secretHasher.hash(reusableToken)
                )
        );

        assertRegistrationCounts(1);

        assertEquals(
                201,
                register(
                        reusableToken,
                        "retry-worker"
                ).status()
        );

        assertRegistrationCounts(2);
    }


    @Test
    void shouldAllowIndependentConcurrentRegistrations()
            throws Exception {

        String firstToken = issueToken();

        String secondToken = issueToken();

        List<ApiResult> results =
                executeConcurrently(
                        List.of(
                                () -> register(
                                        firstToken,
                                        "worker-01"
                                ),
                                () -> register(
                                        secondToken,
                                        "worker-02"
                                )
                        )
                );

        assertEquals(
                2L,
                countStatus(results, 201)
        );

        assertNotEquals(
                results.get(0).body()
                        .path("nodeId").asText(),
                results.get(1).body()
                        .path("nodeId").asText()
        );

        assertNotEquals(
                results.get(0).body()
                        .path("credential").asText(),
                results.get(1).body()
                        .path("credential").asText()
        );

        assertRegistrationCounts(2);
    }


    // Concurrent heartbeat requests

    @Test
    void shouldAcceptOnlyOneDuplicateHeartbeat()
            throws Exception {

        RegisteredNode node =
                registerNode("worker-01");

        clock.advanceSeconds(10);

        List<ApiResult> results =
                executeConcurrently(
                        List.of(
                                () -> heartbeat(node, 1),
                                () -> heartbeat(node, 1)
                        )
                );

        assertDuplicateHeartbeatResults(
                results,
                1
        );

        assertEquals(
                1L,
                lastSequence(node)
        );

        assertEquals(
                1L,
                metricCount(node)
        );
    }


    @Test
    void shouldRejectSevenOfEightDuplicateHeartbeats()
            throws Exception {

        RegisteredNode node =
                registerNode("worker-01");

        clock.advanceSeconds(10);

        List<Callable<ApiResult>> operations =
                new ArrayList<>();

        for (int i = 0; i < 8; i++) {

            operations.add(
                    () -> heartbeat(node, 1)
            );
        }

        List<ApiResult> results =
                executeConcurrently(operations);

        assertDuplicateHeartbeatResults(
                results,
                7
        );

        assertEquals(
                1L,
                lastSequence(node)
        );

        assertEquals(
                1L,
                metricCount(node)
        );
    }


    @Test
    void shouldPreserveHighestConcurrentHeartbeatSequence()
            throws Exception {

        RegisteredNode node =
                registerNode("worker-01");

        clock.advanceSeconds(10);

        List<Callable<ApiResult>> operations =
                new ArrayList<>();

        for (long sequence = 1;
             sequence <= 8;
             sequence++) {

            long submittedSequence = sequence;

            operations.add(
                    () -> heartbeat(
                            node,
                            submittedSequence
                    )
            );
        }

        List<ApiResult> results =
                executeConcurrently(operations);

        assertEquals(
                200,
                results.getLast().status()
        );

        long successfulRequests =
                countStatus(results, 200);

        assertTrue(successfulRequests >= 1);

        assertEquals(
                8L,
                successfulRequests
                        + countStatus(results, 409)
        );

        for (int i = 0; i < results.size(); i++) {

            ApiResult result = results.get(i);

            if (result.status() == 409) {

                assertErrorCode(
                        result,
                        "STALE_HEARTBEAT"
                );

            } else {

                assertEquals(
                        i + 1L,
                        result.body()
                                .path("acceptedSequence")
                                .asLong()
                );
            }
        }

        assertEquals(
                8L,
                lastSequence(node)
        );

        assertEquals(
                1L,
                metricCount(node)
        );
    }


    @Test
    void shouldProcessIndependentNodeHeartbeats()
            throws Exception {

        RegisteredNode first =
                registerNode("worker-01");

        RegisteredNode second =
                registerNode("worker-02");

        clock.advanceSeconds(10);

        List<ApiResult> results =
                executeConcurrently(
                        List.of(
                                () -> heartbeat(first, 1),
                                () -> heartbeat(second, 5)
                        )
                );

        assertEquals(
                2L,
                countStatus(results, 200)
        );

        assertEquals(
                1L,
                lastSequence(first)
        );

        assertEquals(
                5L,
                lastSequence(second)
        );

        assertEquals(
                1L,
                metricCount(first)
        );

        assertEquals(
                1L,
                metricCount(second)
        );
    }


    @Test
    void shouldPersistSingleMetricAtConcurrentSamplingBoundary()
            throws Exception {

        RegisteredNode node =
                registerNode("worker-01");

        clock.advanceSeconds(10);

        assertEquals(
                200,
                heartbeat(node, 1).status()
        );

        assertEquals(
                1L,
                metricCount(node)
        );

        clock.advanceSeconds(60);

        List<ApiResult> results =
                executeConcurrently(
                        List.of(
                                () -> heartbeat(node, 2),
                                () -> heartbeat(node, 3)
                        )
                );

        assertEquals(
                200,
                results.getLast().status()
        );

        assertEquals(
                2L,
                countStatus(results, 200)
                        + countStatus(results, 409)
        );

        for (ApiResult result : results) {

            if (result.status() == 409) {

                assertErrorCode(
                        result,
                        "STALE_HEARTBEAT"
                );
            }
        }

        assertEquals(
                3L,
                lastSequence(node)
        );

        assertEquals(
                2L,
                metricCount(node)
        );

        List<Long> sampledSequences =
                jdbcTemplate.queryForList(
                        """
                        SELECT heartbeat_sequence
                        FROM node_metrics
                        WHERE node_id = ?
                        ORDER BY heartbeat_sequence
                        """,
                        Long.class,
                        node.nodeId()
                );

        assertEquals(
                1L,
                sampledSequences.getFirst()
        );

        assertTrue(
                List.of(2L, 3L)
                        .contains(
                                sampledSequences.getLast()
                        )
        );
    }
}
