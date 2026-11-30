
package com.cloudforge.controlplane.auth.service;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.dto.IssuedNodeCredential;
import com.cloudforge.controlplane.auth.entity.NodeCredential;
import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;
import com.cloudforge.controlplane.auth.repository.NodeCredentialRepository;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;
import com.cloudforge.controlplane.config.SecurityProperties;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "cloudforge.security.credential.usage-update-interval-seconds=60"
})
@ActiveProfiles("test")
@Transactional
class NodeAuthenticationServiceIntegrationTest {

    @Autowired
    private NodeAuthenticationService authenticationService;

    @Autowired
    private NodeCredentialService credentialService;

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private NodeCredentialRepository credentialRepository;

    @Autowired
    private SecretGenerator secretGenerator;

    @Autowired
    private SecretHasher secretHasher;

    @Autowired
    private SecurityProperties securityProperties;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;


    private UUID nodeId;

    private UUID credentialId;

    private String rawCredential;

    private Instant createdAt;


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

        assertEquals(
                60L,
                securityProperties.credential()
                        .usageUpdateInterval()
                        .toSeconds()
        );

        createdAt = Instant.now()
                .minusSeconds(3600)
                .truncatedTo(ChronoUnit.MICROS);

        Node node = createNode();

        nodeId = node.getId();

        rawCredential =
                secretGenerator.generateSecret();

        NodeCredential credential =
                new NodeCredential(
                        node,
                        secretHasher.hash(rawCredential),
                        createdAt
                );

        credentialRepository.saveAndFlush(credential);

        credentialId = credential.getId();

        entityManager.clear();
    }


    // ==========================================
    // Fixture helpers
    // ==========================================

    private Node createNode() {

        String suffix =
                UUID.randomUUID().toString();

        Node node = new Node(
                "auth-test-" + suffix,
                "host-" + suffix,
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                8192L,
                102400L,
                createdAt
        );

        return nodeRepository.saveAndFlush(node);
    }


    private void setNodeStatus(NodeStatus status) {

        entityManager.flush();

        Instant now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        Timestamp timestamp = Timestamp.from(now);

        Timestamp removedAt =
                status == NodeStatus.REMOVED
                        ? timestamp
                        : null;

        int updated = jdbcTemplate.update(
                """
                UPDATE nodes
                SET status = ?,
                    status_changed_at = ?,
                    updated_at = ?,
                    removed_at = ?,
                    version = version + 1
                WHERE id = ?
                """,
                status.name(),
                timestamp,
                timestamp,
                removedAt,
                nodeId
        );

        assertEquals(1, updated);

        entityManager.clear();
    }


    private void setLastUsedAt(Instant timestamp) {

        entityManager.flush();

        int updated = jdbcTemplate.update(
                """
                UPDATE node_credentials
                SET last_used_at = ?
                WHERE id = ?
                """,
                Timestamp.from(timestamp),
                credentialId
        );

        assertEquals(1, updated);

        entityManager.clear();
    }


    private Instant readLastUsedAt() {

        return jdbcTemplate.queryForObject(
                """
                SELECT last_used_at
                FROM node_credentials
                WHERE id = ?
                """,
                (resultSet, rowNumber) -> {

                    Timestamp timestamp =
                            resultSet.getTimestamp(
                                    "last_used_at"
                            );

                    return timestamp == null
                            ? null
                            : timestamp.toInstant();
                },
                credentialId
        );
    }


    private AuthenticatedNode authenticate() {

        return authenticationService.authenticate(
                nodeId,
                rawCredential
        );
    }


    private void assertAuthenticationFailure(
            AuthenticationException.Reason reason,
            Executable action
    ) {

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,
                        action
                );

        assertEquals(
                reason,
                exception.getReason()
        );

        assertEquals(
                "Node authentication failed",
                exception.getMessage()
        );
    }


    private void assertAccessDenied(
            NodeAccessDeniedException.Reason reason,
            Executable action
    ) {

        NodeAccessDeniedException exception =
                assertThrows(
                        NodeAccessDeniedException.class,
                        action
                );

        assertEquals(
                reason,
                exception.getReason()
        );

        assertEquals(
                "Node access denied",
                exception.getMessage()
        );
    }


    // ==========================================
    // Successful authentication
    // ==========================================

    @Test
    void shouldAuthenticatePersistedCredential() {

        AuthenticatedNode authenticated =
                authenticate();

        assertEquals(
                nodeId,
                authenticated.nodeId()
        );

        assertEquals(
                credentialId,
                authenticated.credentialId()
        );

        assertEquals(
                NodeStatus.REGISTERING,
                authenticated.status()
        );

        assertEquals(
                1L,
                authenticated.registrationEpoch()
        );

        String storedHash =
                jdbcTemplate.queryForObject(
                        """
                        SELECT credential_hash
                        FROM node_credentials
                        WHERE id = ?
                        """,
                        String.class,
                        credentialId
                );

        assertEquals(
                secretHasher.hash(rawCredential),
                storedHash
        );

        assertNotEquals(
                rawCredential,
                storedHash
        );
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "REGISTERING",
                    "READY",
                    "SUSPECT",
                    "UNREACHABLE",
                    "DRAINING"
            }
    )
    void shouldAuthenticateEligibleNodeStatus(
            NodeStatus status
    ) {

        setNodeStatus(status);

        AuthenticatedNode authenticated =
                authenticate();

        assertEquals(
                nodeId,
                authenticated.nodeId()
        );

        assertEquals(
                status,
                authenticated.status()
        );

        assertNotNull(readLastUsedAt());
    }


    // ==========================================
    // Invalid credentials
    // ==========================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void shouldRejectMissingCredential(
            String suppliedCredential
    ) {

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL,

                () -> authenticationService.authenticate(
                        nodeId,
                        suppliedCredential
                )
        );

        assertNull(readLastUsedAt());
    }


    @ParameterizedTest
    @ValueSource(strings = {
            "invalid",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB"
    })
    void shouldRejectMalformedCredential(
            String suppliedCredential
    ) {

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .MALFORMED_CREDENTIAL,

                () -> authenticationService.authenticate(
                        nodeId,
                        suppliedCredential
                )
        );

        assertNull(readLastUsedAt());
    }


    @Test
    void shouldRejectUnknownCredential() {

        String unknownCredential =
                secretGenerator.generateSecret();

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,

                () -> authenticationService.authenticate(
                        nodeId,
                        unknownCredential
                )
        );

        assertNull(readLastUsedAt());
    }


    // ==========================================
    // Node authorization
    // ==========================================

    @Test
    void shouldRejectCredentialForAnotherNode() {

        Node anotherNode = createNode();

        assertAccessDenied(
                NodeAccessDeniedException.Reason
                        .NODE_MISMATCH,

                () -> authenticationService.authenticate(
                        anotherNode.getId(),
                        rawCredential
                )
        );

        assertNull(readLastUsedAt());
    }


    @Test
    void shouldRejectDisabledNode() {

        setNodeStatus(NodeStatus.DISABLED);

        assertAccessDenied(
                NodeAccessDeniedException.Reason
                        .NODE_DISABLED,

                this::authenticate
        );

        assertNull(readLastUsedAt());
    }


    @Test
    void shouldRejectRemovedNode() {

        setNodeStatus(NodeStatus.REMOVED);

        assertAccessDenied(
                NodeAccessDeniedException.Reason
                        .NODE_REMOVED,

                this::authenticate
        );

        assertNull(readLastUsedAt());
    }


    // ==========================================
    // Credential lifecycle integration
    // ==========================================

    @Test
    void shouldRejectRevokedCredential() {

        credentialService.revokeCredential(
                nodeId,
                "Integration test revocation"
        );

        entityManager.clear();

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,

                this::authenticate
        );

        assertNull(readLastUsedAt());
    }


    @Test
    void shouldRejectOriginalCredentialAfterRotation() {

        credentialService.rotateCredential(nodeId);

        entityManager.clear();

        assertAuthenticationFailure(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,

                this::authenticate
        );

        assertNull(readLastUsedAt());
    }


    @Test
    void shouldAuthenticateReplacementCredential() {

        IssuedNodeCredential replacement =
                credentialService.rotateCredential(nodeId);

        entityManager.clear();

        AuthenticatedNode authenticated =
                authenticationService.authenticate(
                        nodeId,
                        replacement.rawCredential()
                );

        assertEquals(
                nodeId,
                authenticated.nodeId()
        );

        assertEquals(
                replacement.credentialId(),
                authenticated.credentialId()
        );

        assertNotEquals(
                credentialId,
                authenticated.credentialId()
        );

        assertEquals(
                2L,
                credentialRepository.countByNode_Id(nodeId)
        );

        assertEquals(
                1L,
                credentialRepository
                        .countByNode_IdAndRevokedAtIsNotNull(
                                nodeId
                        )
        );
    }


    // ==========================================
    // Credential usage persistence
    // ==========================================

    @Test
    void shouldPersistFirstUsageTimestamp() {

        assertNull(readLastUsedAt());

        Instant before =
                Instant.now()
                        .truncatedTo(ChronoUnit.MICROS);

        authenticate();

        Instant after =
                Instant.now()
                        .truncatedTo(ChronoUnit.MICROS);

        Instant persisted = readLastUsedAt();

        assertNotNull(persisted);

        assertFalse(persisted.isBefore(before));

        assertFalse(persisted.isAfter(after));

        assertEquals(
                persisted,
                persisted.truncatedTo(ChronoUnit.MICROS)
        );
    }


    @Test
    void shouldSkipRepeatedUsageUpdateWithinInterval() {

        authenticate();

        Instant firstUsage = readLastUsedAt();

        assertNotNull(firstUsage);

        authenticate();

        assertEquals(
                firstUsage,
                readLastUsedAt()
        );
    }


    @Test
    void shouldSkipRecentPersistedUsageTimestamp() {

        Instant recentUsage =
                Instant.now()
                        .minusSeconds(10)
                        .truncatedTo(ChronoUnit.MICROS);

        setLastUsedAt(recentUsage);

        authenticate();

        assertEquals(
                recentUsage,
                readLastUsedAt()
        );
    }


    @Test
    void shouldUpdateUsageAfterIntervalElapsed() {

        Instant oldUsage =
                Instant.now()
                        .minusSeconds(61)
                        .truncatedTo(ChronoUnit.MICROS);

        setLastUsedAt(oldUsage);

        authenticate();

        Instant updatedUsage = readLastUsedAt();

        assertNotNull(updatedUsage);

        assertTrue(
                updatedUsage.isAfter(oldUsage)
        );
    }


    @Test
    void shouldNotMoveUsageTimestampBackwards() {

        Instant futureUsage =
                Instant.now()
                        .plusSeconds(120)
                        .truncatedTo(ChronoUnit.MICROS);

        setLastUsedAt(futureUsage);

        authenticate();

        assertEquals(
                futureUsage,
                readLastUsedAt()
        );
    }


    // ==========================================
    // Registration epoch and entity freshness
    // ==========================================

    @Test
    void shouldReturnPersistedRegistrationEpoch() {

        int updated = jdbcTemplate.update(
                """
                UPDATE nodes
                SET registration_epoch = 7,
                    last_heartbeat_sequence = 0,
                    version = version + 1
                WHERE id = ?
                """,
                nodeId
        );

        assertEquals(1, updated);

        entityManager.clear();

        AuthenticatedNode authenticated =
                authenticate();

        assertEquals(
                7L,
                authenticated.registrationEpoch()
        );
    }


    @Test
    void shouldSynchronizeManagedCredentialAfterUsageUpdate() {

        NodeCredential managedCredential =
                credentialRepository.findById(
                        credentialId
                ).orElseThrow();

        assertNull(
                managedCredential.getLastUsedAt()
        );

        authenticate();

        Instant databaseTimestamp =
                readLastUsedAt();

        assertNotNull(databaseTimestamp);

        assertEquals(
                databaseTimestamp,
                managedCredential.getLastUsedAt()
        );

        assertTrue(
                entityManager.contains(
                        managedCredential
                )
        );
    }
}
