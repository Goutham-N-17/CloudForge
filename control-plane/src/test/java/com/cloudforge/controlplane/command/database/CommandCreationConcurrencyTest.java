package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.dto.CommandCreationResult;
import com.cloudforge.controlplane.command.exception.CommandCreationException;
import com.cloudforge.controlplane.command.exception.CommandIdempotencyViolationClassifier;
import com.cloudforge.controlplane.command.service.CommandCreationService;
import com.cloudforge.controlplane.command.service.CommandNodeEligibilityPolicy;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Verifies actual concurrent command creation against
 * PostgreSQL using independent Spring transactions.
 */
@SpringBootTest
@ActiveProfiles("test")
class CommandCreationConcurrencyTest {

        @Autowired
        private CommandCreationService creationService;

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

        @MockitoSpyBean
        private CommandNodeEligibilityPolicy eligibilityPolicy;

        @MockitoSpyBean
        private CommandIdempotencyViolationClassifier violationClassifier;

        private TransactionTemplate transaction;

        private ExecutorService executor;

        private UUID nodeA;

        private UUID nodeB;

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

                executor = Executors.newFixedThreadPool(2);

                nodeA = UUID.randomUUID();

                nodeB = UUID.randomUUID();

                createReadyNode(nodeA);

                createReadyNode(nodeB);

                clearInvocations(
                                eligibilityPolicy,
                                violationClassifier);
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

        // ========================================================
        // B. Committed READY node fixtures
        // ========================================================

        private void createReadyNode(UUID nodeId) {

                inTransaction(() -> {
                        java.sql.Timestamp fixtureTimestamp = java.sql.Timestamp.from(
                                        clock.instant()
                                                        .truncatedTo(
                                                                        java.time.temporal.ChronoUnit.MICROS));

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
                                        nodeId,
                                        "command-create-concurrency-" + nodeId,
                                        fixtureTimestamp,
                                        fixtureTimestamp,
                                        fixtureTimestamp);

                        Node node = nodes.findByIdForUpdate(nodeId)
                                        .orElseThrow();

                        Instant now = clock.instant()
                                        .truncatedTo(ChronoUnit.MICROS);

                        node.acceptHeartbeat(
                                        node.getRegistrationEpoch(),
                                        1L,
                                        10.0,
                                        1024L,
                                        null,
                                        0,
                                        now);

                        node.markReady(now);

                        nodes.flush();

                        assertEquals(
                                        NodeStatus.READY,
                                        node.getStatus());

                        assertNotNull(
                                        node.getLastHeartbeatAt());

                        return null;
                });
        }

        // ========================================================
        // C. Fixture cleanup
        // ========================================================

        @AfterEach
        void cleanUp() throws InterruptedException {

                if (executor != null) {

                        executor.shutdownNow();

                        assertTrue(
                                        executor.awaitTermination(
                                                        30,
                                                        TimeUnit.SECONDS),
                                        "Concurrent creation executor did not terminate");
                }

                if (!testDatabaseVerified
                                || transaction == null) {

                        return;
                }

                if (nodeA != null) {
                        cleanNode(nodeA);
                }

                if (nodeB != null) {
                        cleanNode(nodeB);
                }
        }

        private void cleanNode(UUID nodeId) {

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
        // D. Request and concurrency helpers
        // ========================================================

        private CommandCreationRequest request(
                        UUID nodeId,
                        UUID key,
                        String message) {

                return CommandCreationRequest.withDefaults(
                                nodeId,
                                CommandType.NO_OP,
                                objectMapper.createObjectNode()
                                                .put("message", message),
                                key);
        }

        private void await(CountDownLatch latch) {

                try {

                        assertTrue(
                                        latch.await(10, TimeUnit.SECONDS),
                                        "Timed out waiting for start signal");

                } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                        throw new IllegalStateException(
                                        "Test coordination interrupted",
                                        exception);
                }
        }

        private void await(CyclicBarrier barrier) {

                try {

                        barrier.await(
                                        10,
                                        TimeUnit.SECONDS);

                } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                        throw new IllegalStateException(
                                        "Barrier coordination interrupted",
                                        exception);

                } catch (
                                BrokenBarrierException
                                | TimeoutException exception) {

                        throw new IllegalStateException(
                                        "Both transactions did not reach insertion",
                                        exception);
                }
        }

        private long countCommands(UUID key) {

                Long count = jdbc.queryForObject(
                                """
                                                SELECT COUNT(*)
                                                FROM commands
                                                WHERE idempotency_key = ?
                                                """,
                                Long.class,
                                key);

                return count == null ? 0L : count;
        }

        // ========================================================
        // E. Concurrent call outcome
        // ========================================================

        private record CreationOutcome(

                        CommandCreationResult result,

                        CommandCreationException.Reason rejection

        ) {

                boolean succeeded() {
                        return result != null;
                }

                boolean created() {
                        return result != null
                                        && result.newlyCreated();
                }

                boolean replayed() {
                        return result != null
                                        && result.isIdempotentReplay();
                }

                boolean conflicted() {
                        return rejection == CommandCreationException.Reason.IDEMPOTENCY_CONFLICT;
                }
        }

        private CreationOutcome executeCreation(
                        CommandCreationRequest request) {

                try {

                        return new CreationOutcome(
                                        creationService.create(request),
                                        null);

                } catch (CommandCreationException exception) {

                        return new CreationOutcome(
                                        null,
                                        exception.getReason());

                } finally {

                        assertFalse(
                                        TransactionSynchronizationManager
                                                        .isActualTransactionActive(),
                                        "Creation transaction leaked");
                }
        }

        private List<CreationOutcome> runConcurrently(

                        CommandCreationRequest first,

                        CommandCreationRequest second

        ) throws Exception {

                CountDownLatch ready = new CountDownLatch(2);

                CountDownLatch start = new CountDownLatch(1);

                Future<CreationOutcome> firstFuture = executor.submit(() -> {

                        ready.countDown();

                        await(start);

                        return executeCreation(first);
                });

                Future<CreationOutcome> secondFuture = executor.submit(() -> {

                        ready.countDown();

                        await(start);

                        return executeCreation(second);
                });

                try {

                        await(ready);

                        start.countDown();

                        return List.of(
                                        firstFuture.get(
                                                        30,
                                                        TimeUnit.SECONDS),
                                        secondFuture.get(
                                                        30,
                                                        TimeUnit.SECONDS));

                } finally {

                        start.countDown();

                        if (!firstFuture.isDone()) {
                                firstFuture.cancel(true);
                        }

                        if (!secondFuture.isDone()) {
                                secondFuture.cancel(true);
                        }
                }
        }

        private CreationOutcome winner(
                        List<CreationOutcome> outcomes) {

                return outcomes.stream()
                                .filter(CreationOutcome::created)
                                .findFirst()
                                .orElseThrow();
        }

        // ========================================================
        // F. Deterministic cross-node collision coordination
        // ========================================================

        private void forceCrossNodeCollision() {

                CyclicBarrier insertionBarrier = new CyclicBarrier(2);

                doAnswer(invocation -> {

                        // Preserve the real eligibility validation.

                        invocation.callRealMethod();

                        Node node = invocation.getArgument(0);

                        if (node.getId().equals(nodeA)
                                        || node.getId().equals(nodeB)) {

                                assertTrue(
                                                TransactionSynchronizationManager
                                                                .isActualTransactionActive());

                                // Bound the database operations
                                // inside the actual creation transaction.

                                jdbc.execute(
                                                "SET LOCAL lock_timeout = '10s'");

                                jdbc.execute(
                                                "SET LOCAL statement_timeout = '15s'");

                                // Both transactions have completed their
                                // idempotency lookups and hold different
                                // target-node locks.

                                await(insertionBarrier);
                        }

                        return null;

                }).when(eligibilityPolicy)
                                .validate(
                                                any(Node.class),
                                                eq(CommandType.NO_OP),
                                                any(Instant.class));
        }

        // ========================================================
        // G. Concurrent creation tests
        // ========================================================

        @Test
        void shouldCreateOnlyOneCommandForIdenticalRequests()
                        throws Exception {

                UUID key = UUID.randomUUID();

                CommandCreationRequest request = request(nodeA, key, "Identical request");

                List<CreationOutcome> outcomes = runConcurrently(request, request);

                assertEquals(
                                2L,
                                outcomes.stream()
                                                .filter(CreationOutcome::succeeded)
                                                .count());

                assertEquals(
                                1L,
                                outcomes.stream()
                                                .filter(CreationOutcome::created)
                                                .count());

                assertEquals(
                                1L,
                                outcomes.stream()
                                                .filter(CreationOutcome::replayed)
                                                .count());

                assertEquals(
                                outcomes.get(0).result().commandId(),
                                outcomes.get(1).result().commandId());

                assertEquals(1L, countCommands(key));

                verifyNoInteractions(violationClassifier);
        }

        @Test
        void shouldRejectIncompatibleConcurrentRequestsForSameNode()
                        throws Exception {

                UUID key = UUID.randomUUID();

                CommandCreationRequest first = request(nodeA, key, "First message");

                CommandCreationRequest second = request(nodeA, key, "Second message");

                List<CreationOutcome> outcomes = runConcurrently(first, second);

                assertEquals(
                                1L,
                                outcomes.stream()
                                                .filter(CreationOutcome::created)
                                                .count());

                assertEquals(
                                1L,
                                outcomes.stream()
                                                .filter(CreationOutcome::conflicted)
                                                .count());

                assertEquals(1L, countCommands(key));
        }

        @Test
        void shouldRecoverActualCrossNodeUniqueConstraintCollision()
                        throws Exception {

                UUID key = UUID.randomUUID();

                CommandCreationRequest first = request(nodeA, key, "Same message");

                CommandCreationRequest second = request(nodeB, key, "Same message");

                forceCrossNodeCollision();

                List<CreationOutcome> outcomes = runConcurrently(first, second);

                assertEquals(
                                1L,
                                outcomes.stream()
                                                .filter(CreationOutcome::created)
                                                .count());

                assertEquals(
                                1L,
                                outcomes.stream()
                                                .filter(CreationOutcome::conflicted)
                                                .count());

                assertEquals(1L, countCommands(key));

                // Prove the actual exception-classification
                // path was invoked.

                verify(violationClassifier, times(1))
                                .isIdempotencyViolation(
                                                any(RuntimeException.class));

                CommandCreationResult successful = winner(outcomes).result();

                UUID persistedId = jdbc.queryForObject(
                                """
                                                SELECT id
                                                FROM commands
                                                WHERE idempotency_key = ?
                                                """,
                                UUID.class,
                                key);

                assertEquals(
                                successful.commandId(),
                                persistedId);
        }

        @Test
        void shouldCreateBothCommandsWhenKeysAreDifferent()
                        throws Exception {

                UUID firstKey = UUID.randomUUID();

                UUID secondKey = UUID.randomUUID();

                CommandCreationRequest first = request(nodeA, firstKey, "First command");

                CommandCreationRequest second = request(nodeB, secondKey, "Second command");

                forceCrossNodeCollision();

                List<CreationOutcome> outcomes = runConcurrently(first, second);

                assertTrue(
                                outcomes.stream()
                                                .allMatch(CreationOutcome::created));

                assertNotEquals(
                                outcomes.get(0).result().commandId(),
                                outcomes.get(1).result().commandId());

                assertEquals(1L, countCommands(firstKey));

                assertEquals(1L, countCommands(secondKey));

                verifyNoInteractions(violationClassifier);
        }

        @Test
        void shouldReplayWinningCommandAfterCrossNodeCollision()
                        throws Exception {

                UUID key = UUID.randomUUID();

                CommandCreationRequest first = request(nodeA, key, "Replay test");

                CommandCreationRequest second = request(nodeB, key, "Replay test");

                forceCrossNodeCollision();

                List<CreationOutcome> outcomes = runConcurrently(first, second);

                CommandCreationResult successful = winner(outcomes).result();

                assertEquals(
                                1L,
                                outcomes.stream()
                                                .filter(CreationOutcome::conflicted)
                                                .count());

                CommandCreationRequest winningRequest = successful.nodeId().equals(nodeA)
                                ? first
                                : second;

                CommandCreationResult replay = creationService.create(winningRequest);

                assertTrue(replay.isIdempotentReplay());

                assertEquals(
                                successful.commandId(),
                                replay.commandId());

                assertEquals(
                                CommandStatus.PENDING,
                                replay.status());

                assertEquals(0, replay.attemptCount());

                assertEquals(1L, countCommands(key));

                verify(violationClassifier, times(1))
                                .isIdempotencyViolation(
                                                any(RuntimeException.class));
        }

        @Test
        void shouldRemainOperationalAfterDatabaseCollision()
                        throws Exception {

                UUID conflictingKey = UUID.randomUUID();

                CommandCreationRequest first = request(
                                nodeA,
                                conflictingKey,
                                "Collision test");

                CommandCreationRequest second = request(
                                nodeB,
                                conflictingKey,
                                "Collision test");

                forceCrossNodeCollision();

                List<CreationOutcome> outcomes = runConcurrently(first, second);

                assertEquals(
                                1L,
                                outcomes.stream()
                                                .filter(CreationOutcome::created)
                                                .count());

                assertEquals(
                                1L,
                                outcomes.stream()
                                                .filter(CreationOutcome::conflicted)
                                                .count());

                verify(violationClassifier, times(1))
                                .isIdempotencyViolation(
                                                any(RuntimeException.class));

                // Remove only the test synchronization behavior.
                // The real eligibility policy remains operational.

                reset(eligibilityPolicy);

                UUID successfulNode = winner(outcomes).result().nodeId();

                UUID losingNode = successfulNode.equals(nodeA)
                                ? nodeB
                                : nodeA;

                UUID newKey = UUID.randomUUID();

                CommandCreationResult newResult = creationService.create(
                                request(
                                                losingNode,
                                                newKey,
                                                "Creation after rollback"));

                assertTrue(newResult.newlyCreated());

                assertEquals(
                                losingNode,
                                newResult.nodeId());

                assertEquals(
                                1L,
                                countCommands(conflictingKey));

                assertEquals(
                                1L,
                                countCommands(newKey));

                assertFalse(
                                TransactionSynchronizationManager
                                                .isActualTransactionActive());
        }
}