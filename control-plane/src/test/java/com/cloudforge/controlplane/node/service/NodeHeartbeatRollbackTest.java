
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;

import com.cloudforge.controlplane.node.dto.NodeHeartbeatRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "cloudforge.node.metrics-sample-interval-seconds=60"
})
@ActiveProfiles("test")
@Import(NodeHeartbeatIntegrationTest.ClockConfiguration.class)
class NodeHeartbeatRollbackTest {

    private static final Instant START_TIME =
            Instant.parse("2026-12-01T10:00:00Z");

    private static final String FAILURE_MARKER =
            "CLOUDFORGE_TEST_HEARTBEAT_FAILURE";

    @Autowired
    private NodeHeartbeatService heartbeatService;

    @Autowired
    private NodeRegistrationService registrationService;

    @Autowired
    private EnrollmentTokenService enrollmentTokenService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private NodeHeartbeatIntegrationTest.MutableClock clock;

    private TransactionTemplate transaction;

    private NodeRegistrationResponse registration;


    @BeforeEach
    void setUp() {

        verifyTestDatabase();

        cleanDatabase();

        transaction = new TransactionTemplate(
                transactionManager
        );

        clock.reset(START_TIME);

        var token = enrollmentTokenService.issueToken(
                "Heartbeat rollback test",
                Duration.ofMinutes(15)
        );

        registration = registrationService.register(
                new NodeRegistrationRequest(
                        token.rawToken(),
                        "rollback-worker",
                        "rollback-host",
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


    @AfterEach
    void tearDown() {

        verifyTestDatabase();

        assertFailureObjectsRemoved();

        cleanDatabase();
    }


    private void verifyTestDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Rollback tests require the test database"
        );
    }


    private void cleanDatabase() {

        jdbcTemplate.update("DELETE FROM node_metrics");
        jdbcTemplate.update("DELETE FROM node_credentials");
        jdbcTemplate.update("DELETE FROM enrollment_tokens");
        jdbcTemplate.update("DELETE FROM nodes");
    }


    private void heartbeat(long sequence) {

        heartbeatService.acceptHeartbeat(
                registration.nodeId(),
                registration.credential(),
                new NodeHeartbeatRequest(
                        1L,
                        sequence,
                        25.5,
                        2048L,
                        50000L,
                        3
                )
        );
    }


    private void firstHeartbeat() {

        clock.advanceSeconds(10);

        heartbeat(1L);
    }


    private record DatabaseSnapshot(
            Map<String, Object> node,
            Map<String, Object> credential,
            List<Map<String, Object>> metrics
    ) {}


    private DatabaseSnapshot snapshot() {

        var node = jdbcTemplate.queryForMap(
                """
                SELECT *
                FROM nodes
                WHERE id = ?
                """,
                registration.nodeId()
        );

        var credential = jdbcTemplate.queryForMap(
                """
                SELECT
                    id,
                    node_id,
                    created_at,
                    last_used_at,
                    revoked_at,
                    revocation_reason
                FROM node_credentials
                WHERE node_id = ?
                  AND revoked_at IS NULL
                """,
                registration.nodeId()
        );

        var metrics = jdbcTemplate.queryForList(
                """
                SELECT *
                FROM node_metrics
                WHERE node_id = ?
                ORDER BY id
                """,
                registration.nodeId()
        );

        return new DatabaseSnapshot(
                node,
                credential,
                metrics
        );
    }


    private long currentSequence() {

        return jdbcTemplate.queryForObject(
                """
                SELECT last_heartbeat_sequence
                FROM nodes
                WHERE id = ?
                """,
                Long.class,
                registration.nodeId()
        );
    }


    private long metricCount() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM node_metrics
                WHERE node_id = ?
                """,
                Long.class,
                registration.nodeId()
        );
    }


    // Database failure injection

    private enum FailurePoint {

        METRIC_INSERT,

        NODE_UPDATE
    }


    private void installFailureTrigger(
            FailurePoint failurePoint
    ) {

        verifyTestDatabase();

        jdbcTemplate.execute(
                """
                CREATE FUNCTION public.cf_test_fail_heartbeat()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $$
                BEGIN
                    RAISE EXCEPTION
                        'CLOUDFORGE_TEST_HEARTBEAT_FAILURE'
                        USING ERRCODE = 'P0001';

                    RETURN NEW;
                END;
                $$
                """
        );

        switch (failurePoint) {

            case METRIC_INSERT -> jdbcTemplate.execute(
                    """
                    CREATE TRIGGER cf_test_heartbeat_failure
                    BEFORE INSERT ON public.node_metrics
                    FOR EACH ROW
                    EXECUTE FUNCTION
                        public.cf_test_fail_heartbeat()
                    """
            );

            case NODE_UPDATE -> jdbcTemplate.execute(
                    """
                    CREATE TRIGGER cf_test_heartbeat_failure
                    BEFORE UPDATE ON public.nodes
                    FOR EACH ROW
                    EXECUTE FUNCTION
                        public.cf_test_fail_heartbeat()
                    """
            );
        }
    }


    private void assertFailureObjectsRemoved() {

        Long functionCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM pg_proc p
                JOIN pg_namespace n
                  ON n.oid = p.pronamespace
                WHERE n.nspname = 'public'
                  AND p.proname = 'cf_test_fail_heartbeat'
                """,
                Long.class
        );

        assertEquals(0L, functionCount);

        Long triggerCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM pg_trigger
                WHERE tgname = 'cf_test_heartbeat_failure'
                """,
                Long.class
        );

        assertEquals(0L, triggerCount);
    }


    private void assertInjectedDatabaseFailure(
            Throwable exception
    ) {

        Throwable current = exception;

        while (current != null) {

            if (current instanceof SQLException sqlException) {

                if ("P0001".equals(sqlException.getSQLState())
                        && sqlException.getMessage() != null
                        && sqlException.getMessage()
                                .contains(FAILURE_MARKER)) {

                    return;
                }
            }

            current = current.getCause();
        }

        fail(
                "Expected the injected PostgreSQL failure",
                exception
        );
    }


    private void executeFailingHeartbeat(
            FailurePoint failurePoint,
            long sequence
    ) {

        var exception = assertThrows(
                RuntimeException.class,
                () -> transaction.executeWithoutResult(
                        status -> {

                            installFailureTrigger(
                                    failurePoint
                            );

                            heartbeat(sequence);
                        }
                )
        );

        assertInjectedDatabaseFailure(exception);

        assertFailureObjectsRemoved();
    }


    // Rollback tests

    @Test
    void shouldRollbackEverythingWhenMetricInsertionFails() {

        firstHeartbeat();

        DatabaseSnapshot before = snapshot();

        clock.advanceSeconds(60);

        executeFailingHeartbeat(
                FailurePoint.METRIC_INSERT,
                2L
        );

        assertEquals(before, snapshot());

        assertEquals(1L, currentSequence());

        assertEquals(1L, metricCount());
    }


    @Test
    void shouldRollbackEverythingWhenNodeUpdateFails() {

        firstHeartbeat();

        DatabaseSnapshot before = snapshot();

        clock.advanceSeconds(60);

        executeFailingHeartbeat(
                FailurePoint.NODE_UPDATE,
                2L
        );

        assertEquals(before, snapshot());

        assertEquals(1L, currentSequence());

        assertEquals(1L, metricCount());
    }


    @Test
    void shouldRollbackFirstHeartbeatOnMetricFailure() {

        DatabaseSnapshot before = snapshot();

        clock.advanceSeconds(10);

        executeFailingHeartbeat(
                FailurePoint.METRIC_INSERT,
                1L
        );

        assertEquals(before, snapshot());

        assertEquals(0L, currentSequence());

        assertEquals(0L, metricCount());

        assertNull(
                snapshot().credential().get("last_used_at")
        );
    }


    @Test
    void shouldRollbackSuccessfulHeartbeatInOuterTransaction() {

        firstHeartbeat();

        DatabaseSnapshot before = snapshot();

        clock.advanceSeconds(60);

        transaction.executeWithoutResult(status -> {

            heartbeat(2L);

            // The service has flushed its changes,
            // but the outer transaction has not committed.

            assertEquals(2L, currentSequence());

            assertEquals(2L, metricCount());

            assertNotEquals(before, snapshot());

            status.setRollbackOnly();
        });

        assertEquals(before, snapshot());

        assertEquals(1L, currentSequence());

        assertEquals(1L, metricCount());
    }


    @Test
    void shouldAllowRetryAfterMetricInsertionFailure() {

        firstHeartbeat();

        DatabaseSnapshot before = snapshot();

        clock.advanceSeconds(60);

        executeFailingHeartbeat(
                FailurePoint.METRIC_INSERT,
                2L
        );

        assertEquals(before, snapshot());

        heartbeat(2L);

        assertEquals(2L, currentSequence());

        assertEquals(2L, metricCount());

        assertNotEquals(
                before.credential().get("last_used_at"),
                snapshot().credential().get("last_used_at")
        );
    }


    @Test
    void shouldPreserveEarlierCommittedHeartbeats() {

        firstHeartbeat();

        clock.advanceSeconds(60);

        heartbeat(2L);

        DatabaseSnapshot committedState = snapshot();

        clock.advanceSeconds(60);

        executeFailingHeartbeat(
                FailurePoint.METRIC_INSERT,
                3L
        );

        assertEquals(committedState, snapshot());

        assertEquals(2L, currentSequence());

        assertEquals(2L, metricCount());

        heartbeat(3L);

        assertEquals(3L, currentSequence());

        assertEquals(3L, metricCount());
    }
}
