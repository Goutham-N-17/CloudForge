
package com.cloudforge.controlplane.node.controller;

import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.auth.service.NodeCredentialService;
import com.cloudforge.controlplane.security.SecretHasher;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;


@SpringBootTest(properties = {
        "cloudforge.node.metrics-sample-interval-seconds=60",
        "cloudforge.security.credential.usage-update-interval-seconds=60"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(NodeHeartbeatApiIntegrationTest.ClockConfiguration.class)
class NodeHeartbeatApiIntegrationTest {

    private static final Instant START_TIME =
            Instant.parse("2026-12-02T03:30:00Z");

    private static final String REGISTER_PATH =
            "/api/v1/agents/register";

    private static final String HEARTBEAT_TEMPLATE =
            "/api/v1/agents/{nodeId}/heartbeat";

    private static final String UNKNOWN_CREDENTIAL =
            "A".repeat(43);


    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EnrollmentTokenService tokenService;

    @Autowired
    private NodeCredentialService credentialService;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MutableClock clock;

    private RegisteredNode worker;


    // Controllable test clock

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        @Primary
        MutableClock heartbeatApiTestClock() {

            return new MutableClock(
                    new AtomicReference<>(START_TIME),
                    ZoneOffset.UTC
            );
        }
    }


    static final class MutableClock extends Clock {

        private final AtomicReference<Instant> currentTime;

        private final ZoneId zone;

        MutableClock(
                AtomicReference<Instant> currentTime,
                ZoneId zone
        ) {

            this.currentTime = currentTime;

            this.zone = zone;
        }


        @Override
        public ZoneId getZone() {

            return zone;
        }


        @Override
        public Clock withZone(ZoneId newZone) {

            return new MutableClock(
                    currentTime,
                    newZone
            );
        }


        @Override
        public Instant instant() {

            return currentTime.get();
        }


        void reset() {

            currentTime.set(START_TIME);
        }


        void advanceSeconds(long seconds) {

            currentTime.updateAndGet(
                    time -> time.plusSeconds(seconds)
            );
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
            Map<String, Object> node,
            List<Map<String, Object>> credentials,
            List<Map<String, Object>> metrics
    ) {
    }


    @BeforeEach
    void setUp() throws Exception {

        cleanDatabase();

        clock.reset();

        worker = registerNode("worker-01");

        clock.advanceSeconds(10);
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
                "Heartbeat API integration test",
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

        String body = mockMvc.perform(
                post(REGISTER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json)
        )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode response = objectMapper.readTree(body);

        return new RegisteredNode(
                UUID.fromString(
                        response.path("nodeId").asText()
                ),
                response.path("credential").asText()
        );
    }


    private String heartbeatJson(
            long epoch,
            long sequence
    ) {

        return """
                {
                    "registrationEpoch": %d,
                    "sequence": %d,
                    "cpuUsagePercent": 25.5,
                    "memoryUsedMib": 2048,
                    "diskFreeMib": 50000,
                    "runningWorkloads": 3
                }
                """.formatted(epoch, sequence);
    }


    private ResultActions submit(
            UUID nodeId,
            String authorization,
            String json
    ) throws Exception {

        var request = post(
                HEARTBEAT_TEMPLATE,
                nodeId
        )
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .content(json);

        if (authorization != null) {

            request.header(
                    HttpHeaders.AUTHORIZATION,
                    authorization
            );
        }

        return mockMvc.perform(request);
    }


    private ResultActions heartbeat(
            long epoch,
            long sequence
    ) throws Exception {

        return submit(
                worker.nodeId(),
                "Bearer " + worker.credential(),
                heartbeatJson(epoch, sequence)
        );
    }


    private ResultActions acceptHeartbeat(
            long sequence
    ) throws Exception {

        return heartbeat(1L, sequence)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.acceptedSequence")
                        .value(sequence))
                .andExpect(jsonPath("$.credential")
                        .doesNotExist());
    }


    private ResultActions assertError(
            ResultActions response,
            int expectedStatus,
            String expectedCode
    ) throws Exception {

        return response
                .andExpect(status().is(expectedStatus))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.status")
                        .value(expectedStatus))
                .andExpect(jsonPath("$.code")
                        .value(expectedCode))
                .andExpect(jsonPath("$.path")
                        .value(HEARTBEAT_TEMPLATE))
                .andExpect(jsonPath("$.credential")
                        .doesNotExist())
                .andExpect(content().string(
                        not(containsString(
                                worker.credential()
                        ))
                ));
    }


    private Map<String, Object> nodeRow() {

        return jdbcTemplate.queryForMap(
                """
                SELECT *
                FROM nodes
                WHERE id = ?
                """,
                worker.nodeId()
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
                worker.nodeId()
        );
    }


    private DatabaseSnapshot snapshot() {

        return new DatabaseSnapshot(
                nodeRow(),
                jdbcTemplate.queryForList(
                        """
                        SELECT id,
                               created_at,
                               revoked_at,
                               revocation_reason,
                               last_used_at
                        FROM node_credentials
                        WHERE node_id = ?
                        ORDER BY id
                        """,
                        worker.nodeId()
                ),
                jdbcTemplate.queryForList(
                        """
                        SELECT *
                        FROM node_metrics
                        WHERE node_id = ?
                        ORDER BY id
                        """,
                        worker.nodeId()
                )
        );
    }


    // Successful heartbeat processing

    @Test
    void shouldAcceptCredentialIssuedByRegistration()
            throws Exception {

        acceptHeartbeat(1L)
                .andExpect(jsonPath("$.nodeId")
                        .value(worker.nodeId().toString()))
                .andExpect(jsonPath("$.registrationEpoch")
                        .value(1))
                .andExpect(jsonPath("$.status")
                        .value("REGISTERING"))
                .andExpect(jsonPath("$.reconciliationRequired")
                        .value(true))
                .andExpect(jsonPath("$.heartbeatIntervalSeconds")
                        .value(10))
                .andExpect(jsonPath("$.serverTime").exists());

        assertEquals(
                1L,
                nodeRow().get("last_heartbeat_sequence")
        );

        assertNotNull(
                nodeRow().get("last_heartbeat_at")
        );

        assertEquals(1L, metricCount());
    }


    @Test
    void shouldPersistLatestResourceUtilization()
            throws Exception {

        acceptHeartbeat(1L);

        var row = nodeRow();

        assertEquals(
                25.5,
                ((Number) row.get("cpu_usage_percent"))
                        .doubleValue(),
                0.0001
        );

        assertEquals(
                2048L,
                row.get("memory_used_mib")
        );

        assertEquals(
                50000L,
                row.get("disk_free_mib")
        );

        assertEquals(
                3,
                row.get("running_workloads")
        );
    }


    @Test
    void shouldUpdateCredentialUsageTimestamp()
            throws Exception {

        acceptHeartbeat(1L);

        var credential = jdbcTemplate.queryForMap(
                """
                SELECT credential_hash, last_used_at
                FROM node_credentials
                WHERE node_id = ?
                AND revoked_at IS NULL
                """,
                worker.nodeId()
        );

        assertEquals(
                secretHasher.hash(worker.credential()),
                credential.get("credential_hash")
        );

        assertNotNull(
                credential.get("last_used_at")
        );
    }


    // Historical metric sampling

    @Test
    void shouldPersistFirstHistoricalMetric()
            throws Exception {

        acceptHeartbeat(1L);

        var metric = jdbcTemplate.queryForMap(
                """
                SELECT *
                FROM node_metrics
                WHERE node_id = ?
                """,
                worker.nodeId()
        );

        assertEquals(
                1L,
                metric.get("heartbeat_sequence")
        );

        assertEquals(
                1L,
                metric.get("registration_epoch")
        );

        assertEquals(
                25.5,
                ((Number) metric.get("cpu_usage_percent"))
                        .doubleValue(),
                0.0001
        );

        assertEquals(
                2048L,
                metric.get("memory_used_mib")
        );

        assertEquals(1L, metricCount());
    }


    @Test
    void shouldSkipHistoricalMetricBeforeSamplingBoundary()
            throws Exception {

        acceptHeartbeat(1L);

        clock.advanceSeconds(59);

        acceptHeartbeat(2L);

        assertEquals(1L, metricCount());

        assertEquals(
                2L,
                nodeRow().get("last_heartbeat_sequence")
        );
    }


    @Test
    void shouldSampleAtExactSixtySecondBoundary()
            throws Exception {

        acceptHeartbeat(1L);

        clock.advanceSeconds(60);

        acceptHeartbeat(2L);

        assertEquals(2L, metricCount());

        assertEquals(
                List.of(1L, 2L),
                jdbcTemplate.queryForList(
                        """
                        SELECT heartbeat_sequence
                        FROM node_metrics
                        WHERE node_id = ?
                        ORDER BY heartbeat_sequence
                        """,
                        Long.class,
                        worker.nodeId()
                )
        );
    }


    // Authentication failures

    @Test
    void shouldRejectMissingCredential()
            throws Exception {

        var before = snapshot();

        assertError(
                submit(
                        worker.nodeId(),
                        null,
                        heartbeatJson(1, 1)
                ),
                401,
                "AUTHENTICATION_FAILED"
        ).andExpect(header().string(
                HttpHeaders.WWW_AUTHENTICATE,
                "Bearer"
        ));

        assertEquals(before, snapshot());
    }


    @Test
    void shouldRejectMalformedCredential()
            throws Exception {

        var before = snapshot();

        assertError(
                submit(
                        worker.nodeId(),
                        "Bearer invalid",
                        heartbeatJson(1, 1)
                ),
                401,
                "AUTHENTICATION_FAILED"
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldRejectUnknownCredential()
            throws Exception {

        var before = snapshot();

        assertError(
                submit(
                        worker.nodeId(),
                        "Bearer " + UNKNOWN_CREDENTIAL,
                        heartbeatJson(1, 1)
                ),
                401,
                "AUTHENTICATION_FAILED"
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldRejectUnknownNode()
            throws Exception {

        var before = snapshot();

        assertError(
                submit(
                        UUID.randomUUID(),
                        "Bearer " + worker.credential(),
                        heartbeatJson(1, 1)
                ),
                401,
                "AUTHENTICATION_FAILED"
        );

        assertEquals(before, snapshot());
    }


    // Credential ownership and management

    @Test
    void shouldRejectCredentialBelongingToAnotherNode()
            throws Exception {

        RegisteredNode anotherWorker =
                registerNode("worker-02");

        var before = snapshot();

        assertError(
                submit(
                        worker.nodeId(),
                        "Bearer " + anotherWorker.credential(),
                        heartbeatJson(1, 1)
                ),
                403,
                "ACCESS_DENIED"
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldRejectRevokedCredential()
            throws Exception {

        credentialService.revokeCredential(
                worker.nodeId(),
                "Integration test revocation"
        );

        var before = snapshot();

        assertError(
                heartbeat(1, 1),
                401,
                "AUTHENTICATION_FAILED"
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldAcceptRotatedCredentialAndRejectOldCredential()
            throws Exception {

        var rotated = credentialService.rotateCredential(
                worker.nodeId()
        );

        assertError(
                heartbeat(1, 1),
                401,
                "AUTHENTICATION_FAILED"
        );

        submit(
                worker.nodeId(),
                "Bearer " + rotated.rawCredential(),
                heartbeatJson(1, 1)
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedSequence")
                        .value(1));

        assertEquals(1L, metricCount());

        assertEquals(
                1L,
                nodeRow().get("last_heartbeat_sequence")
        );
    }


    // Sequence and epoch validation

    @Test
    void shouldRejectDuplicateSequence()
            throws Exception {

        acceptHeartbeat(1L);

        clock.advanceSeconds(60);

        var before = snapshot();

        assertError(
                heartbeat(1, 1),
                409,
                "STALE_HEARTBEAT"
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldRejectLowerSequence()
            throws Exception {

        acceptHeartbeat(5L);

        var before = snapshot();

        assertError(
                heartbeat(1, 3),
                409,
                "STALE_HEARTBEAT"
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldAcceptSequenceGaps()
            throws Exception {

        acceptHeartbeat(1L);

        clock.advanceSeconds(10);

        acceptHeartbeat(10L);

        assertEquals(
                10L,
                nodeRow().get("last_heartbeat_sequence")
        );

        assertEquals(1L, metricCount());
    }


    @Test
    void shouldRejectIncorrectRegistrationEpoch()
            throws Exception {

        var before = snapshot();

        assertError(
                heartbeat(2, 1),
                409,
                "REGISTRATION_EPOCH_MISMATCH"
        );

        assertEquals(before, snapshot());
    }


    // Resource utilization validation

    @ParameterizedTest
    @CsvSource({
            "memoryUsedMib,2048,8193",
            "diskFreeMib,50000,100001",
            "cpuUsagePercent,25.5,101.0"
    })
    void shouldRejectInvalidResourceUtilization(
            String field,
            String originalValue,
            String invalidValue
    ) throws Exception {

        var before = snapshot();

        String json = heartbeatJson(1, 1)
                .replace(
                        "\"" + field + "\": " + originalValue,
                        "\"" + field + "\": " + invalidValue
                );

        assertError(
                submit(
                        worker.nodeId(),
                        "Bearer " + worker.credential(),
                        json
                ),
                400,
                "VALIDATION_FAILED"
        );

        assertEquals(before, snapshot());
    }


    // Lifecycle restrictions

    @Test
    void shouldRejectDisabledNode()
            throws Exception {

        jdbcTemplate.update(
                """
                UPDATE nodes
                SET status = 'DISABLED'
                WHERE id = ?
                """,
                worker.nodeId()
        );

        var before = snapshot();

        assertError(
                heartbeat(1, 1),
                403,
                "ACCESS_DENIED"
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldRejectRemovedNode()
            throws Exception {

        jdbcTemplate.update(
                """
                UPDATE nodes
                SET status = 'REMOVED',
                    removed_at = created_at
                WHERE id = ?
                """,
                worker.nodeId()
        );

        var before = snapshot();

        assertError(
                heartbeat(1, 1),
                403,
                "ACCESS_DENIED"
        );

        assertEquals(before, snapshot());
    }


    // Transaction rollback and retry

    @Test
    void shouldRollbackCredentialUsageOnRejectedHeartbeat()
            throws Exception {

        acceptHeartbeat(1L);

        clock.advanceSeconds(61);

        var before = snapshot();

        assertError(
                heartbeat(1, 1),
                409,
                "STALE_HEARTBEAT"
        );

        assertEquals(before, snapshot());
    }


    @Test
    void shouldAcceptCorrectedRequestAfterRejection()
            throws Exception {

        acceptHeartbeat(1L);

        clock.advanceSeconds(60);

        var before = snapshot();

        String invalidJson = heartbeatJson(1, 2)
                .replace(
                        "\"memoryUsedMib\": 2048",
                        "\"memoryUsedMib\": 99999"
                );

        assertError(
                submit(
                        worker.nodeId(),
                        "Bearer " + worker.credential(),
                        invalidJson
                ),
                400,
                "VALIDATION_FAILED"
        );

        assertEquals(before, snapshot());

        acceptHeartbeat(2L);

        assertEquals(
                2L,
                nodeRow().get("last_heartbeat_sequence")
        );

        assertEquals(2L, metricCount());
    }
}
