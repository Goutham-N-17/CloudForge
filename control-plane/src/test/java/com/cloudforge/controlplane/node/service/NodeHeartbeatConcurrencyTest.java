
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.cloudforge.controlplane.node.dto.NodeHeartbeatRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationResponse;

import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;

import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.repository.NodeMetricRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;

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

@SpringBootTest(properties = {
        "cloudforge.node.metrics-sample-interval-seconds=60"
})
@ActiveProfiles("test")
@Import(NodeHeartbeatIntegrationTest.ClockConfiguration.class)
class NodeHeartbeatConcurrencyTest {

    private static final Instant START_TIME =
            Instant.parse("2026-12-01T10:00:00Z");

    @Autowired
    private NodeHeartbeatService heartbeatService;

    @Autowired
    private NodeRegistrationService registrationService;

    @Autowired
    private EnrollmentTokenService enrollmentTokenService;

    @Autowired
    private NodeCredentialService credentialService;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeMetricRepository metricRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NodeHeartbeatIntegrationTest.MutableClock clock;

    private NodeRegistrationResponse registration;


    @BeforeEach
    void setUp() {

        verifyTestDatabase();

        cleanDatabase();

        clock.reset(START_TIME);

        registration = registerNode("concurrent-worker");
    }


    @AfterEach
    void tearDown() {

        verifyTestDatabase();

        cleanDatabase();
    }


    private void verifyTestDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Concurrency tests require the test database"
        );
    }


    private void cleanDatabase() {

        jdbcTemplate.update("DELETE FROM node_metrics");
        jdbcTemplate.update("DELETE FROM node_credentials");
        jdbcTemplate.update("DELETE FROM enrollment_tokens");
        jdbcTemplate.update("DELETE FROM nodes");
    }


    private NodeRegistrationResponse registerNode(
            String name
    ) {

        var token = enrollmentTokenService.issueToken(
                "Concurrent heartbeat test",
                Duration.ofMinutes(15)
        );

        return registrationService.register(
                new NodeRegistrationRequest(
                        token.rawToken(),
                        name,
                        name + "-host",
                        "linux",
                        "amd64",
                        null,
                        "0.1.0",
                        4000,
                        8192L,
                        100000L
                )
        );
    }


    private NodeHeartbeatRequest request(long sequence) {

        return new NodeHeartbeatRequest(
                1L,
                sequence,
                25.0 + sequence,
                2048L,
                50000L,
                3
        );
    }


    private enum Outcome {

        ACCEPTED,

        STALE_HEARTBEAT,

        AUTHENTICATION_FAILED,

        CREDENTIAL_ROTATED,

        CREDENTIAL_REVOKED
    }


    private record HeartbeatResult(
            long sequence,
            Outcome outcome
    ) {}


    private HeartbeatResult sendHeartbeat(
            NodeRegistrationResponse target,
            long sequence
    ) {

        try {

            var response = heartbeatService.acceptHeartbeat(
                    target.nodeId(),
                    target.credential(),
                    request(sequence)
            );

            assertEquals(
                    sequence,
                    response.acceptedSequence()
            );

            return new HeartbeatResult(
                    sequence,
                    Outcome.ACCEPTED
            );

        } catch (NodeHeartbeatException exception) {

            if (exception.getReason()
                    == NodeHeartbeatException.Reason
                            .STALE_HEARTBEAT) {

                return new HeartbeatResult(
                        sequence,
                        Outcome.STALE_HEARTBEAT
                );
            }

            throw exception;

        } catch (AuthenticationException exception) {

            if (exception.getReason()
                    == AuthenticationException.Reason
                            .INVALID_CREDENTIAL) {

                return new HeartbeatResult(
                        sequence,
                        Outcome.AUTHENTICATION_FAILED
                );
            }

            throw exception;
        }
    }


    private long currentSequence(UUID nodeId) {

        return nodeRepository.findById(nodeId)
                .orElseThrow()
                .getLastHeartbeatSequence();
    }


    private long metricCount(UUID nodeId) {

        return metricRepository.countByNode_Id(nodeId);
    }


    private long countOutcome(
            List<HeartbeatResult> results,
            Outcome outcome
    ) {

        return results.stream()
                .filter(result -> result.outcome() == outcome)
                .count();
    }


    private long acceptedCount(
            List<HeartbeatResult> results
    ) {

        return countOutcome(
                results,
                Outcome.ACCEPTED
        );
    }


    private long staleCount(
            List<HeartbeatResult> results
    ) {

        return countOutcome(
                results,
                Outcome.STALE_HEARTBEAT
        );
    }


    // Coordinated concurrent execution

    private <T> List<T> executeConcurrently(
            List<Callable<T>> operations
    ) throws Exception {

        int taskCount = operations.size();

        ExecutorService executor =
                Executors.newFixedThreadPool(taskCount);

        CountDownLatch ready =
                new CountDownLatch(taskCount);

        CountDownLatch start =
                new CountDownLatch(1);

        List<Future<T>> futures = new ArrayList<>();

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
                                        "Concurrent start timed out"
                                );
                            }

                            return operation.call();
                        })
                );
            }

            assertTrue(
                    ready.await(15, TimeUnit.SECONDS),
                    "Not all workers became ready"
            );

            start.countDown();

            List<T> results = new ArrayList<>();

            for (Future<T> future : futures) {

                results.add(
                        future.get(30, TimeUnit.SECONDS)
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
                    "Concurrent workers did not terminate"
            );
        }
    }


    @Test
    void shouldAcceptOnlyOneIdenticalHeartbeat()
            throws Exception {

        clock.advanceSeconds(10);

        List<HeartbeatResult> results = executeConcurrently(
                List.of(
                        () -> sendHeartbeat(registration, 1L),
                        () -> sendHeartbeat(registration, 1L)
                )
        );

        assertEquals(1L, acceptedCount(results));

        assertEquals(1L, staleCount(results));

        assertEquals(
                1L,
                currentSequence(registration.nodeId())
        );

        assertEquals(
                1L,
                metricCount(registration.nodeId())
        );
    }


    @Test
    void shouldPreserveHighestConcurrentSequence()
            throws Exception {

        clock.advanceSeconds(10);

        List<HeartbeatResult> results = executeConcurrently(
                List.of(
                        () -> sendHeartbeat(registration, 1L),
                        () -> sendHeartbeat(registration, 2L)
                )
        );

        assertTrue(acceptedCount(results) >= 1);

        assertEquals(
                2L,
                acceptedCount(results) + staleCount(results)
        );

        assertEquals(
                2L,
                currentSequence(registration.nodeId())
        );

        var node = nodeRepository
                .findById(registration.nodeId())
                .orElseThrow();

        assertEquals(
                27.0,
                node.getCpuUsagePercent()
        );

        assertEquals(
                1L,
                metricCount(registration.nodeId())
        );
    }


    @Test
    void shouldAcceptOnlyOneOfEightDuplicateHeartbeats()
            throws Exception {

        clock.advanceSeconds(10);

        List<Callable<HeartbeatResult>> operations =
                new ArrayList<>();

        for (int i = 0; i < 8; i++) {

            operations.add(
                    () -> sendHeartbeat(registration, 1L)
            );
        }

        var results = executeConcurrently(operations);

        assertEquals(1L, acceptedCount(results));

        assertEquals(7L, staleCount(results));

        assertEquals(
                1L,
                currentSequence(registration.nodeId())
        );

        assertEquals(
                1L,
                metricCount(registration.nodeId())
        );
    }


    @Test
    void shouldPreserveHighestOfEightConcurrentSequences()
            throws Exception {

        clock.advanceSeconds(10);

        List<Callable<HeartbeatResult>> operations =
                new ArrayList<>();

        for (long i = 1; i <= 8; i++) {

            long sequence = i;

            operations.add(
                    () -> sendHeartbeat(
                            registration,
                            sequence
                    )
            );
        }

        var results = executeConcurrently(operations);

        assertTrue(acceptedCount(results) >= 1);

        assertEquals(
                8L,
                acceptedCount(results) + staleCount(results)
        );

        assertEquals(
                8L,
                currentSequence(registration.nodeId())
        );

        assertEquals(
                1L,
                metricCount(registration.nodeId())
        );

        var node = nodeRepository
                .findById(registration.nodeId())
                .orElseThrow();

        assertEquals(
                33.0,
                node.getCpuUsagePercent()
        );
    }


    @Test
    void shouldProcessIndependentNodesConcurrently()
            throws Exception {

        var anotherNode =
                registerNode("concurrent-worker-02");

        clock.advanceSeconds(10);

        List<HeartbeatResult> results = executeConcurrently(
                List.of(
                        () -> sendHeartbeat(registration, 1L),
                        () -> sendHeartbeat(anotherNode, 5L)
                )
        );

        assertEquals(2L, acceptedCount(results));

        assertEquals(
                1L,
                currentSequence(registration.nodeId())
        );

        assertEquals(
                5L,
                currentSequence(anotherNode.nodeId())
        );

        assertEquals(
                1L,
                metricCount(registration.nodeId())
        );

        assertEquals(
                1L,
                metricCount(anotherNode.nodeId())
        );
    }


    @Test
    void shouldCreateOnlyOneMetricAtConcurrentSamplingBoundary()
            throws Exception {

        clock.advanceSeconds(10);

        assertEquals(
                Outcome.ACCEPTED,
                sendHeartbeat(registration, 1L).outcome()
        );

        assertEquals(
                1L,
                metricCount(registration.nodeId())
        );

        clock.advanceSeconds(60);

        List<HeartbeatResult> results = executeConcurrently(
                List.of(
                        () -> sendHeartbeat(registration, 2L),
                        () -> sendHeartbeat(registration, 3L),
                        () -> sendHeartbeat(registration, 4L)
                )
        );

        assertEquals(
                3L,
                acceptedCount(results) + staleCount(results)
        );

        assertEquals(
                4L,
                currentSequence(registration.nodeId())
        );

        assertEquals(
                2L,
                metricCount(registration.nodeId())
        );

        var latestMetric = metricRepository
                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                        registration.nodeId()
                )
                .orElseThrow();

        assertEquals(
                clock.instant(),
                latestMetric.getSampledAt()
        );

        assertTrue(
                latestMetric.getHeartbeatSequence() >= 2L
        );

        assertTrue(
                latestMetric.getHeartbeatSequence() <= 4L
        );
    }


    @Test
    void shouldSerializeHeartbeatAndCredentialRotation()
            throws Exception {

        clock.advanceSeconds(10);

        var results = executeConcurrently(
                List.<Callable<Outcome>>of(

                        () -> sendHeartbeat(
                                registration,
                                1L
                        ).outcome(),

                        () -> {

                            credentialService.rotateCredential(
                                    registration.nodeId()
                            );

                            return Outcome.CREDENTIAL_ROTATED;
                        }
                )
        );

        assertEquals(
                Outcome.CREDENTIAL_ROTATED,
                results.get(1)
        );

        Outcome heartbeatOutcome = results.get(0);

        assertTrue(
                heartbeatOutcome == Outcome.ACCEPTED
                        || heartbeatOutcome
                            == Outcome.AUTHENTICATION_FAILED
        );

        long expectedSequence =
                heartbeatOutcome == Outcome.ACCEPTED
                        ? 1L : 0L;

        assertEquals(
                expectedSequence,
                currentSequence(registration.nodeId())
        );

        assertEquals(
                expectedSequence,
                metricCount(registration.nodeId())
        );

        assertEquals(
                Outcome.AUTHENTICATION_FAILED,
                sendHeartbeat(registration, 2L).outcome()
        );

        Long activeCredentials =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM node_credentials
                        WHERE node_id = ?
                          AND revoked_at IS NULL
                        """,
                        Long.class,
                        registration.nodeId()
                );

        assertEquals(1L, activeCredentials);
    }


    @Test
    void shouldSerializeHeartbeatAndCredentialRevocation()
            throws Exception {

        clock.advanceSeconds(10);

        var results = executeConcurrently(
                List.<Callable<Outcome>>of(

                        () -> sendHeartbeat(
                                registration,
                                1L
                        ).outcome(),

                        () -> {

                            credentialService.revokeCredential(
                                    registration.nodeId(),
                                    "Concurrent revocation test"
                            );

                            return Outcome.CREDENTIAL_REVOKED;
                        }
                )
        );

        assertEquals(
                Outcome.CREDENTIAL_REVOKED,
                results.get(1)
        );

        Outcome heartbeatOutcome = results.get(0);

        assertTrue(
                heartbeatOutcome == Outcome.ACCEPTED
                        || heartbeatOutcome
                            == Outcome.AUTHENTICATION_FAILED
        );

        long expectedSequence =
                heartbeatOutcome == Outcome.ACCEPTED
                        ? 1L : 0L;

        assertEquals(
                expectedSequence,
                currentSequence(registration.nodeId())
        );

        assertEquals(
                expectedSequence,
                metricCount(registration.nodeId())
        );

        assertEquals(
                Outcome.AUTHENTICATION_FAILED,
                sendHeartbeat(registration, 2L).outcome()
        );

        Long activeCredentials =
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM node_credentials
                        WHERE node_id = ?
                          AND revoked_at IS NULL
                        """,
                        Long.class,
                        registration.nodeId()
                );

        assertEquals(0L, activeCredentials);
    }
}
