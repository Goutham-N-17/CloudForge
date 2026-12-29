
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

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;


@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NodeRegistrationApiIntegrationTest {

    private static final String REGISTER_PATH =
            "/api/v1/agents/register";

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


    @BeforeEach
    void setUp() {

        cleanDatabase();
    }


    @AfterEach
    void tearDown() {

        cleanDatabase();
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
                "Registration API integration test",
                Duration.ofMinutes(15)
        ).rawToken();
    }


    private String registrationJson(
            String token,
            String nodeName
    ) {

        return """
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
    }


    private ResultActions submit(String json)
            throws Exception {

        return mockMvc.perform(
                post(REGISTER_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content(json)
        );
    }


    private JsonNode register(
            String token,
            String nodeName
    ) throws Exception {

        String body = submit(
                registrationJson(token, nodeName)
        )
                .andExpect(status().isCreated())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readTree(body);
    }


    private long nodeCount() {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM nodes",
                Long.class
        );
    }


    private long credentialCount() {

        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM node_credentials",
                Long.class
        );
    }


    private long consumedTokenCount() {

        return jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM enrollment_tokens
                WHERE consumed_at IS NOT NULL
                """,
                Long.class
        );
    }


    private void assertRegistrationCounts(
            long expected
    ) {

        assertEquals(expected, nodeCount());

        assertEquals(expected, credentialCount());

        assertEquals(expected, consumedTokenCount());

        assertEquals(
                0L,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM node_metrics",
                        Long.class
                )
        );
    }


    private ResultActions assertError(
            ResultActions response,
            int statusCode,
            String errorCode
    ) throws Exception {

        return response
                .andExpect(status().is(statusCode))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.status")
                        .value(statusCode))
                .andExpect(jsonPath("$.code")
                        .value(errorCode))
                .andExpect(jsonPath("$.path")
                        .value(REGISTER_PATH))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.credential")
                        .doesNotExist())
                .andExpect(jsonPath("$.enrollmentToken")
                        .doesNotExist());
    }


    private void assertUnauthorized(String json)
            throws Exception {

        assertError(
                submit(json),
                401,
                "INVALID_ENROLLMENT_TOKEN"
        ).andExpect(header().string(
                HttpHeaders.WWW_AUTHENTICATE,
                "CloudForgeEnrollment"
        ));
    }


    // Successful registration

    @Test
    void shouldRegisterNodeThroughHttp()
            throws Exception {

        String token = issueToken();

        JsonNode response = register(
                token,
                "worker-01"
        );

        assertFalse(response.path("nodeId")
                .asText().isBlank());

        assertEquals(
                "worker-01",
                response.path("nodeName").asText()
        );

        assertEquals(
                "REGISTERING",
                response.path("status").asText()
        );

        assertEquals(
                1L,
                response.path("registrationEpoch").asLong()
        );

        assertEquals(
                10,
                response.path("heartbeatIntervalSeconds").asInt()
        );

        assertTrue(
                secretHasher.isValidSecretFormat(
                        response.path("credential").asText()
                )
        );

        assertTrue(response.hasNonNull("registeredAt"));

        assertFalse(response.has("enrollmentToken"));

        assertRegistrationCounts(1);
    }


    @Test
    void shouldPersistCompleteNodeState()
            throws Exception {

        JsonNode response = register(
                issueToken(),
                "worker-persisted"
        );

        UUID nodeId = UUID.fromString(
                response.path("nodeId").asText()
        );

        var row = jdbcTemplate.queryForMap(
                """
                SELECT *
                FROM nodes
                WHERE id = ?
                """,
                nodeId
        );

        assertEquals(
                "worker-persisted",
                row.get("node_name")
        );

        assertEquals("worker-host", row.get("hostname"));

        assertEquals("linux", row.get("platform"));

        assertEquals("amd64", row.get("architecture"));

        assertEquals("0.1.0", row.get("agent_version"));

        assertEquals(4000, row.get("cpu_capacity_millicores"));

        assertEquals(8192L, row.get("memory_capacity_mib"));

        assertEquals(100000L, row.get("disk_capacity_mib"));

        assertEquals("REGISTERING", row.get("status"));

        assertEquals(1L, row.get("registration_epoch"));

        assertEquals(0L, row.get("last_heartbeat_sequence"));

        assertEquals(true, row.get("reconciliation_required"));

        assertNull(row.get("last_heartbeat_at"));

        assertRegistrationCounts(1);
    }


    @Test
    void shouldPersistOnlyCredentialHash()
            throws Exception {

        JsonNode response = register(
                issueToken(),
                "worker-credential"
        );

        UUID nodeId = UUID.fromString(
                response.path("nodeId").asText()
        );

        String rawCredential =
                response.path("credential").asText();

        var row = jdbcTemplate.queryForMap(
                """
                SELECT credential_hash,
                       revoked_at,
                       last_used_at
                FROM node_credentials
                WHERE node_id = ?
                """,
                nodeId
        );

        String storedHash =
                (String) row.get("credential_hash");

        assertEquals(
                secretHasher.hash(rawCredential),
                storedHash
        );

        assertNotEquals(rawCredential, storedHash);

        assertEquals(64, storedHash.length());

        assertNull(row.get("revoked_at"));

        assertNull(row.get("last_used_at"));

        assertRegistrationCounts(1);
    }


    @Test
    void shouldConsumeEnrollmentTokenAtomically()
            throws Exception {

        String rawToken = issueToken();

        JsonNode response = register(
                rawToken,
                "worker-token"
        );

        UUID nodeId = UUID.fromString(
                response.path("nodeId").asText()
        );

        var row = jdbcTemplate.queryForMap(
                """
                SELECT token_hash,
                       consumed_at,
                       consumed_by_node_id,
                       revoked_at
                FROM enrollment_tokens
                WHERE token_hash = ?
                """,
                secretHasher.hash(rawToken)
        );

        assertEquals(
                secretHasher.hash(rawToken),
                row.get("token_hash")
        );

        assertNotEquals(rawToken, row.get("token_hash"));

        assertNotNull(row.get("consumed_at"));

        assertEquals(
                nodeId,
                row.get("consumed_by_node_id")
        );

        assertNull(row.get("revoked_at"));

        assertRegistrationCounts(1);
    }


    // Enrollment token rejection

    @Test
    void shouldRejectMissingEnrollmentToken()
            throws Exception {

        String json = registrationJson(
                "unused",
                "worker-01"
        ).replace(
                "\"enrollmentToken\": \"unused\",",
                ""
        );

        assertUnauthorized(json);

        assertRegistrationCounts(0);
    }


    @Test
    void shouldRejectMalformedEnrollmentToken()
            throws Exception {

        assertUnauthorized(
                registrationJson(
                        "invalid-token",
                        "worker-01"
                )
        );

        assertRegistrationCounts(0);
    }


    @Test
    void shouldRejectUnknownEnrollmentToken()
            throws Exception {

        String unknownToken = "A".repeat(43);

        assertUnauthorized(
                registrationJson(
                        unknownToken,
                        "worker-01"
                )
        );

        assertRegistrationCounts(0);
    }


    @Test
    void shouldRejectConsumedEnrollmentToken()
            throws Exception {

        String token = issueToken();

        register(token, "worker-01");

        assertUnauthorized(
                registrationJson(
                        token,
                        "worker-02"
                )
        );

        assertRegistrationCounts(1);
    }


    @Test
    void shouldRejectRevokedEnrollmentToken()
            throws Exception {

        var issued = tokenService.issueToken(
                "Revoked token test",
                Duration.ofMinutes(15)
        );

        tokenService.revokeToken(
                issued.tokenId()
        );

        assertUnauthorized(
                registrationJson(
                        issued.rawToken(),
                        "worker-01"
                )
        );

        assertRegistrationCounts(0);

        assertEquals(
                1L,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM enrollment_tokens
                        WHERE revoked_at IS NOT NULL
                        """,
                        Long.class
                )
        );
    }


    // Duplicate node names

    @Test
    void shouldRejectDuplicateNodeName()
            throws Exception {

        register(
                issueToken(),
                "worker-01"
        );

        String secondToken = issueToken();

        assertError(
                submit(
                        registrationJson(
                                secondToken,
                                "worker-01"
                        )
                ),
                409,
                "NODE_NAME_CONFLICT"
        ).andExpect(content().string(
                not(containsString(secondToken))
        ));

        assertRegistrationCounts(1);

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
                        secretHasher.hash(secondToken)
                )
        );
    }


    @Test
    void shouldAllowRetryAfterDuplicateNameRejection()
            throws Exception {

        register(
                issueToken(),
                "worker-01"
        );

        String retryToken = issueToken();

        assertError(
                submit(
                        registrationJson(
                                retryToken,
                                "worker-01"
                        )
                ),
                409,
                "NODE_NAME_CONFLICT"
        );

        register(
                retryToken,
                "worker-02"
        );

        assertRegistrationCounts(2);
    }


    // HTTP and JSON validation

    @Test
    void shouldRejectBlankNodeName()
            throws Exception {

        String token = issueToken();

        assertError(
                submit(
                        registrationJson(token, "")
                ),
                400,
                "VALIDATION_FAILED"
        );

        assertRegistrationCounts(0);
    }


    @Test
    void shouldRejectInvalidCpuCapacity()
            throws Exception {

        String token = issueToken();

        String json = registrationJson(
                token,
                "worker-01"
        ).replace(
                "\"cpuCapacityMillicores\": 4000",
                "\"cpuCapacityMillicores\": 0"
        );

        assertError(
                submit(json),
                400,
                "VALIDATION_FAILED"
        );

        assertRegistrationCounts(0);
    }


    @Test
    void shouldRejectUnknownJsonProperty()
            throws Exception {

        String token = issueToken();

        String json = registrationJson(
                token,
                "worker-01"
        ).replace(
                "\"platform\": \"linux\"",
                "\"platform\": \"linux\", \"unexpected\": true"
        );

        assertError(
                submit(json),
                400,
                "INVALID_REQUEST"
        );

        assertRegistrationCounts(0);
    }


    @Test
    void shouldRejectDuplicateJsonProperty()
            throws Exception {

        String token = issueToken();

        String json = registrationJson(
                token,
                "worker-01"
        ).replace(
                "\"nodeName\": \"worker-01\"",
                "\"nodeName\": \"worker-01\", "
                        + "\"nodeName\": \"worker-02\""
        );

        assertError(
                submit(json),
                400,
                "INVALID_REQUEST"
        );

        assertRegistrationCounts(0);
    }


    // Administrative endpoint isolation

    @Test
    void shouldRefuseAdministrativeNodeListingWithoutOperatorToken()
            throws Exception {

        // ADR-055: the node queries open only to the operator token.
        mockMvc.perform(
                get("/api/v1/nodes")
        ).andExpect(status().isUnauthorized());
    }


    @Test
    void shouldRefuseAdministrativeNodeDetailsToTheNodeCredential()
            throws Exception {

        JsonNode response = register(
                issueToken(),
                "worker-private"
        );

        mockMvc.perform(
                get(
                        "/api/v1/nodes/"
                                + response.path("nodeId").asText()
                )
        ).andExpect(status().isUnauthorized());

        mockMvc.perform(
                get(
                        "/api/v1/nodes/"
                                + response.path("nodeId").asText()
                ).header(
                        "Authorization",
                        "Bearer " + response.path("credential").asText()
                )
        ).andExpect(status().isUnauthorized());

        assertRegistrationCounts(1);
    }


    @Test
    void shouldNotExposeEnrollmentTokenIssuance()
            throws Exception {

        mockMvc.perform(
                post("/api/v1/enrollment-tokens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
        ).andExpect(status().isNotFound());

        assertEquals(
                0L,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM enrollment_tokens",
                        Long.class
                )
        );
    }
}
