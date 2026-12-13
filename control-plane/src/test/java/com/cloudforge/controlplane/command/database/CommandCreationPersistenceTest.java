package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.dto.CommandCreationResult;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.exception.CommandCreationException;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.service.CommandCreationService;
import com.cloudforge.controlplane.command.service.CommandCreationTransaction;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class CommandCreationPersistenceTest {

        @Autowired
        private CommandCreationService creationService;

        @Autowired
        private CommandCreationTransaction creationTransaction;

        @Autowired
        private CommandRepository commands;

        @Autowired
        private NodeRepository nodes;

        @Autowired
        private JdbcTemplate jdbc;

        @Autowired
        private PlatformTransactionManager transactionManager;

        @Autowired
        private ObjectMapper objectMapper;

        @Autowired
        private Clock clock;

        private TransactionTemplate transaction;

        private UUID nodeId;

        private boolean testDatabaseVerified;

        // ========================================================
        // A. Test infrastructure
        // ========================================================

        @BeforeEach
        void setUp() {

                assertEquals(
                                "cloudforge_test",
                                jdbc.queryForObject(
                                                "SELECT current_database()",
                                                String.class));

                testDatabaseVerified = true;

                transaction = new TransactionTemplate(transactionManager);

                transaction.setPropagationBehavior(
                                TransactionDefinition.PROPAGATION_REQUIRES_NEW);

                transaction.setIsolationLevel(
                                TransactionDefinition.ISOLATION_READ_COMMITTED);

                transaction.setTimeout(20);

                nodeId = UUID.randomUUID();

                createNode(nodeId, true);
        }

        private <T> T inTransaction(
                        Supplier<T> operation) {

                return transaction.execute(status -> {

                        jdbc.execute(
                                        "SET LOCAL lock_timeout = '10s'");

                        jdbc.execute(
                                        "SET LOCAL statement_timeout = '15s'");

                        return operation.get();
                });
        }

        private Instant now() {

                return clock.instant()
                                .truncatedTo(ChronoUnit.MICROS);
        }

        // ========================================================
        // B. Node fixture creation
        // ========================================================

        private void createNode(
                        UUID id,
                        boolean ready) {

                inTransaction(() -> {
                        java.sql.Timestamp fixtureTimestamp = java.sql.Timestamp.from(now());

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
                                                            ?, ?, ?
                                                        )
                                                        """,
                                        id,
                                        "command-create-persistence-" + id, fixtureTimestamp,
                                        fixtureTimestamp,
                                        fixtureTimestamp);

                        if (ready) {

                                Node node = nodes.findByIdForUpdate(id)
                                                .orElseThrow();

                                Instant heartbeatAt = now();

                                node.acceptHeartbeat(
                                                node.getRegistrationEpoch(),
                                                1L,
                                                10.0,
                                                1024L,
                                                null,
                                                0,
                                                heartbeatAt);

                                node.markReady(heartbeatAt);

                                nodes.flush();

                                assertEquals(
                                                NodeStatus.READY,
                                                node.getStatus());
                        }

                        return null;
                });
        }

        // ========================================================
        // C. Fixture cleanup
        // ========================================================

        @AfterEach
        void cleanUp() {

                if (!testDatabaseVerified
                                || transaction == null
                                || nodeId == null) {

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
                                        nodeId);

                        jdbc.update(
                                        "DELETE FROM commands WHERE node_id = ?",
                                        nodeId);

                        jdbc.update(
                                        "DELETE FROM nodes WHERE id = ?",
                                        nodeId);

                        return null;
                });
        }

        // ========================================================
        // D. Request and assertion helpers
        // ========================================================

        private CommandCreationRequest defaultRequest() {

                return CommandCreationRequest.withDefaults(
                                nodeId,
                                CommandType.NO_OP,
                                objectMapper.createObjectNode()
                                                .put("message", "Persistence test"),
                                UUID.randomUUID());
        }

        private CommandCreationRequest customRequest(

                        UUID key,

                        JsonNode payload,

                        int priority,

                        int maxAttempts,

                        Duration delay,

                        Duration validity

        ) {

                return new CommandCreationRequest(
                                nodeId,
                                CommandType.NO_OP,
                                payload,
                                1,
                                key,
                                priority,
                                maxAttempts,
                                delay,
                                validity);
        }

        private Command load(UUID key) {

                return inTransaction(
                                () -> commands.findByIdempotencyKey(key)
                                                .orElseThrow());
        }

        private long count(UUID key) {

                return jdbc.queryForObject(
                                """
                                                SELECT COUNT(*)
                                                FROM commands
                                                WHERE idempotency_key = ?
                                                """,
                                Long.class,
                                key);
        }

        private void assertRejected(

                        CommandCreationRequest request,

                        CommandCreationException.Reason reason

        ) {

                CommandCreationException exception = assertThrows(
                                CommandCreationException.class,
                                () -> creationService.create(request));

                assertEquals(
                                reason,
                                exception.getReason());

                assertFalse(
                                TransactionSynchronizationManager
                                                .isActualTransactionActive());
        }

        // ========================================================
        // E. Successful creation and persistence
        // ========================================================

        @Test
        void shouldCreateAndPersistPendingCommand() {

                CommandCreationRequest request = defaultRequest();

                CommandCreationResult result = creationService.create(request);

                Command persisted = load(request.idempotencyKey());

                assertAll(

                                () -> assertTrue(result.newlyCreated()),

                                () -> assertEquals(
                                                result.commandId(),
                                                persisted.getId()),

                                () -> assertEquals(
                                                nodeId,
                                                persisted.getNodeId()),

                                () -> assertEquals(
                                                CommandType.NO_OP,
                                                persisted.getCommandType()),

                                () -> assertEquals(
                                                CommandStatus.PENDING,
                                                persisted.getStatus()),

                                () -> assertEquals(
                                                0,
                                                persisted.getAttemptCount()),

                                () -> assertNull(
                                                persisted.getCompletedAt()),

                                () -> assertEquals(
                                                1L,
                                                count(request.idempotencyKey())));
        }

        @Test
        void shouldPersistDefaultCreationParameters() {

                CommandCreationRequest request = defaultRequest();

                creationService.create(request);

                Command command = load(request.idempotencyKey());

                assertAll(

                                () -> assertEquals(
                                                0,
                                                command.getPriority()),

                                () -> assertEquals(
                                                3,
                                                command.getMaxAttempts()),

                                () -> assertEquals(
                                                1,
                                                command.getPayloadVersion()),

                                () -> assertEquals(
                                                command.getCreatedAt(),
                                                command.getInitialAvailableAt()),

                                () -> assertEquals(
                                                command.getInitialAvailableAt(),
                                                command.getAvailableAt()),

                                () -> assertEquals(
                                                Duration.ofMinutes(5),
                                                Duration.between(
                                                                command.getCreatedAt(),
                                                                command.getExpiresAt())),

                                () -> assertEquals(
                                                command.getCreatedAt(),
                                                command.getUpdatedAt()),

                                () -> assertEquals(
                                                0L,
                                                command.getVersion()));
        }

        @Test
        void shouldPersistCustomCreationParameters() {

                CommandCreationRequest request = customRequest(
                                UUID.randomUUID(),
                                objectMapper.createObjectNode()
                                                .put("message", "Custom"),
                                75,
                                7,
                                Duration.ofSeconds(25),
                                Duration.ofMinutes(15));

                CommandCreationResult result = creationService.create(request);

                Command persisted = load(request.idempotencyKey());

                assertAll(

                                () -> assertEquals(
                                                75,
                                                persisted.getPriority()),

                                () -> assertEquals(
                                                7,
                                                persisted.getMaxAttempts()),

                                () -> assertEquals(
                                                request.payload(),
                                                persisted.getPayload()),

                                () -> assertEquals(
                                                Duration.ofSeconds(25),
                                                Duration.between(
                                                                persisted.getCreatedAt(),
                                                                persisted.getInitialAvailableAt())),

                                () -> assertEquals(
                                                Duration.ofMinutes(15),
                                                Duration.between(
                                                                persisted.getCreatedAt(),
                                                                persisted.getExpiresAt())),

                                () -> assertEquals(
                                                result.availableAt(),
                                                persisted.getAvailableAt()),

                                () -> assertEquals(
                                                result.expiresAt(),
                                                persisted.getExpiresAt()));
        }

        @Test
        void shouldPreserveMicrosecondSchedulingPrecision() {

                Duration delay = Duration.ofSeconds(2)
                                .plusNanos(123000);

                Duration validity = Duration.ofSeconds(60)
                                .plusNanos(456000);

                CommandCreationRequest request = customRequest(
                                UUID.randomUUID(),
                                objectMapper.createObjectNode(),
                                10,
                                3,
                                delay,
                                validity);

                creationService.create(request);

                Command command = load(request.idempotencyKey());

                assertEquals(
                                delay,
                                Duration.between(
                                                command.getCreatedAt(),
                                                command.getInitialAvailableAt()));

                assertEquals(
                                validity,
                                Duration.between(
                                                command.getCreatedAt(),
                                                command.getExpiresAt()));

                assertEquals(
                                0,
                                command.getCreatedAt().getNano() % 1000);

                assertEquals(
                                0,
                                command.getAvailableAt().getNano() % 1000);

                assertEquals(
                                0,
                                command.getExpiresAt().getNano() % 1000);
        }

        @Test
        void shouldPersistEmptyJsonObject() {

                CommandCreationRequest request = CommandCreationRequest.withDefaults(
                                nodeId,
                                CommandType.NO_OP,
                                objectMapper.createObjectNode(),
                                UUID.randomUUID());

                creationService.create(request);

                assertEquals(
                                objectMapper.createObjectNode(),
                                load(request.idempotencyKey())
                                                .getPayload());
        }

        @Test
        void shouldPreserveUnicodePayload() {

                String message = "CloudForge \u0915\u092E\u093E\u0902\u0921 "
                                + "\uD83D\uDE80";

                CommandCreationRequest request = CommandCreationRequest.withDefaults(
                                nodeId,
                                CommandType.NO_OP,
                                objectMapper.createObjectNode()
                                                .put("message", message),
                                UUID.randomUUID());

                creationService.create(request);

                Command command = load(request.idempotencyKey());

                assertEquals(
                                message,
                                command.getPayload()
                                                .get("message")
                                                .asText());
        }

        @Test
        void shouldExposeCommittedCommandToIndependentTransaction() {

                CommandCreationRequest request = defaultRequest();

                CommandCreationResult result = creationService.create(request);

                assertFalse(
                                TransactionSynchronizationManager
                                                .isActualTransactionActive());

                UUID persistedId = inTransaction(
                                () -> commands
                                                .findByIdempotencyKey(
                                                                request.idempotencyKey())
                                                .orElseThrow()
                                                .getId());

                assertEquals(
                                result.commandId(),
                                persistedId);
        }

        // ========================================================
        // F. Idempotency persistence
        // ========================================================

        @Test
        void shouldReplayIdenticalRequestWithoutDuplicateInsertion() {

                CommandCreationRequest request = defaultRequest();

                CommandCreationResult first = creationService.create(request);

                CommandCreationResult second = creationService.create(request);

                assertTrue(first.newlyCreated());

                assertTrue(second.isIdempotentReplay());

                assertEquals(
                                first.commandId(),
                                second.commandId());

                assertEquals(
                                first.createdAt(),
                                second.createdAt());

                assertEquals(
                                1L,
                                count(request.idempotencyKey()));
        }

        @Test
        void shouldNotModifyPersistedCommandDuringReplay() {

                CommandCreationRequest request = defaultRequest();

                creationService.create(request);

                Command before = load(request.idempotencyKey());

                creationService.create(request);

                Command after = load(request.idempotencyKey());

                assertEquals(
                                before.getVersion(),
                                after.getVersion());

                assertEquals(
                                before.getUpdatedAt(),
                                after.getUpdatedAt());

                assertEquals(
                                before.getAvailableAt(),
                                after.getAvailableAt());

                assertEquals(
                                before.getPayload(),
                                after.getPayload());
        }

        @Test
        void shouldRejectIncompatiblePayloadWithoutChangingCommand() {

                CommandCreationRequest original = defaultRequest();

                creationService.create(original);

                CommandCreationRequest incompatible = CommandCreationRequest.withDefaults(
                                nodeId,
                                CommandType.NO_OP,
                                objectMapper.createObjectNode()
                                                .put("message", "Different"),
                                original.idempotencyKey());

                assertRejected(
                                incompatible,
                                CommandCreationException.Reason.IDEMPOTENCY_CONFLICT);

                assertEquals(
                                original.payload(),
                                load(original.idempotencyKey())
                                                .getPayload());

                assertEquals(
                                1L,
                                count(original.idempotencyKey()));
        }

        @Test
        void shouldRejectIncompatibleSchedulingParameters() {

                CommandCreationRequest original = defaultRequest();

                creationService.create(original);

                CommandCreationRequest incompatible = customRequest(
                                original.idempotencyKey(),
                                original.payload(),
                                original.priority(),
                                original.maxAttempts(),
                                Duration.ofSeconds(10),
                                original.validityDuration());

                assertRejected(
                                incompatible,
                                CommandCreationException.Reason.IDEMPOTENCY_CONFLICT);

                assertEquals(
                                1L,
                                count(original.idempotencyKey()));
        }

        // ========================================================
        // G. Node eligibility and replay
        // ========================================================

        @Test
        void shouldRejectRegisteringNodeWithoutPersistingCommand() {

                UUID registeringNode = UUID.randomUUID();

                createNode(registeringNode, false);

                try {

                        CommandCreationRequest request = CommandCreationRequest.withDefaults(
                                        registeringNode,
                                        CommandType.NO_OP,
                                        objectMapper.createObjectNode(),
                                        UUID.randomUUID());

                        assertRejected(
                                        request,
                                        CommandCreationException.Reason.NODE_NOT_ELIGIBLE);

                        assertEquals(
                                        0L,
                                        count(request.idempotencyKey()));

                } finally {

                        inTransaction(() -> {

                                jdbc.update(
                                                "DELETE FROM nodes WHERE id = ?",
                                                registeringNode);

                                return null;
                        });
                }
        }

        @Test
        void shouldRejectReadyNodeWithStaleHeartbeat() {

                // Intentionally construct a stale READY fixture
                // without waiting for the real heartbeat timeout.

                inTransaction(() -> {

                        jdbc.update(
                                        """
                                                        UPDATE nodes
                                                        SET created_at =
                                                                NOW() - INTERVAL '120 seconds',
                                                            updated_at =
                                                                NOW() - INTERVAL '90 seconds',
                                                            status_changed_at =
                                                                NOW() - INTERVAL '100 seconds',
                                                            last_heartbeat_at =
                                                                NOW() - INTERVAL '90 seconds'
                                                        WHERE id = ?
                                                        """,
                                        nodeId);

                        return null;
                });

                CommandCreationRequest request = defaultRequest();

                CommandCreationException exception = assertThrows(
                                CommandCreationException.class,
                                () -> creationService.create(request));

                // The background health monitor may have already
                // transitioned the stale node to a non-READY state.

                assertTrue(
                                exception.getReason() == CommandCreationException.Reason.NODE_HEARTBEAT_STALE

                                                || exception.getReason() == CommandCreationException.Reason.NODE_NOT_ELIGIBLE);

                assertEquals(
                                0L,
                                count(request.idempotencyKey()));
        }

        @Test
        void shouldReplayExistingCommandAfterNodeBecomesUnreachable() {

                CommandCreationRequest request = defaultRequest();

                CommandCreationResult original = creationService.create(request);

                inTransaction(() -> {

                        Node node = nodes.findByIdForUpdate(nodeId)
                                        .orElseThrow();

                        Instant changedAt = now();

                        node.markSuspect(changedAt);

                        node.markUnreachable(changedAt);

                        nodes.flush();

                        return null;
                });

                CommandCreationResult replay = creationService.create(request);

                assertTrue(replay.isIdempotentReplay());

                assertEquals(
                                original.commandId(),
                                replay.commandId());

                CommandCreationRequest newRequest = defaultRequest();

                assertRejected(
                                newRequest,
                                CommandCreationException.Reason.NODE_NOT_ELIGIBLE);

                assertEquals(
                                0L,
                                count(newRequest.idempotencyKey()));
        }

        @Test
        void shouldReplayCancelledCommandWithoutResettingState() {

                CommandCreationRequest request = defaultRequest();

                CommandCreationResult original = creationService.create(request);

                inTransaction(() -> {

                        Command command = commands.findByIdForUpdate(
                                        original.commandId()).orElseThrow();

                        command.cancel(now());

                        commands.flush();

                        return null;
                });

                CommandCreationResult replay = creationService.create(request);

                assertTrue(replay.isIdempotentReplay());

                assertEquals(
                                CommandStatus.CANCELLED,
                                replay.status());

                assertNotNull(replay.completedAt());

                assertEquals(
                                original.commandId(),
                                replay.commandId());

                assertEquals(
                                1L,
                                count(request.idempotencyKey()));
        }

        // ========================================================
        // H. Transaction rollback verification
        // ========================================================

        @Test
        void shouldRollbackFlushedCommandWhenTransactionFails() {

                UUID key = UUID.randomUUID();

                RuntimeException deliberateFailure = new IllegalStateException(
                                "Deliberate rollback test");

                RuntimeException actual = assertThrows(
                                RuntimeException.class,
                                () -> inTransaction(() -> {

                                        Command command = createPendingFixture(key);

                                        jakarta.persistence.EntityManager em = entityManager;

                                        em.persist(command);

                                        em.flush();

                                        assertEquals(
                                                        1L,
                                                        count(key));

                                        throw deliberateFailure;
                                }));

                assertSame(deliberateFailure, actual);

                assertEquals(0L, count(key));

                assertFalse(
                                commands.existsByIdempotencyKey(key));

                assertFalse(
                                TransactionSynchronizationManager
                                                .isActualTransactionActive());
        }

        @Test
        void shouldCreateCommandAfterPreviousInsertionRolledBack() {

                UUID key = UUID.randomUUID();

                transaction.executeWithoutResult(status -> {

                        jdbc.execute(
                                        "SET LOCAL lock_timeout = '10s'");

                        jdbc.execute(
                                        "SET LOCAL statement_timeout = '15s'");

                        Command command = createPendingFixture(key);

                        entityManager.persist(command);

                        entityManager.flush();

                        assertEquals(1L, count(key));

                        status.setRollbackOnly();
                });

                assertEquals(0L, count(key));

                CommandCreationRequest request = CommandCreationRequest.withDefaults(
                                nodeId,
                                CommandType.NO_OP,
                                objectMapper.createObjectNode(),
                                key);

                CommandCreationResult result = creationService.create(request);

                assertTrue(result.newlyCreated());

                assertEquals(1L, count(key));

                assertEquals(
                                result.commandId(),
                                load(key).getId());
        }

        @Test
        void shouldReturnEmptyRecoveryForNonexistentKey() {

                CommandCreationRequest request = defaultRequest();

                assertTrue(
                                creationTransaction
                                                .recoverIdempotencyCollision(request)
                                                .isEmpty());

                assertEquals(
                                0L,
                                count(request.idempotencyKey()));
        }

        @Autowired
        private jakarta.persistence.EntityManager entityManager;

        private Command createPendingFixture(UUID key) {

                Instant createdAt = now();

                return Command.createPending(
                                UUID.randomUUID(),
                                nodeId,
                                CommandType.NO_OP,
                                objectMapper.createObjectNode(),
                                1,
                                key,
                                0,
                                3,
                                createdAt,
                                createdAt.plusSeconds(300),
                                createdAt);
        }
}