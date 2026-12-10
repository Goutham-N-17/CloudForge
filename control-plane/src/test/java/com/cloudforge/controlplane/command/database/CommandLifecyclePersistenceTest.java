package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class CommandLifecyclePersistenceTest {

        private static final ObjectMapper MAPPER = new ObjectMapper();

        private static final Instant NOW = Instant.parse("2026-12-08T09:00:00.123456Z");

        private static final Instant DEADLINE = NOW.plusSeconds(300);

        private static final Duration LEASE = Duration.ofSeconds(30);

        private static final Duration RETRY_DELAY = Duration.ofSeconds(5);

        @Autowired
        private JdbcTemplate jdbc;

        @Autowired
        private PlatformTransactionManager transactionManager;

        @Autowired
        private CommandRepository commands;

        @Autowired
        private CommandAttemptRepository attempts;

        @PersistenceContext
        private EntityManager entityManager;

        private final CommandLifecycleCoordinator coordinator = new CommandLifecycleCoordinator();

        private TransactionTemplate transaction;

        private UUID nodeId;

        // ========================================================
        // A. Isolated transactional fixtures
        // ========================================================

        @BeforeEach
        void setUp() {

                assertEquals(
                                "cloudforge_test",
                                jdbc.queryForObject(
                                                "SELECT current_database()",
                                                String.class));

                transaction = new TransactionTemplate(transactionManager);

                transaction.setPropagationBehavior(
                                TransactionDefinition.PROPAGATION_REQUIRES_NEW);

                transaction.setIsolationLevel(
                                TransactionDefinition.ISOLATION_READ_COMMITTED);

                transaction.setTimeout(20);

                nodeId = UUID.randomUUID();

                transaction.executeWithoutResult(status -> {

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
                                        "command-lifecycle-" + nodeId);
                });
        }

        @AfterEach
        void cleanUp() {

                if (transaction == null || nodeId == null) {
                        return;
                }

                transaction.executeWithoutResult(status -> {

                        jdbc.update(
                                        """
                                                        DELETE FROM command_attempts
                                                        WHERE command_id IN (
                                                            SELECT id
                                                            FROM commands
                                                            WHERE node_id = ?
                                                        )
                                                        """,
                                        nodeId);

                        jdbc.update(
                                        """
                                                        DELETE FROM commands
                                                        WHERE node_id = ?
                                                        """,
                                        nodeId);

                        jdbc.update(
                                        """
                                                        DELETE FROM nodes
                                                        WHERE id = ?
                                                        """,
                                        nodeId);
                });
        }

        private UUID createCommand(int maxAttempts) {

                UUID id = UUID.randomUUID();

                transaction.executeWithoutResult(status -> {

                        Command command = Command.createPending(
                                        id,
                                        nodeId,
                                        CommandType.NO_OP,
                                        MAPPER.createObjectNode()
                                                        .put("message", "Persistence test"),
                                        1,
                                        UUID.randomUUID(),
                                        0,
                                        maxAttempts,
                                        NOW,
                                        DEADLINE,
                                        NOW);

                        entityManager.persist(command);

                        entityManager.flush();
                });

                return id;
        }

        private UUID claimCommand(
                        UUID commandId,
                        Instant now) {

                return transaction.execute(status -> {

                        Command command = lockedCommand(commandId);

                        CommandAttempt attempt = allocateAttempt(command, now);

                        entityManager.flush();

                        return attempt.getId();
                });
        }

        private CommandAttempt allocateAttempt(
                        Command command,
                        Instant now) {

                CommandAttempt attempt = coordinator.claim(
                                command,
                                UUID.randomUUID(),
                                1L,
                                randomHash(),
                                LEASE,
                                now);

                entityManager.persist(attempt);

                return attempt;
        }

        private Command lockedCommand(UUID commandId) {

                return commands.findByIdForUpdate(commandId)
                                .orElseThrow();
        }

        private CommandAttempt lockedAttempt(
                        UUID attemptId,
                        UUID commandId) {

                return attempts.findByIdAndCommandIdForUpdate(
                                attemptId,
                                commandId).orElseThrow();
        }

        private Command readCommand(UUID commandId) {

                return transaction.execute(status -> commands.findById(commandId)
                                .orElseThrow());
        }

        private CommandAttempt readAttempt(UUID attemptId) {

                return transaction.execute(status -> attempts.findById(attemptId)
                                .orElseThrow());
        }

        private List<CommandAttempt> readHistory(
                        UUID commandId) {

                return transaction.execute(status -> attempts.findAllByCommandIdOrderByAttemptNumberAsc(
                                commandId));
        }

        private long activeAttemptCount(UUID commandId) {

                return transaction.execute(status -> attempts.countByCommandIdAndStatus(
                                commandId,
                                CommandAttemptStatus.CLAIMED));
        }

        private static String randomHash() {

                return UUID.randomUUID()
                                .toString()
                                .replace("-", "")
                                + UUID.randomUUID()
                                                .toString()
                                                .replace("-", "");
        }

        private JsonNode successResult() {

                return MAPPER.createObjectNode()
                                .put("acknowledged", true);
        }

        private void failAttempt(
                        UUID commandId,
                        UUID attemptId,
                        boolean safeToRetry,
                        Instant now) {

                transaction.executeWithoutResult(status -> {

                        Command command = lockedCommand(commandId);

                        CommandAttempt attempt = lockedAttempt(attemptId, commandId);

                        coordinator.fail(
                                        command,
                                        attempt,
                                        "EXECUTION_FAILED",
                                        "Execution failed",
                                        null,
                                        safeToRetry,
                                        RETRY_DELAY,
                                        now);

                        entityManager.flush();
                });
        }

        // ========================================================
        // B. Claim persistence
        // ========================================================

        @Test
        void shouldPersistClaimAndExecutionAttemptTogether() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(commandId, NOW);

                Command command = readCommand(commandId);

                CommandAttempt attempt = readAttempt(attemptId);

                assertEquals(
                                CommandStatus.CLAIMED,
                                command.getStatus());

                assertEquals(
                                CommandAttemptStatus.CLAIMED,
                                attempt.getStatus());

                assertEquals(1, command.getAttemptCount());

                assertEquals(1, attempt.getAttemptNumber());

                assertEquals(
                                commandId,
                                attempt.getCommandId());

                assertEquals(
                                NOW.plusSeconds(30),
                                attempt.getLeaseExpiresAt());

                assertEquals(1L, command.getVersion());

                assertEquals(0L, attempt.getVersion());

                assertEquals(1L, activeAttemptCount(commandId));
        }

        @Test
        void shouldPersistLeaseCappedAtCommandDeadline() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(
                                commandId,
                                DEADLINE.minusSeconds(5));

                CommandAttempt attempt = readAttempt(attemptId);

                assertEquals(
                                DEADLINE,
                                attempt.getLeaseExpiresAt());
        }

        // ========================================================
        // C. Successful completion
        // ========================================================

        @Test
        void shouldPersistSuccessfulCompletionOfBothEntities() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(commandId, NOW);

                Instant completedAt = NOW.plusSeconds(5);

                transaction.executeWithoutResult(status -> {

                        Command command = lockedCommand(commandId);

                        CommandAttempt attempt = lockedAttempt(attemptId, commandId);

                        coordinator.succeed(
                                        command,
                                        attempt,
                                        successResult(),
                                        completedAt);

                        entityManager.flush();
                });

                Command command = readCommand(commandId);

                CommandAttempt attempt = readAttempt(attemptId);

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                command.getStatus());

                assertEquals(
                                CommandAttemptStatus.SUCCEEDED,
                                attempt.getStatus());

                assertEquals(
                                completedAt,
                                command.getCompletedAt());

                assertEquals(
                                completedAt,
                                attempt.getFinishedAt());

                assertEquals(
                                successResult(),
                                attempt.getResult());

                assertEquals(2L, command.getVersion());

                assertEquals(1L, attempt.getVersion());

                assertEquals(0L, activeAttemptCount(commandId));
        }

        // ========================================================
        // D. Failure and retry persistence
        // ========================================================

        @Test
        void shouldPersistDefinitiveTerminalFailure() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(commandId, NOW);

                failAttempt(
                                commandId,
                                attemptId,
                                false,
                                NOW.plusSeconds(5));

                Command command = readCommand(commandId);

                CommandAttempt attempt = readAttempt(attemptId);

                assertEquals(
                                CommandStatus.FAILED,
                                command.getStatus());

                assertEquals(
                                CommandAttemptStatus.FAILED,
                                attempt.getStatus());

                assertEquals(
                                "EXECUTION_FAILED",
                                attempt.getErrorCode());

                assertEquals(
                                "Execution failed",
                                attempt.getErrorMessage());

                assertEquals(0L, activeAttemptCount(commandId));
        }

        @Test
        void shouldPersistRetryAndPreserveAttemptHistory() {

                UUID commandId = createCommand(3);

                UUID firstId = claimCommand(commandId, NOW);

                failAttempt(
                                commandId,
                                firstId,
                                true,
                                NOW.plusSeconds(5));

                Command pending = readCommand(commandId);

                assertEquals(
                                CommandStatus.PENDING,
                                pending.getStatus());

                assertEquals(
                                NOW.plusSeconds(10),
                                pending.getAvailableAt());

                assertEquals(1, pending.getAttemptCount());

                assertEquals(0L, activeAttemptCount(commandId));

                UUID secondId = claimCommand(
                                commandId,
                                NOW.plusSeconds(10));

                List<CommandAttempt> history = readHistory(commandId);

                assertEquals(2, history.size());

                assertEquals(firstId, history.get(0).getId());

                assertEquals(secondId, history.get(1).getId());

                assertEquals(
                                CommandAttemptStatus.FAILED,
                                history.get(0).getStatus());

                assertEquals(
                                CommandAttemptStatus.CLAIMED,
                                history.get(1).getStatus());

                assertEquals(2, history.get(1).getAttemptNumber());

                assertEquals(
                                2,
                                readCommand(commandId).getAttemptCount());

                assertEquals(1L, activeAttemptCount(commandId));
        }

        @Test
        void shouldPersistTerminalFailureWhenBudgetExhausted() {

                UUID commandId = createCommand(1);

                UUID attemptId = claimCommand(commandId, NOW);

                failAttempt(
                                commandId,
                                attemptId,
                                true,
                                NOW.plusSeconds(5));

                Command command = readCommand(commandId);

                assertEquals(
                                CommandStatus.FAILED,
                                command.getStatus());

                assertFalse(command.hasRemainingAttempts());

                assertEquals(
                                CommandAttemptStatus.FAILED,
                                readAttempt(attemptId).getStatus());

                assertEquals(0L, activeAttemptCount(commandId));
        }

        // ========================================================
        // E. Expiration and reconciliation
        // ========================================================

        @Test
        void shouldPersistLeaseExpiryAndReconciliation() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(commandId, NOW);

                transaction.executeWithoutResult(status -> {

                        Command command = lockedCommand(commandId);

                        CommandAttempt attempt = lockedAttempt(attemptId, commandId);

                        coordinator.expireLease(
                                        command,
                                        attempt,
                                        NOW.plusSeconds(30));

                        entityManager.flush();
                });

                Command command = readCommand(commandId);

                CommandAttempt attempt = readAttempt(attemptId);

                assertEquals(
                                CommandStatus.RECONCILING,
                                command.getStatus());

                assertEquals(
                                CommandAttemptStatus.LEASE_EXPIRED,
                                attempt.getStatus());

                assertNull(command.getCompletedAt());

                assertEquals(
                                NOW.plusSeconds(30),
                                attempt.getFinishedAt());

                assertEquals(
                                "LEASE_EXPIRED",
                                attempt.getErrorCode());

                assertEquals(0L, activeAttemptCount(commandId));
        }

        @Test
        void shouldPersistPendingCommandCancellation() {

                UUID commandId = createCommand(3);

                transaction.executeWithoutResult(status -> {

                        coordinator.cancelPending(
                                        lockedCommand(commandId),
                                        NOW.plusSeconds(5));

                        entityManager.flush();
                });

                Command command = readCommand(commandId);

                assertEquals(
                                CommandStatus.CANCELLED,
                                command.getStatus());

                assertEquals(
                                NOW.plusSeconds(5),
                                command.getCompletedAt());

                assertTrue(readHistory(commandId).isEmpty());
        }

        @Test
        void shouldPersistPendingCommandExpiration() {

                UUID commandId = createCommand(3);

                transaction.executeWithoutResult(status -> {

                        coordinator.expirePending(
                                        lockedCommand(commandId),
                                        DEADLINE);

                        entityManager.flush();
                });

                Command command = readCommand(commandId);

                assertEquals(
                                CommandStatus.EXPIRED,
                                command.getStatus());

                assertEquals(
                                DEADLINE,
                                command.getCompletedAt());

                assertTrue(readHistory(commandId).isEmpty());
        }

        // ========================================================
        // F. Transaction rollback verification
        // ========================================================

        @Test
        void shouldRollbackClaimAndAttemptInsertionTogether() {

                UUID commandId = createCommand(3);

                UUID attemptId = transaction.execute(status -> {

                        Command command = lockedCommand(commandId);

                        CommandAttempt attempt = allocateAttempt(command, NOW);

                        // Execute SQL before requesting rollback.

                        entityManager.flush();

                        assertEquals(
                                        CommandStatus.CLAIMED,
                                        command.getStatus());

                        assertEquals(
                                        1L,
                                        attempts.countByCommandId(commandId));

                        status.setRollbackOnly();

                        return attempt.getId();
                });

                Command command = readCommand(commandId);

                assertEquals(
                                CommandStatus.PENDING,
                                command.getStatus());

                assertEquals(0, command.getAttemptCount());

                assertEquals(0L, command.getVersion());

                assertFalse(
                                attempts.existsById(attemptId));

                assertTrue(readHistory(commandId).isEmpty());
        }

        @Test
        void shouldRollbackSuccessfulCompletionOfBothEntities() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(commandId, NOW);

                transaction.executeWithoutResult(status -> {

                        Command command = lockedCommand(commandId);

                        CommandAttempt attempt = lockedAttempt(attemptId, commandId);

                        coordinator.succeed(
                                        command,
                                        attempt,
                                        successResult(),
                                        NOW.plusSeconds(5));

                        entityManager.flush();

                        assertEquals(
                                        CommandStatus.SUCCEEDED,
                                        command.getStatus());

                        assertEquals(
                                        CommandAttemptStatus.SUCCEEDED,
                                        attempt.getStatus());

                        status.setRollbackOnly();
                });

                Command command = readCommand(commandId);

                CommandAttempt attempt = readAttempt(attemptId);

                assertEquals(
                                CommandStatus.CLAIMED,
                                command.getStatus());

                assertEquals(
                                CommandAttemptStatus.CLAIMED,
                                attempt.getStatus());

                assertNull(command.getCompletedAt());

                assertNull(attempt.getFinishedAt());

                assertNull(attempt.getResult());

                assertEquals(1L, command.getVersion());

                assertEquals(0L, attempt.getVersion());

                assertEquals(1L, activeAttemptCount(commandId));
        }

        @Test
        void shouldRollbackRetrySchedulingAndAttemptFailure() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(commandId, NOW);

                transaction.executeWithoutResult(status -> {

                        Command command = lockedCommand(commandId);

                        CommandAttempt attempt = lockedAttempt(attemptId, commandId);

                        coordinator.fail(
                                        command,
                                        attempt,
                                        "EXECUTION_FAILED",
                                        null,
                                        null,
                                        true,
                                        RETRY_DELAY,
                                        NOW.plusSeconds(5));

                        entityManager.flush();

                        assertEquals(
                                        CommandStatus.PENDING,
                                        command.getStatus());

                        assertEquals(
                                        CommandAttemptStatus.FAILED,
                                        attempt.getStatus());

                        status.setRollbackOnly();
                });

                Command command = readCommand(commandId);

                CommandAttempt attempt = readAttempt(attemptId);

                assertEquals(
                                CommandStatus.CLAIMED,
                                command.getStatus());

                assertEquals(
                                CommandAttemptStatus.CLAIMED,
                                attempt.getStatus());

                assertEquals(NOW, command.getAvailableAt());

                assertNull(attempt.getErrorCode());

                assertNull(attempt.getFinishedAt());

                assertEquals(1L, activeAttemptCount(commandId));
        }

        // ========================================================
        // G. Rejected transition persistence
        // ========================================================

        @Test
        void shouldNotPersistRejectedLateResult() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(commandId, NOW);

                transaction.executeWithoutResult(status -> {

                        Command command = lockedCommand(commandId);

                        CommandAttempt attempt = lockedAttempt(attemptId, commandId);

                        assertThrows(
                                        IllegalStateException.class,
                                        () -> coordinator.succeed(
                                                        command,
                                                        attempt,
                                                        successResult(),
                                                        NOW.plusSeconds(30)));

                        // Intentionally commit after rejection to
                        // detect unintended dirty entity mutations.

                        entityManager.flush();
                });

                Command command = readCommand(commandId);

                CommandAttempt attempt = readAttempt(attemptId);

                assertEquals(
                                CommandStatus.CLAIMED,
                                command.getStatus());

                assertEquals(
                                CommandAttemptStatus.CLAIMED,
                                attempt.getStatus());

                assertEquals(1L, command.getVersion());

                assertEquals(0L, attempt.getVersion());

                assertNull(attempt.getResult());

                assertNull(command.getCompletedAt());
        }

        @Test
        void shouldNotPersistRejectedInvalidFailure() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(commandId, NOW);

                transaction.executeWithoutResult(status -> {

                        Command command = lockedCommand(commandId);

                        CommandAttempt attempt = lockedAttempt(attemptId, commandId);

                        assertThrows(
                                        IllegalArgumentException.class,
                                        () -> coordinator.fail(
                                                        command,
                                                        attempt,
                                                        "",
                                                        null,
                                                        null,
                                                        true,
                                                        RETRY_DELAY,
                                                        NOW.plusSeconds(5)));

                        entityManager.flush();
                });

                Command command = readCommand(commandId);

                CommandAttempt attempt = readAttempt(attemptId);

                assertEquals(
                                CommandStatus.CLAIMED,
                                command.getStatus());

                assertEquals(
                                CommandAttemptStatus.CLAIMED,
                                attempt.getStatus());

                assertEquals(1L, command.getVersion());

                assertEquals(0L, attempt.getVersion());

                assertNull(attempt.getErrorCode());

                assertEquals(1L, activeAttemptCount(commandId));
        }

        @Test
        void shouldPersistOriginalAvailabilityAcrossRetries() {

                UUID commandId = createCommand(3);

                UUID attemptId = claimCommand(
                                commandId,
                                NOW);

                failAttempt(
                                commandId,
                                attemptId,
                                true,
                                NOW.plusSeconds(5));

                Command command = readCommand(commandId);

                assertEquals(
                                NOW,
                                command.getInitialAvailableAt());

                assertEquals(
                                NOW.plusSeconds(10),
                                command.getAvailableAt());

                assertEquals(
                                Duration.ZERO,
                                Duration.between(
                                                command.getCreatedAt(),
                                                command.getInitialAvailableAt()));

                assertEquals(
                                CommandStatus.PENDING,
                                command.getStatus());

                assertEquals(
                                CommandAttemptStatus.FAILED,
                                readAttempt(attemptId).getStatus());
        }

}