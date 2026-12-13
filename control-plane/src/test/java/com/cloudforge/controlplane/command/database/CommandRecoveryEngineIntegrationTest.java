package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;

import com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate;

import com.cloudforge.controlplane.command.service.CommandRecoveryCandidateService;
import com.cloudforge.controlplane.command.service.CommandRecoveryEngine;
import com.cloudforge.controlplane.command.service.CommandRecoveryProperties;
import com.cloudforge.controlplane.command.service.CommandRecoveryTransaction;
import com.cloudforge.controlplane.command.service.PendingCommandExpirationTransaction;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
class CommandRecoveryEngineIntegrationTest
        extends CommandResultDatabaseTestSupport {

    @Autowired
    private CommandRecoveryCandidateService candidates;

    @Autowired
    private CommandRecoveryTransaction recovery;

    @Autowired
    private PendingCommandExpirationTransaction expiration;

    private CommandRecoveryProperties properties;

    private CommandRecoveryEngine engine;

    @BeforeEach
    void configureRecoveryEngine() {

        properties = new CommandRecoveryProperties();

        properties.setEnabled(true);

        properties.setBatchSize(2);

        properties.setMaxBatchesPerCycle(1);

        engine = new CommandRecoveryEngine(
                candidates,
                recovery,
                expiration,
                properties,
                clock
        );
    }

    // ========================================================
    // A. Actual PostgreSQL lease pagination
    // ========================================================

    @Test
    void shouldPaginateExpiredLeasesWithEqualDeadlines() {

        var first = createClaimedCommand();

        var second = createClaimedCommand();

        var third = createClaimedCommand();

        assertEquals(
                first.leaseExpiresAt(),
                second.leaseExpiresAt()
        );

        assertEquals(
                first.leaseExpiresAt(),
                third.leaseExpiresAt()
        );

        Instant cutoff = first.leaseExpiresAt();

        clock.setTime(cutoff);

        List<UUID> selected =
                collectCandidateIds(cutoff, true);

        assertTrue(selected.contains(first.attemptId()));

        assertTrue(selected.contains(second.attemptId()));

        assertTrue(selected.contains(third.attemptId()));

        assertEquals(
                selected.size(),
                new HashSet<>(selected).size()
        );
    }

    @Test
    void shouldExcludeLeaseBeforeExactDeadline() {

        var fixture = createClaimedCommand();

        assertFalse(
                collectCandidateIds(
                        fixture.leaseExpiresAt()
                                .minusNanos(1000),
                        true
                ).contains(fixture.attemptId())
        );

        assertTrue(
                collectCandidateIds(
                        fixture.leaseExpiresAt(),
                        true
                ).contains(fixture.attemptId())
        );
    }

    @Test
    void shouldExcludeRecoveredLeaseFromNewScan() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        assertTrue(
                collectCandidateIds(
                        clock.instant(),
                        true
                ).contains(fixture.attemptId())
        );

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()
                )
        );

        assertFalse(
                collectCandidateIds(
                        clock.instant(),
                        true
                ).contains(fixture.attemptId())
        );
    }

    // ========================================================
    // B. Actual PostgreSQL pending command pagination
    // ========================================================

    @Test
    void shouldPaginatePendingCommandsWithEqualDeadlines() {

        UUID first = createCommand(primaryNode);

        UUID second = createCommand(primaryNode);

        UUID third = createCommand(primaryNode);

        Instant cutoff =
                loadCommand(first).getExpiresAt();

        assertEquals(
                cutoff,
                loadCommand(second).getExpiresAt()
        );

        assertEquals(
                cutoff,
                loadCommand(third).getExpiresAt()
        );

        clock.setTime(cutoff);

        List<UUID> selected =
                collectCandidateIds(cutoff, false);

        assertTrue(selected.contains(first));

        assertTrue(selected.contains(second));

        assertTrue(selected.contains(third));

        assertEquals(
                selected.size(),
                new HashSet<>(selected).size()
        );
    }

    @Test
    void shouldExcludePendingCommandBeforeDeadline() {

        UUID commandId = createCommand(primaryNode);

        Instant deadline =
                loadCommand(commandId).getExpiresAt();

        assertFalse(
                collectCandidateIds(
                        deadline.minusNanos(1000),
                        false
                ).contains(commandId)
        );

        assertTrue(
                collectCandidateIds(
                        deadline,
                        false
                ).contains(commandId)
        );
    }

    @Test
    void shouldContinuePaginationAfterCursorRowIsProcessed() {

        UUID first = createCommand(primaryNode);

        UUID second = createCommand(primaryNode);

        UUID third = createCommand(primaryNode);

        Instant cutoff =
                loadCommand(first).getExpiresAt();

        clock.setTime(cutoff);

        // Capture the cursor before mutating its row.

        List<CommandRecoveryCandidate> page =
                candidates.findExpiredPendingPage(
                        cutoff,
                        1,
                        null
                );

        assertFalse(page.isEmpty());

        var cursor = page.getFirst();

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                expiration.expirePendingCommand(
                        cursor.id()
                )
        );

        // The cursor remains usable even though its row
        // no longer satisfies the candidate query.

        List<CommandRecoveryCandidate> nextPage =
                candidates.findExpiredPendingPage(
                        cutoff,
                        1,
                        cursor
                );

        assertFalse(nextPage.isEmpty());

        assertNotEquals(
                cursor.id(),
                nextPage.getFirst().id()
        );

        List<UUID> remaining =
                collectCandidateIds(cutoff, false);

        assertFalse(remaining.contains(cursor.id()));

        for (UUID id : List.of(first, second, third)) {

            if (!id.equals(cursor.id())) {

                assertTrue(remaining.contains(id));
            }
        }
    }

    // ========================================================
    // C. Production processing engine
    // ========================================================

    @Test
    void shouldRecoverExpiredLeaseThroughEngine() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        runUntil(() ->
                loadCommand(fixture.commandId())
                        .getStatus() == CommandStatus.PENDING
        );

        var command = loadCommand(
                fixture.commandId()
        );

        var attempt = loadAttempt(
                fixture.attemptId()
        );

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                attempt.getStatus()
        );

        assertEquals(
                fixture.leaseExpiresAt().plusSeconds(2),
                command.getAvailableAt()
        );

        assertEquals(1, command.getAttemptCount());

        assertEquals(
                1L,
                countAttempts(fixture.commandId())
        );
    }

    @Test
    void shouldExpirePendingCommandThroughEngine() {

        UUID commandId = createCommand(primaryNode);

        clock.setTime(
                loadCommand(commandId).getExpiresAt()
        );

        runUntil(() ->
                loadCommand(commandId).getStatus()
                        == CommandStatus.EXPIRED
        );

        assertEquals(
                CommandStatus.EXPIRED,
                loadCommand(commandId).getStatus()
        );

        assertEquals(0L, countAttempts(commandId));
    }

    @Test
    void shouldRespectBatchLimitsAndContinueAcrossCycles() {

        properties.setBatchSize(1);

        properties.setMaxBatchesPerCycle(1);

        UUID first = createCommand(primaryNode);

        UUID second = createCommand(primaryNode);

        UUID third = createCommand(primaryNode);

        clock.setTime(
                loadCommand(first).getExpiresAt()
        );

        runUntil(() ->
                List.of(first, second, third)
                        .stream()
                        .allMatch(id ->
                                loadCommand(id).getStatus()
                                        == CommandStatus.EXPIRED
                        )
        );

        for (UUID id : List.of(first, second, third)) {

            assertEquals(
                    CommandStatus.EXPIRED,
                    loadCommand(id).getStatus()
            );

            assertEquals(0L, countAttempts(id));
        }
    }

    @Test
    void shouldNotRecoverWhenEngineIsDisabled() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        properties.setEnabled(false);

        var result = engine.runOnce();

        assertEquals(0, result.totalCandidates());

        assertEquals(0, result.stateChanges());

        assertEquals(
                CommandStatus.CLAIMED,
                loadCommand(fixture.commandId())
                        .getStatus()
        );

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                loadAttempt(fixture.attemptId())
                        .getStatus()
        );
    }

    @Test
    void shouldPreserveValidExecutionLease() {

        var fixture = createClaimedCommand();

        clock.setTime(
                fixture.leaseExpiresAt()
                        .minusNanos(1000)
        );

        var originalCommand =
                loadCommand(fixture.commandId());

        var originalAttempt =
                loadAttempt(fixture.attemptId());

        var result = engine.runOnce();

        assertFalse(result.hasFailures());

        var command = loadCommand(
                fixture.commandId()
        );

        var attempt = loadAttempt(
                fixture.attemptId()
        );

        assertEquals(
                CommandStatus.CLAIMED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                attempt.getStatus()
        );

        assertEquals(
                originalCommand.getVersion(),
                command.getVersion()
        );

        assertEquals(
                originalAttempt.getVersion(),
                attempt.getVersion()
        );
    }

    // ========================================================
    // D. Bounded integration test helpers
    // ========================================================

    private List<UUID> collectCandidateIds(
            Instant cutoff,
            boolean leaseCategory
    ) {

        List<UUID> ids = new ArrayList<>();

        CommandRecoveryCandidate cursor = null;

        int batchSize = 2;

        for (int pageIndex = 0;
             pageIndex < 100;
             pageIndex++) {

            List<CommandRecoveryCandidate> page =
                    leaseCategory
                            ? candidates.findExpiredLeasePage(
                                    cutoff,
                                    batchSize,
                                    cursor
                            )
                            : candidates.findExpiredPendingPage(
                                    cutoff,
                                    batchSize,
                                    cursor
                            );

            assertTrue(page.size() <= batchSize);

            for (var candidate : page) {

                assertFalse(
                        candidate.deadline().isAfter(cutoff)
                );

                assertFalse(
                        ids.contains(candidate.id()),
                        "Duplicate candidate: " + candidate.id()
                );

                ids.add(candidate.id());
            }

            if (page.size() < batchSize) {

                return List.copyOf(ids);
            }

            cursor = page.getLast();
        }

        throw new AssertionError(
                "Candidate pagination exceeded test scan limit"
        );
    }

    private void runUntil(
            java.util.function.BooleanSupplier completed
    ) {

        for (int cycle = 0; cycle < 100; cycle++) {

            if (completed.getAsBoolean()) {

                return;
            }

            var result = engine.runOnce();

            assertFalse(
                    result.hasFailures(),
                    "Recovery cycle failed: " + result
            );

            assertTrue(
                    result.leaseBatches()
                            <= properties.getMaxBatchesPerCycle()
            );

            assertTrue(
                    result.pendingBatches()
                            <= properties.getMaxBatchesPerCycle()
            );

            int categoryLimit =
                    properties.getBatchSize()
                            * properties.getMaxBatchesPerCycle();

            assertTrue(
                    result.leaseCandidates() <= categoryLimit
            );

            assertTrue(
                    result.pendingCandidates() <= categoryLimit
            );
        }

        assertTrue(
                completed.getAsBoolean(),
                "Recovery did not complete within test cycle limit"
        );
    }

        @Test
    void shouldPreserveRecoveryStateAcrossConcurrentCycles()
            throws Exception {

        properties.setBatchSize(100);

        properties.setMaxBatchesPerCycle(10);

        var fixture = createClaimedCommand();

        var originalCommand =
                loadCommand(fixture.commandId());

        var originalAttempt =
                loadAttempt(fixture.attemptId());

        clock.setTime(fixture.leaseExpiresAt());

        var executor =
                Executors.newFixedThreadPool(2);

        var ready = new CountDownLatch(2);

        var start = new CountDownLatch(1);

        try {

            var first = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Recovery start timed out"
                    );
                }

                return engine.runOnce();
            });

            var second = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Recovery start timed out"
                    );
                }

                return engine.runOnce();
            });

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS)
            );

            start.countDown();

            var firstResult =
                    first.get(30, TimeUnit.SECONDS);

            var secondResult =
                    second.get(30, TimeUnit.SECONDS);

            assertFalse(firstResult.hasFailures());

            assertFalse(secondResult.hasFailures());

            var command =
                    loadCommand(fixture.commandId());

            var attempt =
                    loadAttempt(fixture.attemptId());

            assertEquals(
                    CommandStatus.PENDING,
                    command.getStatus()
            );

            assertEquals(
                    CommandAttemptStatus.LEASE_EXPIRED,
                    attempt.getStatus()
            );

            assertEquals(
                    originalCommand.getVersion() + 1,
                    command.getVersion()
            );

            assertEquals(
                    originalAttempt.getVersion() + 1,
                    attempt.getVersion()
            );

            assertEquals(
                    fixture.leaseExpiresAt().plusSeconds(2),
                    command.getAvailableAt()
            );

            assertEquals(
                    1,
                    command.getAttemptCount()
            );

            assertEquals(
                    1L,
                    countAttempts(fixture.commandId())
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            );
        }
    }
}