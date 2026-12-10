package com.cloudforge.controlplane.command.database;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CommandDatabaseConstraintTest {

        @Autowired
        private JdbcTemplate jdbc;

        private UUID nodeId;

        private UUID commandId;

        private UUID idempotencyKey;

        @BeforeEach
        void setUp() {

                assertEquals(
                                "cloudforge_test",
                                jdbc.queryForObject(
                                                "SELECT current_database()",
                                                String.class));

                nodeId = UUID.randomUUID();

                commandId = UUID.randomUUID();

                idempotencyKey = UUID.randomUUID();

                jdbc.update(
                                """
                                                INSERT INTO nodes (
                                                    id,
                                                    node_name,
                                                    hostname,
                                                    platform,
                                                    architecture,
                                                    agent_version,
                                                    cpu_capacity_millicores,
                                                    memory_capacity_mib,
                                                    status,
                                                    status_changed_at,
                                                    created_at,
                                                    updated_at
                                                )
                                                VALUES (
                                                    ?, ?, 'test-host',
                                                    'Linux', 'x86_64',
                                                    '0.1.0-SNAPSHOT',
                                                    4000, 8192,
                                                    'REGISTERING',
                                                    NOW(), NOW(), NOW()
                                                )
                                                """,
                                nodeId,
                                "test-node-" + nodeId);

                insertCommand(
                                commandId,
                                nodeId,
                                idempotencyKey);
        }

        private void insertCommand(
                        UUID id,
                        UUID targetNode,
                        UUID key) {

                jdbc.update(
                                """
                                                INSERT INTO commands (
                                                    id,
                                                    node_id,
                                                    command_type,
                                                    payload,
                                                    idempotency_key,
                                                    initial_available_at,
                                                    available_at,
                                                    expires_at,
                                                    created_at,
                                                    updated_at
                                                )
                                                VALUES (
                                                    ?, ?, 'NO_OP',
                                                    '{}'::jsonb, ?,
                                                    NOW(),
                                                    NOW(),
                                                    NOW() + INTERVAL '5 minutes',
                                                    NOW(),
                                                    NOW()
                                                )
                                                """,
                                id,
                                targetNode,
                                key);
        }

        private UUID insertAttempt(
                        UUID parentCommand,
                        int attemptNumber,
                        String tokenHash) {

                UUID attemptId = UUID.randomUUID();

                jdbc.update(
                                """
                                                INSERT INTO command_attempts (
                                                    id,
                                                    command_id,
                                                    attempt_number,
                                                    registration_epoch,
                                                    lease_token_hash,
                                                    claimed_at,
                                                    lease_expires_at,
                                                    updated_at
                                                )
                                                VALUES (
                                                    ?, ?, ?, 1, ?,
                                                    NOW(),
                                                    NOW() + INTERVAL '30 seconds',
                                                    NOW()
                                                )
                                                """,
                                attemptId,
                                parentCommand,
                                attemptNumber,
                                tokenHash);

                return attemptId;
        }

        private UUID createActiveAttempt() {

                jdbc.update(
                                """
                                                UPDATE commands
                                                SET status = 'CLAIMED',
                                                    attempt_count = 1
                                                WHERE id = ?
                                                """,
                                commandId);

                return insertAttempt(
                                commandId,
                                1,
                                "a".repeat(64));
        }

        private void assertConstraintViolation(
                        String expectedSqlState,
                        String expectedConstraint,
                        Runnable operation) {

                DataIntegrityViolationException exception = assertThrows(
                                DataIntegrityViolationException.class,
                                operation::run);

                Throwable cause = exception.getMostSpecificCause();

                SQLException sqlException = assertInstanceOf(
                                SQLException.class,
                                cause);

                assertEquals(
                                expectedSqlState,
                                sqlException.getSQLState());

                assertTrue(
                                sqlException.getMessage()
                                                .contains(expectedConstraint),
                                () -> "Expected constraint: "
                                                + expectedConstraint
                                                + "\nActual PostgreSQL error: "
                                                + sqlException.getMessage());
        }

        // ========================================================
        // A. Command identity and ownership constraints
        // ========================================================

        @Test
        void shouldRejectDuplicateIdempotencyKey() {

                assertConstraintViolation(
                                "23505",
                                "uq_commands_idempotency_key",
                                () -> insertCommand(
                                                UUID.randomUUID(),
                                                nodeId,
                                                idempotencyKey));
        }

        @Test
        void shouldRejectUnknownTargetNode() {

                assertConstraintViolation(
                                "23503",
                                "fk_commands_node",
                                () -> insertCommand(
                                                UUID.randomUUID(),
                                                UUID.randomUUID(),
                                                UUID.randomUUID()));
        }

        @Test
        void shouldRestrictDeletionOfReferencedNode() {

                assertConstraintViolation(
                                "23503",
                                "fk_commands_node",
                                () -> jdbc.update(
                                                "DELETE FROM nodes WHERE id = ?",
                                                nodeId));
        }

        // ========================================================
        // B. Command check constraints
        // ========================================================

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                        "command_type = 'UNKNOWN' | ck_commands_type",
                        "payload = '[]'::jsonb | ck_commands_payload",
                        "payload = 'null'::jsonb | ck_commands_payload",
                        "payload_version = 2 | ck_commands_payload_version",
                        "status = 'UNKNOWN' | ck_commands_completion",
                        "priority = -1 | ck_commands_priority",
                        "priority = 101 | ck_commands_priority",
                        "max_attempts = 11 | ck_commands_max_attempts",
                        "attempt_count = -1 | ck_commands_attempt_count",
                        "attempt_count = 3 | ck_commands_pending_attempts",
                        "status = 'CLAIMED' | ck_commands_execution_attempts",
                        "available_at = created_at - INTERVAL '1 second' | ck_commands_availability",
                        "status = 'FAILED' | ck_commands_completion",
                        "completed_at = NOW() | ck_commands_completion",
                        "updated_at = created_at - INTERVAL '1 second' | ck_commands_audit_time",
                        "version = -1 | ck_commands_version"
        })
        void shouldRejectInvalidCommandState(
                        String assignment,
                        String constraint) {

                assertConstraintViolation(
                                "23514",
                                constraint,
                                () -> jdbc.update(
                                                "UPDATE commands SET "
                                                                + assignment
                                                                + " WHERE id = ?",
                                                commandId));
        }

        // ========================================================
        // C. Attempt ownership and uniqueness
        // ========================================================

        @Test
        void shouldRejectAttemptForUnknownCommand() {

                assertConstraintViolation(
                                "23503",
                                "fk_command_attempts_command",
                                () -> insertAttempt(
                                                UUID.randomUUID(),
                                                1,
                                                "b".repeat(64)));
        }

        @Test
        void shouldRejectMultipleActiveAttempts() {

                createActiveAttempt();

                assertConstraintViolation(
                                "23505",
                                "uq_command_attempts_active",
                                () -> insertAttempt(
                                                commandId,
                                                2,
                                                "b".repeat(64)));
        }

        @Test
        void shouldRejectDuplicateAttemptNumber() {

                UUID attemptId = createActiveAttempt();

                markAttemptFailed(attemptId);

                assertConstraintViolation(
                                "23505",
                                "uq_command_attempts_number",
                                () -> insertAttempt(
                                                commandId,
                                                1,
                                                "b".repeat(64)));
        }

        @Test
        void shouldRejectDuplicateLeaseTokenHash() {

                UUID attemptId = createActiveAttempt();

                markAttemptFailed(attemptId);

                assertConstraintViolation(
                                "23505",
                                "uq_command_attempts_lease_token",
                                () -> insertAttempt(
                                                commandId,
                                                2,
                                                "a".repeat(64)));
        }

        @Test
        void shouldRestrictDeletionOfCommandWithAttempts() {

                createActiveAttempt();

                assertConstraintViolation(
                                "23503",
                                "fk_command_attempts_command",
                                () -> jdbc.update(
                                                "DELETE FROM commands WHERE id = ?",
                                                commandId));
        }

        // ========================================================
        // D. Attempt check constraints
        // ========================================================

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                        "attempt_number = 0 | ck_command_attempts_number",
                        "attempt_number = 11 | ck_command_attempts_number",
                        "registration_epoch = 0 | ck_command_attempts_epoch",
                        "lease_token_hash = 'invalid' | ck_command_attempts_token_hash",
                        "status = 'UNKNOWN' | ck_command_attempts_completion",
                        "lease_expires_at = claimed_at | ck_command_attempts_lease_time",
                        "finished_at = NOW() | ck_command_attempts_completion",
                        "error_code = '' | ck_command_attempts_error_code",
                        "result = '{}'::jsonb | ck_command_attempts_outcome",
                        "error_code = 'UNEXPECTED' | ck_command_attempts_outcome",
                        "updated_at = claimed_at - INTERVAL '1 second' | ck_command_attempts_audit_time",
                        "version = -1 | ck_command_attempts_version"
        })
        void shouldRejectInvalidAttemptState(
                        String assignment,
                        String constraint) {

                UUID attemptId = createActiveAttempt();

                assertConstraintViolation(
                                "23514",
                                constraint,
                                () -> jdbc.update(
                                                "UPDATE command_attempts SET "
                                                                + assignment
                                                                + " WHERE id = ?",
                                                attemptId));
        }

        // ========================================================
        // E. Lease deadline enforcement
        // ========================================================

        @Test
        void shouldRejectSuccessfulResultAtLeaseDeadline() {

                UUID attemptId = createActiveAttempt();

                assertConstraintViolation(
                                "23514",
                                "ck_command_attempts_result_time",
                                () -> jdbc.update(
                                                """
                                                                UPDATE command_attempts
                                                                SET status = 'SUCCEEDED',
                                                                    result = '{}'::jsonb,
                                                                    finished_at = lease_expires_at,
                                                                    updated_at = lease_expires_at
                                                                WHERE id = ?
                                                                """,
                                                attemptId));
        }

        @Test
        void shouldRejectPrematureLeaseExpiration() {

                UUID attemptId = createActiveAttempt();

                assertConstraintViolation(
                                "23514",
                                "ck_command_attempts_expired_time",
                                () -> jdbc.update(
                                                """
                                                                UPDATE command_attempts
                                                                SET status = 'LEASE_EXPIRED',
                                                                    finished_at = claimed_at,
                                                                    updated_at = claimed_at
                                                                WHERE id = ?
                                                                """,
                                                attemptId));
        }

        // ========================================================
        // F. Valid historical attempts
        // ========================================================

        private void markAttemptFailed(UUID attemptId) {

                jdbc.update(
                                """
                                                UPDATE command_attempts
                                                SET status = 'FAILED',
                                                    error_code = 'TEST_FAILURE',
                                                    finished_at = claimed_at,
                                                    updated_at = claimed_at
                                                WHERE id = ?
                                                """,
                                attemptId);
        }

        @Test
        void shouldPermitNewAttemptAfterPreviousAttemptEnds() {

                UUID firstAttempt = createActiveAttempt();

                markAttemptFailed(firstAttempt);

                insertAttempt(
                                commandId,
                                2,
                                "b".repeat(64));

                jdbc.update(
                                """
                                                UPDATE commands
                                                SET attempt_count = 2
                                                WHERE id = ?
                                                """,
                                commandId);

                assertEquals(
                                2L,
                                jdbc.queryForObject(
                                                """
                                                                SELECT COUNT(*)
                                                                FROM command_attempts
                                                                WHERE command_id = ?
                                                                """,
                                                Long.class,
                                                commandId));

                assertEquals(
                                1L,
                                jdbc.queryForObject(
                                                """
                                                                SELECT COUNT(*)
                                                                FROM command_attempts
                                                                WHERE command_id = ?
                                                                  AND status = 'CLAIMED'
                                                                """,
                                                Long.class,
                                                commandId));
        }

        @Test
        void shouldRejectNullInitialAvailability() {

                assertConstraintViolation(
                                "23502",
                                "initial_available_at",
                                () -> jdbc.update(
                                                """
                                                                UPDATE commands
                                                                SET initial_available_at = NULL
                                                                WHERE id = ?
                                                                """,
                                                commandId));
        }

        @Test
        void shouldRejectInitialAvailabilityBeforeCreation() {

                assertConstraintViolation(
                                "23514",
                                "ck_commands_initial_availability",
                                () -> jdbc.update(
                                                """
                                                                UPDATE commands
                                                                SET initial_available_at =
                                                                    created_at - INTERVAL '1 second'
                                                                WHERE id = ?
                                                                """,
                                                commandId));
        }

        @Test
        void shouldRejectInitialAvailabilityAtExpiration() {

                assertConstraintViolation(
                                "23514",
                                "ck_commands_initial_availability",
                                () -> jdbc.update(
                                                """
                                                                UPDATE commands
                                                                SET initial_available_at = expires_at
                                                                WHERE id = ?
                                                                """,
                                                commandId));
        }

        @Test
        void shouldRejectCurrentAvailabilityBeforeInitialAvailability() {

                assertConstraintViolation(
                                "23514",
                                "ck_commands_initial_availability",
                                () -> jdbc.update(
                                                """
                                                                UPDATE commands
                                                                SET initial_available_at =
                                                                    available_at + INTERVAL '1 second'
                                                                WHERE id = ?
                                                                """,
                                                commandId));
        }
}