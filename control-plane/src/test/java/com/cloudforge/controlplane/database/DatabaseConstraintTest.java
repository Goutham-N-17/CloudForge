package com.cloudforge.controlplane.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class DatabaseConstraintTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private static final Instant TEST_TIME =
            Instant.parse("2026-11-28T10:00:00Z");

    private static final String UNIQUE_VIOLATION = "23505";

    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private static final String CHECK_VIOLATION = "23514";

    // ========================================================
    // A. Database isolation
    // ========================================================

    @BeforeEach
    void verifyTestDatabase() {

        assertThat(
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        ).isEqualTo("cloudforge_test");
    }

    // ========================================================
    // B. Test data helpers
    // ========================================================

    private OffsetDateTime timestamp(Instant instant) {

        return instant.atOffset(ZoneOffset.UTC);
    }

    private String createHash() {

        return UUID.randomUUID()
                .toString()
                .replace("-", "")
                + UUID.randomUUID()
                .toString()
                .replace("-", "");
    }

    private UUID insertNode() {

        return insertNode(
                "constraint-node-" + UUID.randomUUID()
        );
    }

    private UUID insertNode(String nodeName) {

        UUID nodeId = UUID.randomUUID();

        jdbcTemplate.update(
                """
                INSERT INTO public.nodes (
                    id,
                    node_name,
                    hostname,
                    platform,
                    architecture,
                    agent_version,
                    cpu_capacity_millicores,
                    memory_capacity_mib,
                    disk_capacity_mib,
                    status,
                    status_changed_at,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
                )
                """,
                nodeId,
                nodeName,
                "test-host",
                "linux",
                "amd64",
                "0.1.0",
                4000,
                8192L,
                102400L,
                "REGISTERING",
                timestamp(TEST_TIME),
                timestamp(TEST_TIME),
                timestamp(TEST_TIME)
        );

        return nodeId;
    }

    private void insertMetric(
            UUID nodeId,
            long sequence,
            double cpuUsage,
            long memoryUsed
    ) {

        jdbcTemplate.update(
                """
                INSERT INTO public.node_metrics (
                    node_id,
                    registration_epoch,
                    heartbeat_sequence,
                    cpu_usage_percent,
                    memory_used_mib,
                    memory_capacity_mib,
                    disk_free_mib,
                    disk_capacity_mib,
                    running_workloads,
                    cpu_capacity_millicores,
                    sampled_at,
                    created_at
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                nodeId,
                1L,
                sequence,
                cpuUsage,
                memoryUsed,
                8192L,
                51200L,
                102400L,
                1,
                4000,
                timestamp(TEST_TIME),
                timestamp(TEST_TIME.plusSeconds(1))
        );
    }

    private UUID insertToken(String hash) {

        UUID tokenId = UUID.randomUUID();

        jdbcTemplate.update(
                """
                INSERT INTO public.enrollment_tokens (
                    id,
                    token_hash,
                    description,
                    created_at,
                    expires_at
                )
                VALUES (?, ?, ?, ?, ?)
                """,
                tokenId,
                hash,
                "Constraint test token",
                timestamp(TEST_TIME),
                timestamp(TEST_TIME.plusSeconds(900))
        );

        return tokenId;
    }

    private UUID insertCredential(
            UUID nodeId,
            String hash
    ) {

        UUID credentialId = UUID.randomUUID();

        jdbcTemplate.update(
                """
                INSERT INTO public.node_credentials (
                    id,
                    node_id,
                    credential_hash,
                    created_at
                )
                VALUES (?, ?, ?, ?)
                """,
                credentialId,
                nodeId,
                hash,
                timestamp(TEST_TIME)
        );

        return credentialId;
    }

    // ========================================================
    // C. Constraint exception verification
    // ========================================================

    private void assertConstraintViolation(
            String expectedSqlState,
            String expectedConstraint,
            Runnable operation
    ) {

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        operation::run
                );

        Throwable cause = exception.getMostSpecificCause();

        assertThat(cause)
                .isInstanceOf(SQLException.class);

        SQLException sqlException =
                (SQLException) cause;

        assertThat(sqlException.getSQLState())
                .isEqualTo(expectedSqlState);

        assertThat(sqlException.getMessage())
                .contains(expectedConstraint);
    }

    // ========================================================
    // D. Node identity constraints
    // ========================================================

    @Test
    void shouldRejectDuplicateNodeName() {

        String nodeName =
                "duplicate-" + UUID.randomUUID();

        insertNode(nodeName);

        assertConstraintViolation(
                UNIQUE_VIOLATION,
                "uq_nodes_node_name",
                () -> insertNode(nodeName)
        );
    }

    @Test
    void shouldRejectBlankNodeName() {

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_nodes_identity",
                () -> insertNode("   ")
        );
    }

    // ========================================================
    // E. Node capacity and utilization constraints
    // ========================================================

    @Test
    void shouldRejectInvalidCpuCapacity() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_nodes_capacity",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.nodes
                        SET cpu_capacity_millicores = 0
                        WHERE id = ?
                        """,
                        nodeId
                )
        );
    }

    @Test
    void shouldRejectInvalidMemoryCapacity() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_nodes_capacity",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.nodes
                        SET memory_capacity_mib = -1
                        WHERE id = ?
                        """,
                        nodeId
                )
        );
    }

    @Test
    void shouldRejectInvalidDiskCapacity() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_nodes_capacity",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.nodes
                        SET disk_capacity_mib = 0
                        WHERE id = ?
                        """,
                        nodeId
                )
        );
    }

    @Test
    void shouldRejectInvalidCpuUtilization() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_nodes_utilization",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.nodes
                        SET cpu_usage_percent = 101
                        WHERE id = ?
                        """,
                        nodeId
                )
        );
    }

    // ========================================================
    // F. Node lifecycle constraints
    // ========================================================

    @Test
    void shouldRejectUnknownNodeStatus() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_nodes_status",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.nodes
                        SET status = 'INVALID'
                        WHERE id = ?
                        """,
                        nodeId
                )
        );
    }

    @Test
    void shouldRejectInvalidRegistrationEpoch() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_nodes_epoch",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.nodes
                        SET registration_epoch = 0
                        WHERE id = ?
                        """,
                        nodeId
                )
        );
    }

    @Test
    void shouldRejectNegativeHeartbeatSequence() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_nodes_sequence",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.nodes
                        SET last_heartbeat_sequence = -1
                        WHERE id = ?
                        """,
                        nodeId
                )
        );
    }

    @Test
    void shouldRejectRemovedNodeWithoutTimestamp() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_nodes_removal",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.nodes
                        SET status = 'REMOVED'
                        WHERE id = ?
                        """,
                        nodeId
                )
        );
    }

    // ========================================================
    // G. Historical metric constraints
    // ========================================================

    @Test
    void shouldRejectDuplicateHeartbeatSample() {

        UUID nodeId = insertNode();

        insertMetric(nodeId, 1L, 40.0, 4096L);

        assertConstraintViolation(
                UNIQUE_VIOLATION,
                "uq_node_metrics_heartbeat",
                () -> insertMetric(
                        nodeId,
                        1L,
                        50.0,
                        4096L
                )
        );
    }

    @Test
    void shouldRejectMetricForUnknownNode() {

        assertConstraintViolation(
                FOREIGN_KEY_VIOLATION,
                "fk_node_metrics_node",
                () -> insertMetric(
                        UUID.randomUUID(),
                        1L,
                        40.0,
                        4096L
                )
        );
    }

    @Test
    void shouldRejectInvalidMetricCpuUsage() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_node_metrics_cpu",
                () -> insertMetric(
                        nodeId,
                        1L,
                        150.0,
                        4096L
                )
        );
    }

    @Test
    void shouldRejectInvalidMetricMemoryUsage() {

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_node_metrics_memory",
                () -> insertMetric(
                        nodeId,
                        1L,
                        40.0,
                        9000L
                )
        );
    }

    // ========================================================
    // H. Enrollment token constraints
    // ========================================================

    @Test
    void shouldRejectDuplicateEnrollmentTokenHash() {

        String hash = createHash();

        insertToken(hash);

        assertConstraintViolation(
                UNIQUE_VIOLATION,
                "uq_enrollment_tokens_hash",
                () -> insertToken(hash)
        );
    }

    @Test
    void shouldRejectInvalidEnrollmentTokenHash() {

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_enrollment_tokens_hash",
                () -> insertToken("invalid-hash")
        );
    }

    @Test
    void shouldRejectInvalidEnrollmentExpiration() {

        UUID tokenId = insertToken(createHash());

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_enrollment_tokens_expiry",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.enrollment_tokens
                        SET expires_at = created_at
                        WHERE id = ?
                        """,
                        tokenId
                )
        );
    }

    @Test
    void shouldRejectIncompleteTokenConsumption() {

        UUID tokenId = insertToken(createHash());

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_enrollment_tokens_consumption",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.enrollment_tokens
                        SET consumed_at = ?
                        WHERE id = ?
                        """,
                        timestamp(TEST_TIME.plusSeconds(60)),
                        tokenId
                )
        );
    }

    @Test
    void shouldRejectConsumedAndRevokedToken() {

        UUID tokenId = insertToken(createHash());

        UUID nodeId = insertNode();

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_enrollment_tokens_terminal_state",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.enrollment_tokens
                        SET consumed_at = ?,
                            consumed_by_node_id = ?,
                            revoked_at = ?
                        WHERE id = ?
                        """,
                        timestamp(TEST_TIME.plusSeconds(60)),
                        nodeId,
                        timestamp(TEST_TIME.plusSeconds(120)),
                        tokenId
                )
        );
    }

    // ========================================================
    // I. Node credential constraints
    // ========================================================

    @Test
    void shouldRejectDuplicateCredentialHash() {

        UUID firstNode = insertNode();
        UUID secondNode = insertNode();

        String hash = createHash();

        insertCredential(firstNode, hash);

        assertConstraintViolation(
                UNIQUE_VIOLATION,
                "uq_node_credentials_hash",
                () -> insertCredential(
                        secondNode,
                        hash
                )
        );
    }

    @Test
    void shouldRejectMultipleActiveCredentials() {

        UUID nodeId = insertNode();

        insertCredential(nodeId, createHash());

        assertConstraintViolation(
                UNIQUE_VIOLATION,
                "uq_node_credentials_active_node",
                () -> insertCredential(
                        nodeId,
                        createHash()
                )
        );
    }

    @Test
    void shouldRejectRevocationWithoutReason() {

        UUID nodeId = insertNode();

        UUID credentialId = insertCredential(
                nodeId,
                createHash()
        );

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_node_credentials_revocation_reason",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.node_credentials
                        SET revoked_at = ?
                        WHERE id = ?
                        """,
                        timestamp(TEST_TIME.plusSeconds(60)),
                        credentialId
                )
        );
    }

    @Test
    void shouldRejectUsageBeforeCredentialCreation() {

        UUID nodeId = insertNode();

        UUID credentialId = insertCredential(
                nodeId,
                createHash()
        );

        assertConstraintViolation(
                CHECK_VIOLATION,
                "ck_node_credentials_last_used",
                () -> jdbcTemplate.update(
                        """
                        UPDATE public.node_credentials
                        SET last_used_at = ?
                        WHERE id = ?
                        """,
                        timestamp(TEST_TIME.minusSeconds(1)),
                        credentialId
                )
        );
    }

    // ========================================================
    // J. Referential integrity
    // ========================================================

    @Test
    void shouldRejectPhysicalDeletionOfReferencedNode() {

        UUID nodeId = insertNode();

        insertMetric(
                nodeId,
                1L,
                40.0,
                4096L
        );

        assertConstraintViolation(
                FOREIGN_KEY_VIOLATION,
                "fk_node_metrics_node",
                () -> jdbcTemplate.update(
                        """
                        DELETE FROM public.nodes
                        WHERE id = ?
                        """,
                        nodeId
                )
        );
    }
}