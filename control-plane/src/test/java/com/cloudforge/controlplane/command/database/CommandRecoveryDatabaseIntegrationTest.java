package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;
import com.cloudforge.controlplane.command.domain.CommandRecoveryLockResult;
import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;

import com.cloudforge.controlplane.command.dto.CommandRecoveryOwnership;

import com.cloudforge.controlplane.command.service.CommandRecoveryTransaction;
import com.cloudforge.controlplane.command.service.CommandRecoveryLocker;
import com.cloudforge.controlplane.command.service.CommandRecoveryCandidateService;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.context.annotation.Import;

import org.springframework.data.domain.PageRequest;

import org.springframework.test.context.ActiveProfiles;

import org.springframework.transaction.IllegalTransactionStateException;

import java.time.Duration;

import java.util.List;
import java.util.UUID;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(CommandResultTestClock.TestClockConfiguration.class)
class CommandRecoveryDatabaseIntegrationTest
        extends CommandResultDatabaseTestSupport {

    @Autowired
    private CommandRecoveryTransaction recovery;

    @Autowired
    private CommandRecoveryLocker locker;

    @Autowired
    private CommandRecoveryCandidateService candidateService;

    @Autowired
    private EntityManager entityManager;

    // ========================================================
    // A. Database infrastructure
    // ========================================================

    @Test
    void shouldUseIsolatedPostgreSqlDatabase() {

        assertEquals(
                "cloudforge_test",
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class));

        assertNotNull(recovery);

        assertNotNull(locker);

        assertNotNull(candidateService);
    }

    @Test
    void shouldResolveActualAttemptOwnership() {

        var fixture = createClaimedCommand();

        var ownership = inTransaction(
                () -> attempts.findRecoveryOwnership(
                        fixture.attemptId()).orElseThrow());

        assertEquals(
                new CommandRecoveryOwnership(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        fixture.attemptId()),
                ownership);
    }

    @Test
    void shouldReturnEmptyOwnershipForUnknownAttempt() {

        assertTrue(
                inTransaction(
                        () -> attempts.findRecoveryOwnership(
                                UUID.randomUUID()))
                        .isEmpty());
    }

    @Test
    void shouldRequireExistingTransactionForLocker() {

        var fixture = createClaimedCommand();

        assertThrows(
                IllegalTransactionStateException.class,
                () -> locker.lockExpiredAttempt(
                        fixture.attemptId()));
    }

    // ========================================================
    // B. Successful lease expiration
    // ========================================================

    @Test
    void shouldPersistExpiredLeaseAndScheduleRetry() {

        var fixture = createClaimedCommand();

        clock.setTime(
                fixture.leaseExpiresAt().plusSeconds(1));

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        assertRecovered(fixture);
    }

    @Test
    void shouldRecoverAtExactLeaseDeadline() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        assertRecovered(fixture);

        assertEquals(
                fixture.leaseExpiresAt(),
                loadAttempt(fixture.attemptId())
                        .getFinishedAt());
    }

    @Test
    void shouldPersistRecoveryErrorInformation() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        recovery.recoverExpiredLease(
                fixture.attemptId());

        var attempt = loadAttempt(
                fixture.attemptId());

        assertEquals(
                "LEASE_EXPIRED",
                attempt.getErrorCode());

        assertEquals(
                "Execution lease deadline reached",
                attempt.getErrorMessage());

        assertNull(attempt.getResult());
    }

    @Test
    void shouldPreserveAttemptHistoryAndBudget() {

        var fixture = createClaimedCommand();

        var original = loadCommand(
                fixture.commandId());

        clock.setTime(fixture.leaseExpiresAt());

        recovery.recoverExpiredLease(
                fixture.attemptId());

        var recovered = loadCommand(
                fixture.commandId());

        assertEquals(
                original.getAttemptCount(),
                recovered.getAttemptCount());

        assertEquals(
                original.getMaxAttempts(),
                recovered.getMaxAttempts());

        assertEquals(
                original.getPayload(),
                recovered.getPayload());

        assertEquals(
                original.getExpiresAt(),
                recovered.getExpiresAt());

        assertEquals(
                original.getInitialAvailableAt(),
                recovered.getInitialAvailableAt());

        assertEquals(
                1L,
                countAttempts(fixture.commandId()));
    }

    @Test
    void shouldIncrementBothEntityVersionsExactlyOnce() {

        var fixture = createClaimedCommand();

        long commandVersion = loadCommand(fixture.commandId())
                .getVersion();

        long attemptVersion = loadAttempt(fixture.attemptId())
                .getVersion();

        clock.setTime(fixture.leaseExpiresAt());

        recovery.recoverExpiredLease(
                fixture.attemptId());

        assertEquals(
                commandVersion + 1,
                loadCommand(fixture.commandId())
                        .getVersion());

        assertEquals(
                attemptVersion + 1,
                loadAttempt(fixture.attemptId())
                        .getVersion());
    }

    // ========================================================
    // C. Harmless stale candidates
    // ========================================================

    @Test
    void shouldNotExpireLeaseBeforeDeadline() {

        var fixture = createClaimedCommand();

        clock.setTime(
                fixture.leaseExpiresAt().minusNanos(1000));

        long commandVersion = loadCommand(fixture.commandId())
                .getVersion();

        long attemptVersion = loadAttempt(fixture.attemptId())
                .getVersion();

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        assertStillClaimed(fixture);

        assertEquals(
                commandVersion,
                loadCommand(fixture.commandId())
                        .getVersion());

        assertEquals(
                attemptVersion,
                loadAttempt(fixture.attemptId())
                        .getVersion());
    }

    @Test
    void shouldReturnNotFoundForUnknownAttempt() {

        assertEquals(
                CommandRecoveryOutcome.NOT_FOUND,
                recovery.recoverExpiredLease(
                        UUID.randomUUID()));
    }

    @Test
    void shouldNotRecoverSameAttemptTwice() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        var originalAttempt = loadAttempt(
                fixture.attemptId());

        var originalCommand = loadCommand(
                fixture.commandId());

        clock.advance(Duration.ofSeconds(5));

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        assertEquals(
                originalAttempt.getVersion(),
                loadAttempt(fixture.attemptId())
                        .getVersion());

        assertEquals(
                originalCommand.getVersion(),
                loadCommand(fixture.commandId())
                        .getVersion());

        assertEquals(
                originalAttempt.getFinishedAt(),
                loadAttempt(fixture.attemptId())
                        .getFinishedAt());

        assertRecovered(fixture);
    }

    // ========================================================
    // D. Candidate discovery against PostgreSQL
    // ========================================================

    @Test
    void shouldDiscoverLeaseAtExactExpirationBoundary() {

        var fixture = createClaimedCommand();

        var before = inTransaction(
                () -> attempts.findExpiredLeaseCandidateIds(
                        CommandAttemptStatus.CLAIMED,
                        fixture.leaseExpiresAt()
                                .minusNanos(1000),
                        PageRequest.of(0, 1000)));

        assertFalse(
                before.contains(fixture.attemptId()));

        var atDeadline = candidateService
                .findExpiredLeaseCandidates(
                        fixture.leaseExpiresAt(),
                        1000);

        assertTrue(
                atDeadline.contains(fixture.attemptId()));
    }

    @Test
    void shouldRemoveRecoveredAttemptFromCandidateSelection() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        assertTrue(
                candidateService.findExpiredLeaseCandidates(
                        clock.instant(),
                        1000).contains(fixture.attemptId()));

        recovery.recoverExpiredLease(
                fixture.attemptId());

        assertFalse(
                candidateService.findExpiredLeaseCandidates(
                        clock.instant(),
                        1000).contains(fixture.attemptId()));
    }

    // ========================================================
    // E. Result preservation and stale-result fencing
    // ========================================================

    @Test
    void shouldPreservePreviouslyCommittedSuccess() {

        var fixture = createClaimedCommand();

        clock.advance(Duration.ofSeconds(1));

        var request = successRequest(fixture);

        var accepted = report(fixture, request);

        var originalCommand = loadCommand(
                fixture.commandId());

        var originalAttempt = loadAttempt(
                fixture.attemptId());

        clock.setTime(
                fixture.leaseExpiresAt().plusSeconds(1));

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        assertEquals(
                CommandStatus.SUCCEEDED,
                loadCommand(fixture.commandId())
                        .getStatus());

        assertEquals(
                originalCommand.getVersion(),
                loadCommand(fixture.commandId())
                        .getVersion());

        assertEquals(
                originalAttempt.getVersion(),
                loadAttempt(fixture.attemptId())
                        .getVersion());

        var replay = report(fixture, request);

        assertTrue(replay.idempotentReplay());

        assertEquals(
                accepted.finishedAt(),
                replay.finishedAt());
    }

    @Test
    void shouldPreservePreviouslyCommittedFailure() {

        var fixture = createClaimedCommand();

        clock.advance(Duration.ofSeconds(1));

        report(fixture, failedRequest(fixture));

        var originalAttempt = loadAttempt(
                fixture.attemptId());

        clock.setTime(
                fixture.leaseExpiresAt().plusSeconds(1));

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        assertEquals(
                CommandStatus.FAILED,
                loadCommand(fixture.commandId())
                        .getStatus());

        assertEquals(
                CommandAttemptStatus.FAILED,
                loadAttempt(fixture.attemptId())
                        .getStatus());

        assertEquals(
                originalAttempt.getErrorCode(),
                loadAttempt(fixture.attemptId())
                        .getErrorCode());

        assertEquals(
                originalAttempt.getVersion(),
                loadAttempt(fixture.attemptId())
                        .getVersion());
    }

    @Test
    void shouldRejectLateResultAfterLeaseRecovery() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        recovery.recoverExpiredLease(
                fixture.attemptId());

        assertThrows(
                CommandResultRejectedException.class,
                () -> report(
                        fixture,
                        successRequest(fixture)));

        assertRecovered(fixture);
    }

    // ========================================================
    // F. Actual transactional rollback
    // ========================================================

    private static final class ForcedRollbackException
            extends RuntimeException {
    }

    @Test
    void shouldRollbackBothFlushedLifecycleTransitions() {

        var fixture = createClaimedCommand();

        var originalCommand = loadCommand(
                fixture.commandId());

        var originalAttempt = loadAttempt(
                fixture.attemptId());

        clock.setTime(fixture.leaseExpiresAt());

        assertThrows(
                ForcedRollbackException.class,
                () -> inTransaction(() -> {

                    CommandRecoveryLockResult result = locker.lockExpiredAttempt(
                            fixture.attemptId());

                    assertTrue(result.isReady());

                    var context = result.requireContext();

                    lifecycleCoordinator.expireLease(
                            context.command(),
                            context.attempt(),
                            context.recoveryTime());

                    entityManager.flush();

                    assertEquals(
                            "RECONCILING",
                            jdbc.queryForObject(
                                    """
                                            SELECT status
                                            FROM commands
                                            WHERE id = ?
                                            """,
                                    String.class,
                                    fixture.commandId()));

                    assertEquals(
                            "LEASE_EXPIRED",
                            jdbc.queryForObject(
                                    """
                                            SELECT status
                                            FROM command_attempts
                                            WHERE id = ?
                                            """,
                                    String.class,
                                    fixture.attemptId()));

                    throw new ForcedRollbackException();
                }));

        assertStillClaimed(fixture);

        var command = loadCommand(
                fixture.commandId());

        var attempt = loadAttempt(
                fixture.attemptId());

        assertEquals(
                originalCommand.getVersion(),
                command.getVersion());

        assertEquals(
                originalAttempt.getVersion(),
                attempt.getVersion());

        assertEquals(
                originalCommand.getUpdatedAt(),
                command.getUpdatedAt());

        assertEquals(
                originalAttempt.getUpdatedAt(),
                attempt.getUpdatedAt());

        assertNull(attempt.getFinishedAt());

        assertNull(attempt.getErrorCode());

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        assertRecovered(fixture);
    }

    @Test
    void shouldCommitRecoveryIndependentlyOfOuterRollback() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        assertThrows(
                ForcedRollbackException.class,
                () -> inTransaction(() -> {

                    assertEquals(
                            CommandRecoveryOutcome.RETRY_SCHEDULED,
                            recovery.recoverExpiredLease(
                                    fixture.attemptId()));

                    throw new ForcedRollbackException();
                }));

        assertRecovered(fixture);
    }

    // ========================================================
    // G. Concurrent recovery
    // ========================================================

    @Test
    void shouldScheduleRetryOnlyOnceConcurrently()
            throws Exception {

        var fixture = createClaimedCommand();

        long commandVersion = loadCommand(fixture.commandId())
                .getVersion();

        long attemptVersion = loadAttempt(fixture.attemptId())
                .getVersion();

        clock.setTime(fixture.leaseExpiresAt());

        var executor = Executors.newFixedThreadPool(2);

        var ready = new CountDownLatch(2);

        var start = new CountDownLatch(1);

        try {

            var operation = new java.util.concurrent.Callable<CommandRecoveryOutcome>() {

                @Override
                public CommandRecoveryOutcome call()
                        throws Exception {

                    ready.countDown();

                    if (!start.await(
                            10,
                            TimeUnit.SECONDS)) {

                        throw new IllegalStateException(
                                "Recovery start timed out");
                    }

                    return recovery.recoverExpiredLease(
                            fixture.attemptId());
                }
            };

            var first = executor.submit(operation);

            var second = executor.submit(operation);

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS));

            start.countDown();

            List<CommandRecoveryOutcome> outcomes = List.of(
                    first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS));

            assertEquals(
                    1L,
                    outcomes.stream()
                            .filter(outcome -> outcome == CommandRecoveryOutcome.RETRY_SCHEDULED)
                            .count(),
                    "Exactly one recovery must schedule a retry: " + outcomes);

            assertEquals(
                    1L,
                    outcomes.stream()
                            .filter(outcome -> outcome == CommandRecoveryOutcome.UNCHANGED)
                            .count(),
                    "The other recovery must leave the command unchanged: " + outcomes);

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS));
        }

        assertRecovered(fixture);

        assertEquals(
                commandVersion + 1,
                loadCommand(fixture.commandId())
                        .getVersion());

        assertEquals(
                attemptVersion + 1,
                loadAttempt(fixture.attemptId())
                        .getVersion());
    }

    // ========================================================
    // H. Automatic retry lifecycle verification
    // ========================================================

    @Test
    void shouldScheduleFirstRetryWithTwoSecondBackoff() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        var command = loadCommand(
                fixture.commandId());

        assertEquals(
                fixture.leaseExpiresAt().plusSeconds(2),
                command.getAvailableAt());

        assertRecovered(fixture);
    }

    @Test
    void shouldNotMakeCommandClaimableBeforeBackoffEnds() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        recovery.recoverExpiredLease(
                fixture.attemptId());

        var command = loadCommand(
                fixture.commandId());

        assertFalse(
                command.isClaimableAt(clock.instant()));

        assertFalse(
                command.isClaimableAt(
                        command.getAvailableAt()
                                .minusNanos(1000)));
    }

    @Test
    void shouldMakeCommandClaimableAtBackoffBoundary() {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        recovery.recoverExpiredLease(
                fixture.attemptId());

        var command = loadCommand(
                fixture.commandId());

        assertTrue(
                command.isClaimableAt(
                        command.getAvailableAt()));
    }

    @Test
    void shouldAllocateNewAttemptAfterRetryDelay() {

        var first = createClaimedCommand();

        clock.setTime(first.leaseExpiresAt());

        recovery.recoverExpiredLease(
                first.attemptId());

        var second = claimScheduledRetry(first);

        assertEquals(
                first.commandId(),
                second.commandId());

        assertNotEquals(
                first.attemptId(),
                second.attemptId());

        assertNotEquals(
                first.leaseToken(),
                second.leaseToken());

        assertEquals(2, second.attemptNumber());

        assertEquals(
                2L,
                countAttempts(first.commandId()));

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                loadAttempt(first.attemptId())
                        .getStatus());

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                loadAttempt(second.attemptId())
                        .getStatus());

        assertEquals(
                CommandStatus.CLAIMED,
                loadCommand(first.commandId())
                        .getStatus());
    }

    @Test
    void shouldScheduleSecondRetryWithFourSecondBackoff() {

        var first = createClaimedCommand();

        clock.setTime(first.leaseExpiresAt());

        recovery.recoverExpiredLease(
                first.attemptId());

        var second = claimScheduledRetry(first);

        clock.setTime(second.leaseExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        second.attemptId()));

        var command = loadCommand(
                first.commandId());

        assertEquals(
                second.leaseExpiresAt().plusSeconds(4),
                command.getAvailableAt());

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus());

        assertEquals(2, command.getAttemptCount());

        assertEquals(
                2L,
                countAttempts(first.commandId()));
    }

    @Test
    void shouldFailCommandAfterExhaustingAttemptBudget() {

        var current = createClaimedCommand();

        UUID commandId = current.commandId();

        int maxAttempts = loadCommand(commandId).getMaxAttempts();

        while (current.attemptNumber() < maxAttempts) {

            clock.setTime(current.leaseExpiresAt());

            assertEquals(
                    CommandRecoveryOutcome.RETRY_SCHEDULED,
                    recovery.recoverExpiredLease(
                            current.attemptId()));

            current = claimScheduledRetry(current);
        }

        clock.setTime(current.leaseExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.RETRY_EXHAUSTED,
                recovery.recoverExpiredLease(
                        current.attemptId()));

        var command = loadCommand(commandId);

        assertEquals(
                CommandStatus.FAILED,
                command.getStatus());

        assertEquals(
                maxAttempts,
                command.getAttemptCount());

        assertFalse(command.hasRemainingAttempts());

        assertEquals(
                clock.instant(),
                command.getCompletedAt());

        assertEquals(
                (long) maxAttempts,
                countAttempts(commandId));

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                loadAttempt(current.attemptId())
                        .getStatus());
    }

    @Test
    void shouldFailWhenRetryReachesExactCommandDeadline() {

        var fixture = createClaimedCommand();

        clock.setTime(
                fixture.commandExpiresAt().minusSeconds(2));

        assertEquals(
                CommandRecoveryOutcome.RETRY_DEADLINE_EXCEEDED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        assertEquals(
                CommandStatus.FAILED,
                loadCommand(fixture.commandId())
                        .getStatus());

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                loadAttempt(fixture.attemptId())
                        .getStatus());

        assertEquals(
                1L,
                countAttempts(fixture.commandId()));
    }

    @Test
    void shouldAllowRetryOneMicrosecondBeforeCommandDeadline() {

        var fixture = createClaimedCommand();

        clock.setTime(
                fixture.commandExpiresAt()
                        .minusSeconds(2)
                        .minusNanos(1000));

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        var command = loadCommand(
                fixture.commandId());

        assertEquals(
                fixture.commandExpiresAt()
                        .minusNanos(1000),
                command.getAvailableAt());

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus());
    }

    @Test
    void shouldFailWhenCommandDeadlineAlreadyPassed() {

        var fixture = createClaimedCommand();

        clock.setTime(
                fixture.commandExpiresAt().plusSeconds(1));

        assertEquals(
                CommandRecoveryOutcome.RETRY_DEADLINE_EXCEEDED,
                recovery.recoverExpiredLease(
                        fixture.attemptId()));

        var command = loadCommand(
                fixture.commandId());

        assertEquals(
                CommandStatus.FAILED,
                command.getStatus());

        assertNotNull(command.getCompletedAt());
    }

    @Test
    void shouldRejectOldResultAfterNewAttemptIsClaimed() {

        var first = createClaimedCommand();

        clock.setTime(first.leaseExpiresAt());

        recovery.recoverExpiredLease(
                first.attemptId());

        var second = claimScheduledRetry(first);

        assertThrows(
                CommandResultRejectedException.class,
                () -> report(
                        first,
                        successRequest(first)));

        assertEquals(
                CommandStatus.CLAIMED,
                loadCommand(second.commandId())
                        .getStatus());

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                loadAttempt(second.attemptId())
                        .getStatus());

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                loadAttempt(first.attemptId())
                        .getStatus());
    }

    @Test
    void shouldAcceptSuccessfulResultFromNewAttempt() {

        var first = createClaimedCommand();

        clock.setTime(first.leaseExpiresAt());

        recovery.recoverExpiredLease(
                first.attemptId());

        var second = claimScheduledRetry(first);

        clock.advance(Duration.ofSeconds(1));

        var response = report(
                second,
                successRequest(second));

        assertEquals(
                CommandStatus.SUCCEEDED,
                response.commandStatus());

        assertFalse(response.idempotentReplay());

        assertEquals(
                CommandStatus.SUCCEEDED,
                loadCommand(first.commandId())
                        .getStatus());

        assertEquals(
                CommandAttemptStatus.SUCCEEDED,
                loadAttempt(second.attemptId())
                        .getStatus());

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                loadAttempt(first.attemptId())
                        .getStatus());

        assertEquals(
                2L,
                countAttempts(first.commandId()));
    }

    @Test
    void shouldPreserveExplicitlyReportedFailureAsTerminal() {

        var first = createClaimedCommand();

        clock.setTime(first.leaseExpiresAt());

        recovery.recoverExpiredLease(
                first.attemptId());

        var second = claimScheduledRetry(first);

        clock.advance(Duration.ofSeconds(1));

        report(second, failedRequest(second));

        assertEquals(
                CommandStatus.FAILED,
                loadCommand(second.commandId())
                        .getStatus());

        assertEquals(
                CommandAttemptStatus.FAILED,
                loadAttempt(second.attemptId())
                        .getStatus());

        assertEquals(
                2L,
                countAttempts(second.commandId()));
    }

    // ========================================================
    // I. Retry allocation test fixture
    // ========================================================

    private ClaimedFixture claimScheduledRetry(
            ClaimedFixture previous) {

        Command pending = loadCommand(
                previous.commandId());

        assertEquals(
                CommandStatus.PENDING,
                pending.getStatus());

        clock.setTime(pending.getAvailableAt());

        return inTransaction(() -> {

            var node = nodes.findByIdForUpdate(
                    previous.node().nodeId()).orElseThrow();

            Command command = commands.findByIdForUpdate(
                    previous.commandId()).orElseThrow();

            assertTrue(
                    command.isClaimableAt(clock.instant()));

            var lease = leaseTokenService.generate();

            CommandAttempt attempt = lifecycleCoordinator.claim(
                    command,
                    UUID.randomUUID(),
                    node.getRegistrationEpoch(),
                    lease.tokenHash(),
                    Duration.ofSeconds(30),
                    now());

            attempts.saveAndFlush(attempt);

            return new ClaimedFixture(
                    previous.node(),
                    command.getId(),
                    attempt.getId(),
                    lease.rawToken(),
                    attempt.getAttemptNumber(),
                    attempt.getClaimedAt(),
                    attempt.getLeaseExpiresAt(),
                    command.getExpiresAt());
        });
    }
    // ========================================================
    // H. Assertion helpers
    // ========================================================

    private void assertRecovered(ClaimedFixture fixture) {

        var command = loadCommand(
                fixture.commandId());

        var attempt = loadAttempt(
                fixture.attemptId());

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus());

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                attempt.getStatus());

        assertNull(command.getCompletedAt());

        assertNotNull(attempt.getFinishedAt());

        assertFalse(
                attempt.getFinishedAt()
                        .isBefore(fixture.leaseExpiresAt()));

        assertEquals(
                attempt.getFinishedAt().plusSeconds(2),
                command.getAvailableAt());

        assertEquals(
                1,
                command.getAttemptCount());

        assertEquals(
                1L,
                countAttempts(fixture.commandId()));
    }

    private void assertStillClaimed(ClaimedFixture fixture) {

        assertEquals(
                CommandStatus.CLAIMED,
                loadCommand(fixture.commandId())
                        .getStatus());

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                loadAttempt(fixture.attemptId())
                        .getStatus());
    }

        // ========================================================
    // Stale-result fencing across execution attempts
    // ========================================================

    @Test
    void shouldRejectOldFailureWhileRetryIsPending() {

        var first = createClaimedCommand();

        clock.setTime(first.leaseExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        first.attemptId()
                )
        );

        var originalCommand =
                loadCommand(first.commandId());

        var originalAttempt =
                loadAttempt(first.attemptId());

        assertThrows(
                CommandResultRejectedException.class,
                () -> report(
                        first,
                        failedRequest(first)
                )
        );

        assertRecoveryStateUnchanged(
                originalCommand,
                originalAttempt
        );

        assertEquals(
                CommandStatus.PENDING,
                loadCommand(first.commandId())
                        .getStatus()
        );

        assertEquals(
                1L,
                countAttempts(first.commandId())
        );
    }

    @Test
    void shouldRejectOldResultAfterNewAttemptSucceeds() {

        var first = createClaimedCommand();

        clock.setTime(first.leaseExpiresAt());

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                recovery.recoverExpiredLease(
                        first.attemptId()
                )
        );

        var second = claimScheduledRetry(first);

        clock.advance(Duration.ofSeconds(1));

        var acceptedRequest = successRequest(second);

        var acceptedResponse = report(
                second,
                acceptedRequest
        );

        var completedCommand =
                loadCommand(second.commandId());

        var completedAttempt =
                loadAttempt(second.attemptId());

        var historicalAttempt =
                loadAttempt(first.attemptId());

        // Neither a late success nor a late failure from
        // the expired execution may overwrite attempt 2.

        assertThrows(
                CommandResultRejectedException.class,
                () -> report(
                        first,
                        successRequest(first)
                )
        );

        assertThrows(
                CommandResultRejectedException.class,
                () -> report(
                        first,
                        failedRequest(first)
                )
        );

        assertRecoveryStateUnchanged(
                completedCommand,
                completedAttempt
        );

        assertRecoveryStateUnchanged(
                completedCommand,
                historicalAttempt
        );

        assertEquals(
                CommandStatus.SUCCEEDED,
                loadCommand(second.commandId())
                        .getStatus()
        );

        // A valid replay from attempt 2 must still work.

        var replay = report(
                second,
                acceptedRequest
        );

        assertTrue(replay.idempotentReplay());

        assertEquals(
                acceptedResponse.finishedAt(),
                replay.finishedAt()
        );

        assertRecoveryStateUnchanged(
                completedCommand,
                completedAttempt
        );

        assertEquals(
                2L,
                countAttempts(second.commandId())
        );
    }

    @Test
    void shouldRejectOldLeaseTokenForCurrentAttempt() {

        var first = createClaimedCommand();

        clock.setTime(first.leaseExpiresAt());

        recovery.recoverExpiredLease(
                first.attemptId()
        );

        var second = claimScheduledRetry(first);

        clock.advance(Duration.ofSeconds(1));

        var originalCommand =
                loadCommand(second.commandId());

        var originalAttempt =
                loadAttempt(second.attemptId());

        // Current attempt identity combined with the
        // previous execution attempt's lease token.

        var invalidRequest = new CommandResultRequest(
                second.attemptId(),
                second.node().registrationEpoch(),
                first.leaseToken(),
                CommandAttemptStatus.SUCCEEDED,
                objectMapper.createObjectNode()
                        .put("acknowledged", true),
                null,
                null
        );

        assertThrows(
                CommandResultRejectedException.class,
                () -> report(
                        second,
                        invalidRequest
                )
        );

        assertRecoveryStateUnchanged(
                originalCommand,
                originalAttempt
        );

        // The genuine current attempt can still complete.

        var accepted = report(
                second,
                successRequest(second)
        );

        assertEquals(
                CommandStatus.SUCCEEDED,
                accepted.commandStatus()
        );

        assertFalse(
                accepted.idempotentReplay()
        );
    }

    @Test
    void shouldIgnoreOldRecoveryCandidateAfterNewClaim() {

        var first = createClaimedCommand();

        clock.setTime(first.leaseExpiresAt());

        recovery.recoverExpiredLease(
                first.attemptId()
        );

        var second = claimScheduledRetry(first);

        var originalCommand =
                loadCommand(second.commandId());

        var currentAttempt =
                loadAttempt(second.attemptId());

        var historicalAttempt =
                loadAttempt(first.attemptId());

        // A delayed scheduler worker discovers the
        // already recovered first attempt again.

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                recovery.recoverExpiredLease(
                        first.attemptId()
                )
        );

        assertRecoveryStateUnchanged(
                originalCommand,
                currentAttempt
        );

        assertRecoveryStateUnchanged(
                originalCommand,
                historicalAttempt
        );

        assertEquals(
                CommandStatus.CLAIMED,
                loadCommand(second.commandId())
                        .getStatus()
        );

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                loadAttempt(second.attemptId())
                        .getStatus()
        );

        assertEquals(
                2L,
                countAttempts(second.commandId())
        );
    }

    @Test
    void shouldRejectLateResultAfterRetryBudgetExhaustion() {

        var first = createClaimedCommand();

        var current = first;

        int maxAttempts =
                loadCommand(first.commandId())
                        .getMaxAttempts();

        while (current.attemptNumber() < maxAttempts) {

            clock.setTime(current.leaseExpiresAt());

            assertEquals(
                    CommandRecoveryOutcome.RETRY_SCHEDULED,
                    recovery.recoverExpiredLease(
                            current.attemptId()
                    )
            );

            current = claimScheduledRetry(current);
        }

        var finalAttempt = current;

        clock.setTime(
                finalAttempt.leaseExpiresAt()
        );

        assertEquals(
                CommandRecoveryOutcome.RETRY_EXHAUSTED,
                recovery.recoverExpiredLease(
                        finalAttempt.attemptId()
                )
        );

        var failedCommand =
                loadCommand(first.commandId());

        var expiredFinalAttempt =
                loadAttempt(finalAttempt.attemptId());

        var expiredFirstAttempt =
                loadAttempt(first.attemptId());

        assertEquals(
                CommandStatus.FAILED,
                failedCommand.getStatus()
        );

        assertThrows(
                CommandResultRejectedException.class,
                () -> report(
                        first,
                        successRequest(first)
                )
        );

        assertThrows(
                CommandResultRejectedException.class,
                () -> report(
                        finalAttempt,
                        successRequest(finalAttempt)
                )
        );

        assertThrows(
                CommandResultRejectedException.class,
                () -> report(
                        finalAttempt,
                        failedRequest(finalAttempt)
                )
        );

        assertRecoveryStateUnchanged(
                failedCommand,
                expiredFinalAttempt
        );

        assertRecoveryStateUnchanged(
                failedCommand,
                expiredFirstAttempt
        );

        assertEquals(
                (long) maxAttempts,
                countAttempts(first.commandId())
        );

        assertFalse(
                loadCommand(first.commandId())
                        .hasRemainingAttempts()
        );
    }

    // ========================================================
    // Durable state preservation assertion helper
    // ========================================================

    private void assertRecoveryStateUnchanged(
            Command originalCommand,
            CommandAttempt originalAttempt
    ) {

        var command =
                loadCommand(originalCommand.getId());

        var attempt =
                loadAttempt(originalAttempt.getId());

        assertAll(

                () -> assertEquals(
                        originalCommand.getStatus(),
                        command.getStatus()
                ),

                () -> assertEquals(
                        originalCommand.getVersion(),
                        command.getVersion()
                ),

                () -> assertEquals(
                        originalCommand.getAttemptCount(),
                        command.getAttemptCount()
                ),

                () -> assertEquals(
                        originalCommand.getAvailableAt(),
                        command.getAvailableAt()
                ),

                () -> assertEquals(
                        originalCommand.getUpdatedAt(),
                        command.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalCommand.getCompletedAt(),
                        command.getCompletedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getStatus(),
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        originalAttempt.getVersion(),
                        attempt.getVersion()
                ),

                () -> assertEquals(
                        originalAttempt.getUpdatedAt(),
                        attempt.getUpdatedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getFinishedAt(),
                        attempt.getFinishedAt()
                ),

                () -> assertEquals(
                        originalAttempt.getResult(),
                        attempt.getResult()
                ),

                () -> assertEquals(
                        originalAttempt.getErrorCode(),
                        attempt.getErrorCode()
                ),

                () -> assertEquals(
                        originalAttempt.getErrorMessage(),
                        attempt.getErrorMessage()
                )
        );
    }
}