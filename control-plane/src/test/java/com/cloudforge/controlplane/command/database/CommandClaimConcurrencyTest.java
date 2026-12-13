package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;
import com.cloudforge.controlplane.command.dto.CommandCreationRequest;

import com.cloudforge.controlplane.command.service.CommandClaimService;
import com.cloudforge.controlplane.command.service.CommandCreationService;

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

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class CommandClaimConcurrencyTest {

        // ========================================================
        // A. Production dependencies
        // ========================================================

        @Autowired
        private CommandClaimService claimService;

        @Autowired
        private CommandCreationService creationService;

        @Autowired
        private NodeCredentialService credentialService;

        @Autowired
        private NodeRepository nodes;

        @Autowired
        private JdbcTemplate jdbc;

        @Autowired
        private ObjectMapper objectMapper;

        @Autowired
        private PlatformTransactionManager transactionManager;

        @Autowired
        private Clock clock;

        // ========================================================
        // B. Test fixture state
        // ========================================================

        private TransactionTemplate transaction;

        private ExecutorService executor;

        private UUID nodeId;

        private String rawCredential;

        private long registrationEpoch;

        private boolean testDatabaseVerified;

        // ========================================================
        // C. Test setup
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

                nodeId = UUID.randomUUID();

                createAuthenticatedNode();
        }

        private Instant now() {

                return clock.instant()
                                .truncatedTo(ChronoUnit.MICROS);
        }

        // ========================================================
        // D. Authenticated node fixture
        // ========================================================

        private void createAuthenticatedNode() {

                rawCredential = transaction.execute(status -> {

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
                                        nodeId,
                                        "command-claim-concurrency-" + nodeId,
                                        fixtureTimestamp,
                                        fixtureTimestamp,
                                        fixtureTimestamp);

                        Node node = nodes.findByIdForUpdate(nodeId)
                                        .orElseThrow();

                        var issued = credentialService.issueInitialCredential(
                                        node);

                        registrationEpoch = node.getRegistrationEpoch();

                        Instant heartbeatAt = now();

                        node.acceptHeartbeat(
                                        registrationEpoch,
                                        1L,
                                        10.0,
                                        1024L,
                                        null,
                                        0,
                                        heartbeatAt);

                        node.markReady(heartbeatAt);

                        nodes.flush();

                        return issued.rawCredential();
                });

                assertNotNull(rawCredential);
        }

        // ========================================================
        // E. Fixture cleanup
        // ========================================================

        @AfterEach
        void cleanUp() throws InterruptedException {

                if (executor != null) {

                        executor.shutdownNow();

                        assertTrue(
                                        executor.awaitTermination(
                                                        20,
                                                        TimeUnit.SECONDS),
                                        "Concurrent test workers did not terminate");
                }

                if (!testDatabaseVerified
                                || transaction == null
                                || nodeId == null) {

                        return;
                }

                transaction.executeWithoutResult(status -> {

                        jdbc.execute(
                                        "SET LOCAL lock_timeout = '10s'");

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
                                        "DELETE FROM node_credentials WHERE node_id = ?",
                                        nodeId);

                        jdbc.update(
                                        "DELETE FROM nodes WHERE id = ?",
                                        nodeId);
                });

                rawCredential = null;
        }

        // ========================================================
        // F. Command creation and polling helpers
        // ========================================================

        private UUID createCommand(int priority) {

                return creationService.create(

                                new CommandCreationRequest(
                                                nodeId,
                                                CommandType.NO_OP,
                                                objectMapper.createObjectNode()
                                                                .put(
                                                                                "message",
                                                                                "Concurrency test"),
                                                1,
                                                UUID.randomUUID(),
                                                priority,
                                                3,
                                                Duration.ZERO,
                                                Duration.ofMinutes(5))

                ).commandId();
        }

        private Optional<CommandClaimResponse> claim() {

                return claimService.claim(
                                nodeId,
                                rawCredential,
                                new CommandClaimRequest(
                                                registrationEpoch));
        }

        private long countAttempts(UUID commandId) {

                return jdbc.queryForObject(
                                """
                                                SELECT COUNT(*)
                                                FROM command_attempts
                                                WHERE command_id = ?
                                                """,
                                Long.class,
                                commandId);
        }

        private void assertCommandState(
                        UUID commandId,
                        CommandStatus expectedStatus,
                        int expectedAttempts) {

                String actualStatus = jdbc.queryForObject(
                                """
                                                SELECT status
                                                FROM commands
                                                WHERE id = ?
                                                """,
                                String.class,
                                commandId);

                Integer actualAttemptCount = jdbc.queryForObject(
                                """
                                                SELECT attempt_count
                                                FROM commands
                                                WHERE id = ?
                                                """,
                                Integer.class,
                                commandId);

                assertEquals(
                                expectedStatus.name(),
                                actualStatus);

                assertEquals(
                                expectedAttempts,
                                actualAttemptCount);

                assertEquals(
                                (long) expectedAttempts,
                                countAttempts(commandId));
        }

        // ========================================================
        // G. Concurrent polling helpers
        // ========================================================

        private Future<Optional<CommandClaimResponse>> submitConcurrentClaim(
                        CyclicBarrier barrier) {

                return executor.submit(() -> {

                        barrier.await(
                                        10,
                                        TimeUnit.SECONDS);

                        return claim();
                });
        }

        private Optional<CommandClaimResponse> awaitClaim(
                        Future<Optional<CommandClaimResponse>> future) throws Exception {

                return future.get(
                                10,
                                TimeUnit.SECONDS);
        }

        // ========================================================
        // H. Competing requests for one command
        // ========================================================

        @Test
        void shouldAllocateSingleCommandOnlyOnce()
                        throws Exception {

                UUID commandId = createCommand(100);

                CyclicBarrier barrier = new CyclicBarrier(2);

                Future<Optional<CommandClaimResponse>> first = submitConcurrentClaim(barrier);

                Future<Optional<CommandClaimResponse>> second = submitConcurrentClaim(barrier);

                Optional<CommandClaimResponse> firstResult = awaitClaim(first);

                Optional<CommandClaimResponse> secondResult = awaitClaim(second);

                assertTrue(
                                firstResult.isPresent()
                                                ^ secondResult.isPresent(),
                                "Exactly one request must allocate the command");

                CommandClaimResponse winner = firstResult.orElseGet(
                                secondResult::orElseThrow);

                assertEquals(
                                commandId,
                                winner.commandId());

                assertEquals(
                                1,
                                winner.attemptNumber());

                assertCommandState(
                                commandId,
                                CommandStatus.CLAIMED,
                                1);
        }

        // ========================================================
        // I. Competing requests for multiple commands
        // ========================================================

        @Test
        void shouldAllocateDistinctCommandsToConcurrentPolls()
                        throws Exception {

                UUID firstCommand = createCommand(100);

                UUID secondCommand = createCommand(50);

                CyclicBarrier barrier = new CyclicBarrier(2);

                Future<Optional<CommandClaimResponse>> first = submitConcurrentClaim(barrier);

                Future<Optional<CommandClaimResponse>> second = submitConcurrentClaim(barrier);

                CommandClaimResponse firstResult = awaitClaim(first).orElseThrow();

                CommandClaimResponse secondResult = awaitClaim(second).orElseThrow();

                Set<UUID> allocatedCommands = new HashSet<>();

                allocatedCommands.add(
                                firstResult.commandId());

                allocatedCommands.add(
                                secondResult.commandId());

                assertEquals(
                                Set.of(firstCommand, secondCommand),
                                allocatedCommands);

                assertNotEquals(
                                firstResult.attemptId(),
                                secondResult.attemptId());

                assertFalse(
                                firstResult.leaseToken().equals(
                                                secondResult.leaseToken()));

                assertCommandState(
                                firstCommand,
                                CommandStatus.CLAIMED,
                                1);

                assertCommandState(
                                secondCommand,
                                CommandStatus.CLAIMED,
                                1);
        }

        // ========================================================
        // J. PostgreSQL SKIP LOCKED verification
        // ========================================================

        private void lockCommand(UUID commandId) {

                UUID lockedId = jdbc.queryForObject(
                                """
                                                SELECT id
                                                FROM commands
                                                WHERE id = ?
                                                FOR UPDATE
                                                """,
                                UUID.class,
                                commandId);

                assertEquals(
                                commandId,
                                lockedId);
        }

        private Optional<CommandClaimResponse> claimFromWorkerWhileLocked(
                        UUID lockedCommandId) {

                return transaction.execute(status -> {

                        jdbc.execute(
                                        "SET LOCAL lock_timeout = '10s'");

                        lockCommand(lockedCommandId);

                        // The worker owns a separate transaction.
                        // This transaction retains the command row lock.

                        Future<Optional<CommandClaimResponse>> future = executor.submit(this::claim);

                        try {

                                return awaitClaim(future);

                        } catch (InterruptedException exception) {

                                Thread.currentThread().interrupt();

                                throw new AssertionError(
                                                "Claim worker was interrupted",
                                                exception);

                        } catch (Exception exception) {

                                throw new AssertionError(
                                                "Claim worker did not complete while "
                                                                + "the candidate was locked",
                                                exception);
                        }
                });
        }

        @Test
        void shouldSkipLockedHighPriorityCommand() {

                UUID highPriority = createCommand(100);

                UUID lowPriority = createCommand(10);

                CommandClaimResponse result = claimFromWorkerWhileLocked(
                                highPriority).orElseThrow();

                assertEquals(
                                lowPriority,
                                result.commandId());

                assertCommandState(
                                highPriority,
                                CommandStatus.PENDING,
                                0);

                assertCommandState(
                                lowPriority,
                                CommandStatus.CLAIMED,
                                1);

                // The previously locked command becomes
                // available after the lock is released.

                CommandClaimResponse subsequent = claim().orElseThrow();

                assertEquals(
                                highPriority,
                                subsequent.commandId());

                assertCommandState(
                                highPriority,
                                CommandStatus.CLAIMED,
                                1);
        }

        @Test
        void shouldReturnEmptyWhenOnlyCandidateIsLocked() {

                UUID commandId = createCommand(100);

                Optional<CommandClaimResponse> result = claimFromWorkerWhileLocked(
                                commandId);

                assertTrue(result.isEmpty());

                assertCommandState(
                                commandId,
                                CommandStatus.PENDING,
                                0);

                // The command can be claimed on the next poll.

                assertEquals(
                                commandId,
                                claim().orElseThrow().commandId());

                assertCommandState(
                                commandId,
                                CommandStatus.CLAIMED,
                                1);
        }

        // ========================================================
        // K. Priority ordering
        // ========================================================

        @Test
        void shouldClaimCommandsInDescendingPriorityOrder() {

                UUID low = createCommand(10);

                UUID high = createCommand(100);

                UUID medium = createCommand(50);

                assertEquals(
                                high,
                                claim().orElseThrow().commandId());

                assertEquals(
                                medium,
                                claim().orElseThrow().commandId());

                assertEquals(
                                low,
                                claim().orElseThrow().commandId());

                assertTrue(claim().isEmpty());

                for (UUID commandId : new UUID[] { high, medium, low }) {

                        assertCommandState(
                                        commandId,
                                        CommandStatus.CLAIMED,
                                        1);
                }
        }
}