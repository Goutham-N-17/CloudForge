package com.cloudforge.controlplane.command.repository;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CommandPersistenceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-08T07:00:00.123456Z");

    @Autowired
    private CommandRepository commands;

    @Autowired
    private CommandAttemptRepository attempts;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID nodeId;

    @BeforeEach
    void setUp() {

        assertEquals(
                "cloudforge_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        nodeId = UUID.randomUUID();

        jdbcTemplate.update(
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
                    ?, ?, ?, 'Linux', 'x86_64',
                    '0.1.0-SNAPSHOT', 4000, 8192,
                    'REGISTERING', NOW(), NOW(), NOW()
                )
                """,
                nodeId,
                "test-node-" + nodeId,
                "test-host"
        );
    }

    private Command createCommand(
            int priority,
            Instant createdAt,
            Instant availableAt,
            Instant expiresAt
    ) {

        JsonNode payload =
                JsonNodeFactory.instance.objectNode()
                        .put("message", "CloudForge test");

        Command command = Command.createPending(
                UUID.randomUUID(),
                nodeId,
                CommandType.NO_OP,
                payload,
                1,
                UUID.randomUUID(),
                priority,
                3,
                availableAt,
                expiresAt,
                createdAt
        );

        return commands.saveAndFlush(command);
    }

    private Command createCommand() {

        return createCommand(
                0,
                NOW,
                NOW,
                NOW.plusSeconds(300)
        );
    }

    private CommandAttempt createAttempt(
            Command command,
            Instant claimedAt,
            Instant expiresAt
    ) {

        String hash = (
                UUID.randomUUID().toString()
                + UUID.randomUUID().toString()
        ).replace("-", "");

        CommandAttempt attempt =
                CommandAttempt.createClaimed(
                        UUID.randomUUID(),
                        command.getId(),
                        1,
                        1,
                        hash,
                        claimedAt,
                        expiresAt
                );

        return attempts.saveAndFlush(attempt);
    }

    private void flushAndClear() {

        entityManager.flush();
        entityManager.clear();
    }

    // ========================================================
    // A. Entity discovery
    // ========================================================

    @Test
    void shouldDiscoverBothCommandEntities() {

        assertNotNull(
                entityManager.getMetamodel()
                        .entity(Command.class)
        );

        assertNotNull(
                entityManager.getMetamodel()
                        .entity(CommandAttempt.class)
        );
    }

    // ========================================================
    // B. Command persistence
    // ========================================================

    @Test
    void shouldPersistAndReloadCommand() {

        Command original = createCommand();

        flushAndClear();

        Command loaded = commands
                .findById(original.getId())
                .orElseThrow();

        assertEquals(original.getId(), loaded.getId());
        assertEquals(nodeId, loaded.getNodeId());

        assertEquals(
                CommandType.NO_OP,
                loaded.getCommandType()
        );

        assertEquals(
                CommandStatus.PENDING,
                loaded.getStatus()
        );

        assertEquals(0, loaded.getAttemptCount());
        assertEquals(3, loaded.getMaxAttempts());
        assertEquals(1, loaded.getPayloadVersion());
        assertEquals(0, loaded.getPriority());
        assertEquals(0, loaded.getVersion());

        assertNull(loaded.getCompletedAt());

        assertEquals(
                original.getIdempotencyKey(),
                loaded.getIdempotencyKey()
        );
    }

    @Test
    void shouldPersistPayloadAsJsonb() {

        Command command = createCommand();

        flushAndClear();

        String type = jdbcTemplate.queryForObject(
                """
                SELECT pg_typeof(payload)::text
                FROM commands
                WHERE id = ?
                """,
                String.class,
                command.getId()
        );

        assertEquals("jsonb", type);

        Command loaded = commands
                .findById(command.getId())
                .orElseThrow();

        assertEquals(
                "CloudForge test",
                loaded.getPayload()
                        .get("message")
                        .asText()
        );
    }

    @Test
    void shouldPreserveTimestampPrecision() {

        Command command = createCommand();

        flushAndClear();

        Command loaded = commands
                .findById(command.getId())
                .orElseThrow();

        assertEquals(NOW, loaded.getCreatedAt());
        assertEquals(NOW, loaded.getUpdatedAt());
        assertEquals(NOW, loaded.getAvailableAt());

        assertEquals(
                NOW.plusSeconds(300),
                loaded.getExpiresAt()
        );
    }

    @Test
    void shouldFindCommandByIdempotencyKey() {

        Command command = createCommand();

        flushAndClear();

        assertTrue(
                commands.existsByIdempotencyKey(
                        command.getIdempotencyKey()
                )
        );

        Command loaded = commands
                .findByIdempotencyKey(
                        command.getIdempotencyKey()
                )
                .orElseThrow();

        assertEquals(
                command.getId(),
                loaded.getId()
        );
    }

    @Test
    void shouldReturnEmptyForUnknownIdempotencyKey() {

        UUID unknown = UUID.randomUUID();

        assertFalse(
                commands.existsByIdempotencyKey(unknown)
        );

        assertTrue(
                commands.findByIdempotencyKey(unknown)
                        .isEmpty()
        );
    }

    @Test
    void shouldRetrieveNodeCommandHistory() {

        createCommand();
        createCommand();

        flushAndClear();

        var history = commands.findAllByNodeId(
                nodeId,
                PageRequest.of(0, 10)
        );

        assertEquals(2, history.getTotalElements());
    }

    @Test
    void shouldFilterCommandsByStatus() {

        createCommand();
        createCommand();

        flushAndClear();

        var pending =
                commands.findAllByNodeIdAndStatus(
                        nodeId,
                        CommandStatus.PENDING,
                        PageRequest.of(0, 10)
                );

        assertEquals(2, pending.getTotalElements());

        assertEquals(
                2,
                commands.countByNodeIdAndStatus(
                        nodeId,
                        CommandStatus.PENDING
                )
        );

        assertEquals(
                0,
                commands.countByNodeIdAndStatus(
                        nodeId,
                        CommandStatus.SUCCEEDED
                )
        );
    }

    @Test
    void shouldLockCommandById() {

        Command command = createCommand();

        flushAndClear();

        Command locked = commands
                .findByIdForUpdate(command.getId())
                .orElseThrow();

        assertEquals(command.getId(), locked.getId());
    }

    // ========================================================
    // C. Command selection
    // ========================================================

    @Test
    void shouldSelectHighestPriorityCommand() {

        createCommand(
                10, NOW, NOW,
                NOW.plusSeconds(300)
        );

        Command highest = createCommand(
                100, NOW, NOW,
                NOW.plusSeconds(300)
        );

        createCommand(
                50, NOW, NOW,
                NOW.plusSeconds(300)
        );

        flushAndClear();

        UUID selected = commands
                .findNextClaimableCommandIdForUpdate(
                        nodeId,
                        NOW,
                        true
                )
                .orElseThrow();

        assertEquals(highest.getId(), selected);
    }

    @Test
    void shouldSelectOldestCommandAtEqualPriority() {

        Command oldest = createCommand(
                50,
                NOW.minusSeconds(10),
                NOW.minusSeconds(10),
                NOW.plusSeconds(300)
        );

        createCommand(
                50, NOW, NOW,
                NOW.plusSeconds(300)
        );

        flushAndClear();

        assertEquals(
                oldest.getId(),
                commands
                        .findNextClaimableCommandIdForUpdate(
                                nodeId,
                                NOW,
                                true
                        )
                        .orElseThrow()
        );
    }

    @Test
    void shouldExcludeFutureCommands() {

        createCommand(
                100,
                NOW,
                NOW.plusSeconds(20),
                NOW.plusSeconds(300)
        );

        flushAndClear();

        assertTrue(
                commands
                        .findNextClaimableCommandIdForUpdate(
                                nodeId,
                                NOW,
                                true
                        )
                        .isEmpty()
        );
    }

    @Test
    void shouldExcludeExpiredCommands() {

        createCommand(
                100,
                NOW.minusSeconds(60),
                NOW.minusSeconds(60),
                NOW
        );

        flushAndClear();

        assertTrue(
                commands
                        .findNextClaimableCommandIdForUpdate(
                                nodeId,
                                NOW,
                                true
                        )
                        .isEmpty()
        );
    }

    @Test
    void shouldExcludeCommandsForAnotherNode() {

        createCommand();

        flushAndClear();

        assertTrue(
                commands
                        .findNextClaimableCommandIdForUpdate(
                                UUID.randomUUID(),
                                NOW,
                                true
                        )
                        .isEmpty()
        );
    }

    @Test
    void shouldIdentifyExpiredPendingCommands() {

        Command expired = createCommand(
                0,
                NOW.minusSeconds(60),
                NOW.minusSeconds(60),
                NOW
        );

        Command valid = createCommand();

        flushAndClear();

        List<UUID> candidates =
                commands.findExpiredCommandCandidateIds(
                        CommandStatus.PENDING,
                        NOW,
                        PageRequest.of(0, 100)
                );

        assertTrue(candidates.contains(expired.getId()));

        assertFalse(candidates.contains(valid.getId()));
    }

    // ========================================================
    // D. Attempt persistence
    // ========================================================

    @Test
    void shouldPersistAndReloadAttempt() {

        Command command = createCommand();

        CommandAttempt original = createAttempt(
                command,
                NOW,
                NOW.plusSeconds(30)
        );

        flushAndClear();

        CommandAttempt loaded = attempts
                .findById(original.getId())
                .orElseThrow();

        assertEquals(
                command.getId(),
                loaded.getCommandId()
        );

        assertEquals(1, loaded.getAttemptNumber());
        assertEquals(1, loaded.getRegistrationEpoch());

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                loaded.getStatus()
        );

        assertEquals(
                original.getLeaseTokenHash(),
                loaded.getLeaseTokenHash()
        );

        assertEquals(NOW, loaded.getClaimedAt());

        assertEquals(
                NOW.plusSeconds(30),
                loaded.getLeaseExpiresAt()
        );

        assertEquals(NOW, loaded.getUpdatedAt());
        assertEquals(0, loaded.getVersion());

        assertNull(loaded.getFinishedAt());
        assertNull(loaded.getResult());
        assertNull(loaded.getErrorCode());
        assertNull(loaded.getErrorMessage());
    }

    @Test
    void shouldFindAttemptByOwnership() {

        Command command = createCommand();

        CommandAttempt attempt = createAttempt(
                command, NOW, NOW.plusSeconds(30)
        );

        flushAndClear();

        assertTrue(
                attempts.findByIdAndCommandId(
                        attempt.getId(),
                        command.getId()
                ).isPresent()
        );

        assertTrue(
                attempts.findByIdAndCommandId(
                        attempt.getId(),
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void shouldFindAttemptByNumber() {

        Command command = createCommand();

        CommandAttempt attempt = createAttempt(
                command, NOW, NOW.plusSeconds(30)
        );

        flushAndClear();

        assertEquals(
                attempt.getId(),
                attempts
                        .findByCommandIdAndAttemptNumber(
                                command.getId(), 1
                        )
                        .orElseThrow()
                        .getId()
        );
    }

    @Test
    void shouldRetrieveAttemptHistory() {

        Command command = createCommand();

        CommandAttempt attempt = createAttempt(
                command, NOW, NOW.plusSeconds(30)
        );

        flushAndClear();

        var history = attempts
                .findAllByCommandIdOrderByAttemptNumberAsc(
                        command.getId()
                );

        assertEquals(1, history.size());

        assertEquals(
                attempt.getId(),
                history.getFirst().getId()
        );

        assertEquals(
                attempt.getId(),
                attempts
                        .findFirstByCommandIdOrderByAttemptNumberDesc(
                                command.getId()
                        )
                        .orElseThrow()
                        .getId()
        );

        assertEquals(
                1,
                attempts.countByCommandId(command.getId())
        );
    }

    @Test
    void shouldFindActiveAttempt() {

        Command command = createCommand();

        CommandAttempt attempt = createAttempt(
                command, NOW, NOW.plusSeconds(30)
        );

        flushAndClear();

        assertEquals(
                attempt.getId(),
                attempts.findActiveAttempt(command.getId())
                        .orElseThrow()
                        .getId()
        );

        assertTrue(
                attempts.existsByCommandIdAndStatus(
                        command.getId(),
                        CommandAttemptStatus.CLAIMED
                )
        );

        assertEquals(
                1,
                attempts.countByCommandIdAndStatus(
                        command.getId(),
                        CommandAttemptStatus.CLAIMED
                )
        );
    }

    @Test
    void shouldLockAttemptById() {

        Command command = createCommand();

        CommandAttempt attempt = createAttempt(
                command, NOW, NOW.plusSeconds(30)
        );

        flushAndClear();

        commands.findByIdForUpdate(command.getId())
                .orElseThrow();

        assertEquals(
                attempt.getId(),
                attempts.findByIdForUpdate(attempt.getId())
                        .orElseThrow()
                        .getId()
        );
    }

    @Test
    void shouldLockAttemptByOwnership() {

        Command command = createCommand();

        CommandAttempt attempt = createAttempt(
                command, NOW, NOW.plusSeconds(30)
        );

        flushAndClear();

        commands.findByIdForUpdate(command.getId())
                .orElseThrow();

        assertTrue(
                attempts.findByIdAndCommandIdForUpdate(
                        attempt.getId(),
                        command.getId()
                ).isPresent()
        );

        assertTrue(
                attempts.findByIdAndCommandIdForUpdate(
                        attempt.getId(),
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void shouldLockActiveAttempt() {

        Command command = createCommand();

        CommandAttempt attempt = createAttempt(
                command, NOW, NOW.plusSeconds(30)
        );

        flushAndClear();

        commands.findByIdForUpdate(command.getId())
                .orElseThrow();

        assertEquals(
                attempt.getId(),
                attempts
                        .findActiveAttemptForUpdate(
                                command.getId()
                        )
                        .orElseThrow()
                        .getId()
        );
    }

    @Test
    void shouldIdentifyExpiredLeaseAtExactDeadline() {

        Command command = createCommand();

        CommandAttempt attempt = createAttempt(
                command,
                NOW,
                NOW.plusSeconds(30)
        );

        flushAndClear();

        List<UUID> beforeExpiry =
                attempts.findExpiredLeaseCandidateIds(
                        CommandAttemptStatus.CLAIMED,
                        NOW.plusSeconds(29),
                        PageRequest.of(0, 100)
                );

        assertFalse(
                beforeExpiry.contains(attempt.getId())
        );

        List<UUID> atExpiry =
                attempts.findExpiredLeaseCandidateIds(
                        CommandAttemptStatus.CLAIMED,
                        NOW.plusSeconds(30),
                        PageRequest.of(0, 100)
                );

        assertTrue(
                atExpiry.contains(attempt.getId())
        );
    }
}