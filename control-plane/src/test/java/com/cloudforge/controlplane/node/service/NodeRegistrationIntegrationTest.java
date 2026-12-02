
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.auth.dto.IssuedEnrollmentToken;
import com.cloudforge.controlplane.auth.exception.EnrollmentTokenException;
import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.auth.service.NodeAuthenticationService;

import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationResponse;
import com.cloudforge.controlplane.node.exception.NodeRegistrationException;

import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class NodeRegistrationIntegrationTest {

    @Autowired
    private NodeRegistrationService registrationService;

    @Autowired
    private EnrollmentTokenService enrollmentTokenService;

    @Autowired
    private NodeAuthenticationService authenticationService;

    @Autowired
    private SecretGenerator secretGenerator;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private JdbcTemplate jdbcTemplate;


    // ==========================================
    // Database isolation and cleanup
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
                    "Integration tests require cloudforge_test"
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
    // Test helpers
    // ==========================================

    private IssuedEnrollmentToken issueToken() {

        return enrollmentTokenService.issueToken(
                "Registration integration test",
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


    private NodeRegistrationResponse registerNode() {

        var token = issueToken();

        return registrationService.register(
                request(
                        token.rawToken(),
                        "worker-01"
                )
        );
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


    // ==========================================
    // Test 1: Successful registration
    // ==========================================

    @Test
    void shouldRegisterNodeSuccessfully() {

        var response = registerNode();

        assertNotNull(response.nodeId());

        assertEquals(
                "worker-01",
                response.nodeName()
        );

        assertEquals(
                NodeStatus.REGISTERING,
                response.status()
        );

        assertEquals(
                1L,
                response.registrationEpoch()
        );

        assertEquals(
                10,
                response.heartbeatIntervalSeconds()
        );

        assertNotNull(response.registeredAt());

        assertTrue(
                secretHasher.isValidSecretFormat(
                        response.credential()
                )
        );

        assertEquals(1L, nodeCount());

        assertEquals(1L, credentialCount());

        assertEquals(1L, consumedTokenCount());
    }


    // ==========================================
    // Test 2: Persisted node metadata
    // ==========================================

    @Test
    void shouldPersistNodeMetadata() {

        var response = registerNode();

        var row = jdbcTemplate.queryForMap(
                """
                SELECT node_name,
                       hostname,
                       platform,
                       architecture,
                       os_version,
                       agent_version,
                       cpu_capacity_millicores,
                       memory_capacity_mib,
                       disk_capacity_mib
                FROM nodes
                WHERE id = ?
                """,
                response.nodeId()
        );

        assertEquals(
                "worker-01",
                row.get("node_name")
        );

        assertEquals(
                "worker-host",
                row.get("hostname")
        );

        assertEquals(
                "linux",
                row.get("platform")
        );

        assertEquals(
                "amd64",
                row.get("architecture")
        );

        assertEquals(
                "Ubuntu 24.04",
                row.get("os_version")
        );

        assertEquals(
                "0.1.0",
                row.get("agent_version")
        );

        assertEquals(
                4000,
                row.get("cpu_capacity_millicores")
        );

        assertEquals(
                4096L,
                row.get("memory_capacity_mib")
        );

        assertEquals(
                51200L,
                row.get("disk_capacity_mib")
        );
    }


    // ==========================================
    // Test 3: Initial lifecycle state
    // ==========================================

    @Test
    void shouldPersistSafeInitialLifecycleState() {

        var response = registerNode();

        var row = jdbcTemplate.queryForMap(
                """
                SELECT status,
                       registration_epoch,
                       last_heartbeat_sequence,
                       last_heartbeat_at,
                       last_inventory_at,
                       reconciliation_required,
                       cpu_usage_percent,
                       memory_used_mib,
                       running_workloads
                FROM nodes
                WHERE id = ?
                """,
                response.nodeId()
        );

        assertEquals(
                "REGISTERING",
                row.get("status")
        );

        assertEquals(
                1L,
                row.get("registration_epoch")
        );

        assertEquals(
                0L,
                row.get("last_heartbeat_sequence")
        );

        assertEquals(
                Boolean.TRUE,
                row.get("reconciliation_required")
        );

        assertNull(row.get("last_heartbeat_at"));

        assertNull(row.get("last_inventory_at"));

        assertNull(row.get("cpu_usage_percent"));

        assertNull(row.get("memory_used_mib"));

        assertNull(row.get("running_workloads"));

        Long metrics = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM node_metrics
                WHERE node_id = ?
                """,
                Long.class,
                response.nodeId()
        );

        assertEquals(0L, metrics.longValue());
    }


    // ==========================================
    // Test 4: Token consumption
    // ==========================================

    @Test
    void shouldConsumeEnrollmentToken() {

        var token = issueToken();

        var response = registrationService.register(
                request(
                        token.rawToken(),
                        "worker-01"
                )
        );

        var row = jdbcTemplate.queryForMap(
                """
                SELECT consumed_at,
                       consumed_by_node_id,
                       revoked_at
                FROM enrollment_tokens
                WHERE id = ?
                """,
                token.tokenId()
        );

        assertNotNull(row.get("consumed_at"));

        assertEquals(
                response.nodeId(),
                row.get("consumed_by_node_id")
        );

        assertNull(row.get("revoked_at"));
    }


    // ==========================================
    // Test 5: Credential hash storage
    // ==========================================

    @Test
    void shouldPersistOnlyCredentialHash() {

        var response = registerNode();

        var row = jdbcTemplate.queryForMap(
                """
                SELECT credential_hash,
                       revoked_at,
                       last_used_at
                FROM node_credentials
                WHERE node_id = ?
                """,
                response.nodeId()
        );

        String storedHash =
                (String) row.get("credential_hash");

        assertNotNull(storedHash);

        assertEquals(
                64,
                storedHash.length()
        );

        assertEquals(
                secretHasher.hash(
                        response.credential()
                ),
                storedHash
        );

        assertNotEquals(
                response.credential(),
                storedHash
        );

        assertNull(row.get("revoked_at"));

        assertNull(row.get("last_used_at"));
    }


    // ==========================================
    // Test 6: Authenticate issued credential
    // ==========================================

    @Test
    void shouldAuthenticateNewlyRegisteredNode() {

        var response = registerNode();

        var authenticated =
                authenticationService.authenticate(

                        response.nodeId(),

                        response.credential()
                );

        assertEquals(
                response.nodeId(),
                authenticated.nodeId()
        );

        assertEquals(
                NodeStatus.REGISTERING,
                authenticated.status()
        );

        assertEquals(
                1L,
                authenticated.registrationEpoch()
        );

        assertNotNull(
                authenticated.credentialId()
        );
    }


    // ==========================================
    // Test 7: Token reuse rejection
    // ==========================================

    @Test
    void shouldRejectConsumedEnrollmentToken() {

        var token = issueToken();

        registrationService.register(
                request(
                        token.rawToken(),
                        "worker-01"
                )
        );

        var exception = assertThrows(
                EnrollmentTokenException.class,
                () -> registrationService.register(
                        request(
                                token.rawToken(),
                                "worker-02"
                        )
                )
        );

        assertEquals(
                EnrollmentTokenException.Reason
                        .TOKEN_CONSUMED,
                exception.getReason()
        );

        assertEquals(1L, nodeCount());

        assertEquals(1L, credentialCount());

        assertEquals(1L, consumedTokenCount());
    }


    // ==========================================
    // Test 8: Unknown token
    // ==========================================

    @Test
    void shouldRejectUnknownEnrollmentToken() {

        String unknownToken =
                secretGenerator.generateSecret();

        var exception = assertThrows(
                EnrollmentTokenException.class,
                () -> registrationService.register(
                        request(
                                unknownToken,
                                "worker-01"
                        )
                )
        );

        assertEquals(
                EnrollmentTokenException.Reason
                        .INVALID_TOKEN,
                exception.getReason()
        );

        assertEquals(0L, nodeCount());

        assertEquals(0L, credentialCount());
    }


    // ==========================================
    // Test 9: Revoked token
    // ==========================================

    @Test
    void shouldRejectRevokedEnrollmentToken() {

        var token = issueToken();

        enrollmentTokenService.revokeToken(
                token.tokenId()
        );

        var exception = assertThrows(
                EnrollmentTokenException.class,
                () -> registrationService.register(
                        request(
                                token.rawToken(),
                                "worker-01"
                        )
                )
        );

        assertEquals(
                EnrollmentTokenException.Reason
                        .TOKEN_REVOKED,
                exception.getReason()
        );

        assertEquals(0L, nodeCount());

        assertEquals(0L, credentialCount());

        assertEquals(0L, consumedTokenCount());
    }


    // ==========================================
    // Test 10: Duplicate node name
    // ==========================================

    @Test
    void shouldRejectDuplicateNodeName() {

        registerNode();

        var secondToken = issueToken();

        var exception = assertThrows(
                NodeRegistrationException.class,
                () -> registrationService.register(
                        request(
                                secondToken.rawToken(),
                                "worker-01"
                        )
                )
        );

        assertEquals(
                NodeRegistrationException.Reason
                        .NODE_NAME_CONFLICT,
                exception.getReason()
        );

        assertEquals(1L, nodeCount());

        assertEquals(1L, credentialCount());

        assertEquals(1L, consumedTokenCount());

        // The second token must remain usable.

        var secondResponse =
                registrationService.register(
                        request(
                                secondToken.rawToken(),
                                "worker-02"
                        )
                );

        assertEquals(
                "worker-02",
                secondResponse.nodeName()
        );

        assertEquals(2L, nodeCount());

        assertEquals(2L, credentialCount());

        assertEquals(2L, consumedTokenCount());
    }


    // ==========================================
    // Test 11: Optional metadata
    // ==========================================

    @Test
    void shouldAcceptMissingOptionalMetadata() {

        var token = issueToken();

        var request = new NodeRegistrationRequest(

                token.rawToken(),

                "worker-01",

                "worker-host",

                "linux",

                "amd64",

                null,

                "0.1.0",

                4000,

                4096L,

                null
        );

        var response =
                registrationService.register(request);

        var row = jdbcTemplate.queryForMap(
                """
                SELECT os_version,
                       disk_capacity_mib
                FROM nodes
                WHERE id = ?
                """,
                response.nodeId()
        );

        assertNull(row.get("os_version"));

        assertNull(row.get("disk_capacity_mib"));
    }


    // ==========================================
    // Test 12: Invalid request
    // ==========================================

    @Test
    void shouldRejectInvalidRegistrationRequest() {

        var token = issueToken();

        var exception = assertThrows(
                NodeRegistrationException.class,
                () -> registrationService.register(
                        request(
                                token.rawToken(),
                                " "
                        )
                )
        );

        assertEquals(
                NodeRegistrationException.Reason
                        .INVALID_REQUEST,
                exception.getReason()
        );

        assertEquals(0L, nodeCount());

        assertEquals(0L, credentialCount());

        assertEquals(0L, consumedTokenCount());

        // A validation failure must not consume the token.

        var response = registrationService.register(
                request(
                        token.rawToken(),
                        "worker-01"
                )
        );

        assertNotNull(response.nodeId());

        assertEquals(1L, nodeCount());
    }
}
