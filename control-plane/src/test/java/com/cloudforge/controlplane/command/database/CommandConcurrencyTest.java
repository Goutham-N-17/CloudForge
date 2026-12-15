package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class CommandConcurrencyTest {

    private static final Instant NOW =
            Instant.parse("2026-12-08T07:00:00.123456Z");

    @Autowired
    private CommandRepository commands;

    @Autowired
    private CommandAttemptRepository attempts;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaction;

    private ExecutorService executor;

    private UUID nodeId;

    // ========================================================
    // A. Test infrastructure
    // ========================================================

    @BeforeEach
    void setUp() {

        assertEquals(
                "cloudforge_test",
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        transaction =
                new TransactionTemplate(transactionManager);

        transaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        transaction.setIsolationLevel(
                TransactionDefinition.ISOLATION_READ_COMMITTED
        );

        transaction.setTimeout(20);

        executor = Executors.newFixedThreadPool(2);

        nodeId = UUID.randomUUID();

        inTransaction(() -> {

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
                    "command-concurrency-" + nodeId
            );

            return null;
        });
    }

    @AfterEach
    void cleanUp() throws InterruptedException {

        if (executor != null) {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30, TimeUnit.SECONDS
                    ),
                    "Test executor did not terminate"
            );
        }

        if (nodeId == null || transaction == null) {
            return;
        }

        inTransaction(() -> {

            jdbc.update(
                    """
                    DELETE FROM command_attempts
                    WHERE command_id IN (
                        SELECT id
                        FROM commands
                        WHERE node_id = ?
                    )
                    """,
                    nodeId
            );

            jdbc.update(
                    "DELETE FROM commands WHERE node_id = ?",
                    nodeId
            );

            jdbc.update(
                    "DELETE FROM nodes WHERE id = ?",
                    nodeId
            );

            return null;
        });
    }

    private <T> T inTransaction(
            Supplier<T> operation
    ) {

        return transaction.execute(status -> {

            jdbc.execute(
                    "SET LOCAL lock_timeout = '10s'"
            );

            jdbc.execute(
                    "SET LOCAL statement_timeout = '15s'"
            );

            return operation.get();
        });
    }

    private void await(CountDownLatch latch) {

        try {

            assertTrue(
                    latch.await(10, TimeUnit.SECONDS),
                    "Timed out waiting for test coordination"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Test coordination interrupted",
                    exception
            );
        }
    }

    private <T> T result(Future<T> future)
            throws Exception {

        return future.get(30, TimeUnit.SECONDS);
    }

    // ========================================================
    // B. Committed test fixtures
    // ========================================================

    private UUID createCommittedCommand(int priority) {

        return inTransaction(() -> {

            Command command = Command.createPending(
                    UUID.randomUUID(),
                    nodeId,
                    CommandType.NO_OP,
                    JsonNodeFactory.instance.objectNode()
                            .put("message", "Concurrency test"),
                    1,
                    UUID.randomUUID(),
                    priority,
                    3,
                    NOW,
                    NOW.plusSeconds(300),
                    NOW
            );

            return commands.saveAndFlush(command)
                    .getId();
        });
    }

    private UUID createCommittedAttempt(UUID commandId) {

        return inTransaction(() -> {

            jdbc.update(
                    """
                    UPDATE commands
                    SET status = 'CLAIMED',
                        attempt_count = 1
                    WHERE id = ?
                    """,
                    commandId
            );

            return insertAttempt(commandId, 1);
        });
    }

    private UUID insertAttempt(
            UUID commandId,
            int attemptNumber
    ) {

        String hash = (
                UUID.randomUUID().toString()
                + UUID.randomUUID().toString()
        ).replace("-", "");

        CommandAttempt attempt =
                CommandAttempt.createClaimed(
                        UUID.randomUUID(),
                        commandId,
                        attemptNumber,
                        1,
                        hash,
                        NOW,
                        NOW.plusSeconds(30)
                );

        return attempts.saveAndFlush(attempt)
                .getId();
    }

    // ========================================================
    // C. Pessimistic locking and SKIP LOCKED
    // ========================================================

    @Test
    void shouldSkipLockedHighestPriorityCommand() {

        UUID highest = createCommittedCommand(100);

        UUID second = createCommittedCommand(50);

        inTransaction(() -> {

            commands.findByIdForUpdate(highest)
                    .orElseThrow();

            // Independent transaction while the first
            // transaction still owns the highest-priority row.

            Optional<UUID> selected =
                    inTransaction(() ->
                            commands
                                    .findNextClaimableCommandIdForUpdate(
                                            nodeId,
                                            NOW,
                                            true
                                    )
                    );

            assertEquals(
                    second,
                    selected.orElseThrow()
            );

            return null;
        });
    }

    @Test
    void shouldReturnEmptyWhenAllCommandsAreLocked() {

        UUID first = createCommittedCommand(100);

        UUID second = createCommittedCommand(50);

        inTransaction(() -> {

            commands.findByIdForUpdate(first)
                    .orElseThrow();

            commands.findByIdForUpdate(second)
                    .orElseThrow();

            Optional<UUID> selected =
                    inTransaction(() ->
                            commands
                                    .findNextClaimableCommandIdForUpdate(
                                            nodeId,
                                            NOW,
                                            true
                                    )
                    );

            assertTrue(selected.isEmpty());

            return null;
        });
    }

    @Test
    void shouldSelectCommandAfterLockIsReleased() {

        UUID commandId = createCommittedCommand(100);

        inTransaction(() -> {

            commands.findByIdForUpdate(commandId)
                    .orElseThrow();

            assertTrue(
                    inTransaction(() ->
                            commands
                                    .findNextClaimableCommandIdForUpdate(
                                            nodeId,
                                            NOW,
                                            true
                                    )
                    ).isEmpty()
            );

            return null;
        });

        // The previous transaction has committed,
        // releasing its database row lock.

        UUID selected = inTransaction(() ->
                commands
                        .findNextClaimableCommandIdForUpdate(
                                nodeId,
                                NOW,
                                true
                        )
                        .orElseThrow()
        );

        assertEquals(commandId, selected);
    }

    // ========================================================
    // D. Concurrent active attempt insertion
    // ========================================================

    private boolean tryInsertActiveAttempt(
            UUID commandId,
            int attemptNumber
    ) {

        try {

            inTransaction(() -> {

                insertAttempt(
                        commandId,
                        attemptNumber
                );

                return null;
            });

            return true;

        } catch (DataIntegrityViolationException exception) {

            Throwable cause =
                    exception.getMostSpecificCause();

            SQLException sqlException =
                    assertInstanceOf(
                            SQLException.class,
                            cause
                    );

            assertEquals(
                    "23505",
                    sqlException.getSQLState()
            );

            assertTrue(
                    sqlException.getMessage()
                            .contains(
                                    "uq_command_attempts_active"
                            )
            );

            return false;
        }
    }

    @Test
    void shouldPermitOnlyOneConcurrentActiveAttempt()
            throws Exception {

        UUID commandId = createCommittedCommand(100);

        // Prepare a parent record for testing the index
        // independently of future claiming services.

        inTransaction(() -> {

            jdbc.update(
                    """
                    UPDATE commands
                    SET status = 'CLAIMED',
                        attempt_count = 2
                    WHERE id = ?
                    """,
                    commandId
            );

            return null;
        });

        CountDownLatch ready =
                new CountDownLatch(2);

        CountDownLatch start =
                new CountDownLatch(1);

        Future<Boolean> first = executor.submit(() -> {

            ready.countDown();

            await(start);

            return tryInsertActiveAttempt(
                    commandId, 1
            );
        });

        Future<Boolean> second = executor.submit(() -> {

            ready.countDown();

            await(start);

            return tryInsertActiveAttempt(
                    commandId, 2
            );
        });

        try {

            await(ready);

        } finally {

            start.countDown();
        }

        boolean firstResult = result(first);

        boolean secondResult = result(second);

        assertTrue(
                firstResult ^ secondResult,
                "Exactly one attempt insertion must succeed"
        );

        assertEquals(
                1L,
                inTransaction(() ->
                        attempts.countByCommandId(commandId)
                ).longValue()
        );

        assertEquals(
                1L,
                inTransaction(() ->
                        attempts.countByCommandIdAndStatus(
                                commandId,
                                CommandAttemptStatus.CLAIMED
                        )
                ).longValue()
        );
    }

    // ========================================================
    // E. Optimistic locking
    // ========================================================

    private void assertOptimisticLockFailure(
            Throwable exception
    ) {

        Throwable current = exception;

        while (current != null) {

            if (current instanceof OptimisticLockException
                    || current instanceof
                    OptimisticLockingFailureException) {

                return;
            }

            current = current.getCause();
        }

        fail(
                "Expected optimistic locking failure",
                exception
        );
    }

    @Test
    void shouldRejectStaleCommandUpdate() {

        UUID commandId = createCommittedCommand(100);

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> inTransaction(() -> {

                    Command stale = commands
                            .findById(commandId)
                            .orElseThrow();

                    assertEquals(0, stale.getVersion());

                    inTransaction(() -> {

                        Command fresh = commands
                                .findById(commandId)
                                .orElseThrow();

                        ReflectionTestUtils.setField(
                                fresh,
                                "updatedAt",
                                NOW.plusSeconds(1)
                        );

                        entityManager.flush();

                        assertEquals(
                                1,
                                fresh.getVersion()
                        );

                        return null;
                    });

                    // The outer persistence context still
                    // contains version zero.

                    ReflectionTestUtils.setField(
                            stale,
                            "updatedAt",
                            NOW.plusSeconds(2)
                    );

                    entityManager.flush();

                    return null;
                })
        );

        assertOptimisticLockFailure(exception);

        inTransaction(() -> {

            Command saved = commands
                    .findById(commandId)
                    .orElseThrow();

            assertEquals(1, saved.getVersion());

            assertEquals(
                    NOW.plusSeconds(1),
                    saved.getUpdatedAt()
            );

            return null;
        });
    }

    @Test
    void shouldRejectStaleAttemptUpdate() {

        UUID commandId = createCommittedCommand(100);

        UUID attemptId =
                createCommittedAttempt(commandId);

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> inTransaction(() -> {

                    CommandAttempt stale = attempts
                            .findById(attemptId)
                            .orElseThrow();

                    assertEquals(0, stale.getVersion());

                    inTransaction(() -> {

                        CommandAttempt fresh = attempts
                                .findById(attemptId)
                                .orElseThrow();

                        ReflectionTestUtils.setField(
                                fresh,
                                "updatedAt",
                                NOW.plusSeconds(1)
                        );

                        entityManager.flush();

                        assertEquals(
                                1,
                                fresh.getVersion()
                        );

                        return null;
                    });

                    ReflectionTestUtils.setField(
                            stale,
                            "updatedAt",
                            NOW.plusSeconds(2)
                    );

                    entityManager.flush();

                    return null;
                })
        );

        assertOptimisticLockFailure(exception);

        inTransaction(() -> {

            CommandAttempt saved = attempts
                    .findById(attemptId)
                    .orElseThrow();

            assertEquals(1, saved.getVersion());

            assertEquals(
                    NOW.plusSeconds(1),
                    saved.getUpdatedAt()
            );

            return null;
        });
    }

    // ========================================================
    // F. JSONB execution result persistence
    // ========================================================

    @Test
    void shouldPersistAndReloadExecutionResult() {

        UUID commandId = createCommittedCommand(100);

        UUID attemptId =
                createCommittedAttempt(commandId);

        inTransaction(() -> {

            CommandAttempt attempt = attempts
                    .findById(attemptId)
                    .orElseThrow();

            ReflectionTestUtils.setField(
                    attempt,
                    "status",
                    CommandAttemptStatus.SUCCEEDED
            );

            ReflectionTestUtils.setField(
                    attempt,
                    "result",
                    JsonNodeFactory.instance.objectNode()
                            .put("acknowledged", true)
            );

            ReflectionTestUtils.setField(
                    attempt,
                    "finishedAt",
                    NOW.plusSeconds(1)
            );

            ReflectionTestUtils.setField(
                    attempt,
                    "updatedAt",
                    NOW.plusSeconds(1)
            );

            entityManager.flush();

            jdbc.update(
                    """
                    UPDATE commands
                    SET status = 'SUCCEEDED',
                        completed_at = available_at
                            + INTERVAL '1 second',
                        updated_at = available_at
                            + INTERVAL '1 second',
                        version = version + 1
                    WHERE id = ?
                    """,
                    commandId
            );

            return null;
        });

        inTransaction(() -> {

            CommandAttempt loaded = attempts
                    .findById(attemptId)
                    .orElseThrow();

            assertEquals(
                    CommandAttemptStatus.SUCCEEDED,
                    loaded.getStatus()
            );

            assertEquals(
                    NOW.plusSeconds(1),
                    loaded.getFinishedAt()
            );

            assertNotNull(loaded.getResult());

            assertTrue(
                    loaded.getResult()
                            .get("acknowledged")
                            .asBoolean()
            );

            String resultType = jdbc.queryForObject(
                    """
                    SELECT pg_typeof(result)::text
                    FROM command_attempts
                    WHERE id = ?
                    """,
                    String.class,
                    attemptId
            );

            assertEquals("jsonb", resultType);

            assertTrue(
                    attempts.findActiveAttempt(commandId)
                            .isEmpty()
            );

            assertEquals(1, loaded.getVersion());

            return null;
        });
    }
}