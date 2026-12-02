
package com.cloudforge.controlplane.node.controller;

import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.security.SecretHasher;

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
import org.springframework.test.web.servlet.ResultActions;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;


@SpringBootTest(properties = {
        "cloudforge.node.metrics-sample-interval-seconds=60",
        "cloudforge.security.credential.usage-update-interval-seconds=60"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(NodeHeartbeatApiIntegrationTest.ClockConfiguration.class)
class AgentApiRollbackTest {

    private static final String FAILURE_MARKER =
            "CLOUDFORGE_TEST_API_FAILURE";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EnrollmentTokenService tokenService;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private NodeHeartbeatApiIntegrationTest.MutableClock clock;


    private enum FailurePoint {

        METRIC_INSERT(
                "node_metrics",
                "INSERT"
        ),

        NODE_UPDATE(
                "nodes",
                "UPDATE"
        ),

        CREDENTIAL_INSERT(
                "node_credentials",
                "INSERT"
        );

        private final String table;

        private final String operation;

        FailurePoint(
                String table,
                String operation
        ) {

            this.table = table;

            this.operation = operation;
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


    private record DatabaseSnapshot(
            List<Map<String, Object>> nodes,
            List<Map<String, Object>> credentials,
            List<Map<String, Object>> tokens,
            List<Map<String, Object>> metrics
    ) {
    }


    @BeforeEach
    void setUp() {

        verifyTestDatabase();

        removeFailureInjection();

        cleanDatabase();

        clock.reset();
    }


    @AfterEach
    void tearDown() {

        verifyTestDatabase();

        removeFailureInjection();

        cleanDatabase();

        assertNoFailureObjects();

        clock.reset();
    }


    private void verifyTestDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                ),
                "Refusing to modify a non-test database"
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive(),
                "Test must not own an outer transaction"
        );
    }


    private void cleanDatabase() {

        verifyTestDatabase();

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


    private void installFailureInjection(
            FailurePoint point
    ) {

        verifyTestDatabase();

        removeFailureInjection();

        jdbcTemplate.execute(
                """
                CREATE FUNCTION public.cf_test_fail_api()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $$
                BEGIN
                    RAISE EXCEPTION
                        'CLOUDFORGE_TEST_API_FAILURE'
                        USING ERRCODE = 'P0001';
                END;
                $$
                """
        );

        jdbcTemplate.execute(
                """
                CREATE TRIGGER cf_test_api_failure
                BEFORE %s ON public.%s
                FOR EACH ROW
                EXECUTE FUNCTION public.cf_test_fail_api()
                """.formatted(
                        point.operation,
                        point.table
                )
        );

        assertEquals(
                1L,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM pg_trigger
                        WHERE tgname = 'cf_test_api_failure'
                        AND NOT tgisinternal
                        """,
                        Long.class
                )
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );
    }


    private void removeFailureInjection() {

        verifyTestDatabase();

        for (FailurePoint point : FailurePoint.values()) {

            jdbcTemplate.execute(
                    """
                    DROP TRIGGER IF EXISTS
                    cf_test_api_failure
                    ON public.%s
                    """.formatted(point.table)
            );
        }

        jdbcTemplate.execute(
                """
                DROP FUNCTION IF EXISTS
                public.cf_test_fail_api()
                """
        );
    }


    private void assertNoFailureObjects() {

        assertEquals(
                0L,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM pg_trigger
                        WHERE tgname = 'cf_test_api_failure'
                        """,
                        Long.class
                )
        );

        assertEquals(
                0L,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM pg_proc
                        WHERE proname = 'cf_test_fail_api'
                        """,
                        Long.class
                )
        );
    }


    private String issueToken() {

        return tokenService.issueToken(
                "API rollback integration test",
                Duration.ofMinutes(15)
        ).rawToken();
    }


    private ResultActions registration(
            String token,
            String nodeName
    ) throws Exception {

        verifyTestDatabase();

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

        return mockMvc.perform(
                post("/api/v1/agents/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content(json)
        );
    }


    private RegisteredNode registerNode(
            String token,
            String name
    ) throws Exception {

        String body = registration(
                token,
                name
        )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        var response = objectMapper.readTree(body);

        return new RegisteredNode(
                UUID.fromString(
                        response.path("nodeId").asText()
                ),
                response.path("credential").asText()
        );
    }


    private ResultActions heartbeat(
            RegisteredNode node,
            long sequence
    ) throws Exception {

        verifyTestDatabase();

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
        );
    }


    private DatabaseSnapshot snapshot() {

        verifyTestDatabase();

        return new DatabaseSnapshot(
                jdbcTemplate.queryForList(
                        """
                        SELECT *
                        FROM nodes
                        ORDER BY id
                        """
                ),

                jdbcTemplate.queryForList(
                        """
                        SELECT id,
                               node_id,
                               created_at,
                               revoked_at,
                               revocation_reason,
                               last_used_at
                        FROM node_credentials
                        ORDER BY id
                        """
                ),

                jdbcTemplate.queryForList(
                        """
                        SELECT id,
                               description,
                               created_at,
                               expires_at,
                               consumed_at,
                               revoked_at,
                               consumed_by_node_id
                        FROM enrollment_tokens
                        ORDER BY id
                        """
                ),

                jdbcTemplate.queryForList(
                        """
                        SELECT *
                        FROM node_metrics
                        ORDER BY id
                        """
                )
        );
    }


    private void assertDatabaseFailure(
            ResultActions result,
            String expectedPath,
            String secret
    ) throws Exception {

        var mvcResult = result
                .andExpect(status().isInternalServerError())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.code")
                        .value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message")
                        .value(
                                "An unexpected internal error occurred"
                        ))
                .andExpect(jsonPath("$.path")
                        .value(expectedPath))
                .andExpect(jsonPath("$.credential")
                        .doesNotExist())
                .andExpect(jsonPath("$.enrollmentToken")
                        .doesNotExist())
                .andExpect(content().string(
                        not(containsString(secret))
                ))
                .andExpect(content().string(
                        not(containsString(FAILURE_MARKER))
                ))
                .andReturn();

        Throwable cause =
                mvcResult.getResolvedException();

        boolean expectedFailureFound = false;

        while (cause != null) {

            if (cause instanceof java.sql.SQLException sql
                    && "P0001".equals(sql.getSQLState())
                    && sql.getMessage() != null
                    && sql.getMessage().contains(
                            FAILURE_MARKER
                    )) {

                expectedFailureFound = true;

                break;
            }

            cause = cause.getCause();
        }

        assertTrue(
                expectedFailureFound,
                "Expected PostgreSQL failure was not observed"
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        System.out.println(
                "SERVICE-OWNED TRANSACTION FAILURE VERIFIED"
        );
    }


    private long countRows(String table) {

        return switch (table) {

            case "nodes" ->
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM nodes",
                            Long.class
                    );

            case "node_metrics" ->
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM node_metrics",
                            Long.class
                    );

            case "node_credentials" ->
                    jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM node_credentials",
                            Long.class
                    );

            default ->
                    throw new IllegalArgumentException(
                            "Unsupported test table"
                    );
        };
    }


    // Test 1: Metric insertion failure

    @Test
    void shouldRollbackHeartbeatWhenMetricInsertionFails()
            throws Exception {

        RegisteredNode node = registerNode(
                issueToken(),
                "metric-worker"
        );

        clock.advanceSeconds(10);

        heartbeat(node, 1)
                .andExpect(status().isOk());

        clock.advanceSeconds(60);

        var before = snapshot();

        installFailureInjection(
                FailurePoint.METRIC_INSERT
        );

        try {

            assertDatabaseFailure(
                    heartbeat(node, 2),
                    "/api/v1/agents/{nodeId}/heartbeat",
                    node.credential()
            );

            assertEquals(before, snapshot());

            assertEquals(
                    1L,
                    countRows("node_metrics")
            );

        } finally {

            removeFailureInjection();
        }

        assertNoFailureObjects();
    }


    // Test 2: Node update failure

    @Test
    void shouldRollbackHeartbeatWhenNodeUpdateFails()
            throws Exception {

        RegisteredNode node = registerNode(
                issueToken(),
                "node-update-worker"
        );

        clock.advanceSeconds(10);

        heartbeat(node, 1)
                .andExpect(status().isOk());

        clock.advanceSeconds(60);

        var before = snapshot();

        installFailureInjection(
                FailurePoint.NODE_UPDATE
        );

        try {

            assertDatabaseFailure(
                    heartbeat(node, 2),
                    "/api/v1/agents/{nodeId}/heartbeat",
                    node.credential()
            );

            assertEquals(before, snapshot());

            assertEquals(
                    1L,
                    countRows("node_metrics")
            );

        } finally {

            removeFailureInjection();
        }

        assertNoFailureObjects();
    }


    // Test 3: Registration credential failure

    @Test
    void shouldRollbackRegistrationWhenCredentialInsertionFails()
            throws Exception {

        String token = issueToken();

        var before = snapshot();

        installFailureInjection(
                FailurePoint.CREDENTIAL_INSERT
        );

        try {

            assertDatabaseFailure(
                    registration(
                            token,
                            "failed-registration-worker"
                    ),
                    "/api/v1/agents/register",
                    token
            );

            assertEquals(before, snapshot());

            assertEquals(
                    0L,
                    countRows("nodes")
            );

            assertEquals(
                    0L,
                    countRows("node_credentials")
            );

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
                            secretHasher.hash(token)
                    )
            );

        } finally {

            removeFailureInjection();
        }

        assertNoFailureObjects();
    }


    // Test 4: Recovery after database failures

    @Test
    void shouldAllowRetryAfterDatabaseFailures()
            throws Exception {

        String token = issueToken();

        installFailureInjection(
                FailurePoint.CREDENTIAL_INSERT
        );

        try {

            assertDatabaseFailure(
                    registration(
                            token,
                            "recovery-worker"
                    ),
                    "/api/v1/agents/register",
                    token
            );

        } finally {

            removeFailureInjection();
        }

        RegisteredNode node = registerNode(
                token,
                "recovery-worker"
        );

        clock.advanceSeconds(10);

        installFailureInjection(
                FailurePoint.METRIC_INSERT
        );

        try {

            assertDatabaseFailure(
                    heartbeat(node, 1),
                    "/api/v1/agents/{nodeId}/heartbeat",
                    node.credential()
            );

            assertEquals(
                    0L,
                    countRows("node_metrics")
            );

        } finally {

            removeFailureInjection();
        }

        heartbeat(node, 1)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedSequence")
                        .value(1));

        assertEquals(
                1L,
                countRows("nodes")
        );

        assertEquals(
                1L,
                countRows("node_credentials")
        );

        assertEquals(
                1L,
                countRows("node_metrics")
        );

        assertEquals(
                1L,
                jdbcTemplate.queryForObject(
                        """
                        SELECT last_heartbeat_sequence
                        FROM nodes
                        WHERE id = ?
                        """,
                        Long.class,
                        node.nodeId()
                )
        );

        assertNoFailureObjects();
    }
}
