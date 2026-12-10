package com.cloudforge.controlplane.command.entity;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandLifecycleTest {

        private static final ObjectMapper MAPPER = new ObjectMapper();

        private static final Instant NOW = Instant.parse("2026-12-08T09:00:00.123456Z");

        private static final Instant DEADLINE = NOW.plusSeconds(300);

        // ========================================================
        // Test fixtures
        // ========================================================

        private Command newCommand(int maxAttempts) {

                return Command.createPending(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                CommandType.NO_OP,
                                MAPPER.createObjectNode()
                                                .put("message", "Lifecycle test"),
                                1,
                                UUID.randomUUID(),
                                0,
                                maxAttempts,
                                NOW,
                                DEADLINE,
                                NOW);
        }

        private Command newClaimedCommand(int maxAttempts) {

                Command command = newCommand(maxAttempts);

                command.markClaimed(NOW);

                return command;
        }

        private Command newReconcilingCommand(
                        int maxAttempts) {

                Command command = newClaimedCommand(maxAttempts);

                command.markReconciling(
                                NOW.plusSeconds(30));

                return command;
        }

        // ========================================================
        // A. Claim transitions
        // ========================================================

        @Test
        void shouldClaimPendingCommand() {

                Command command = newCommand(3);

                Instant claimedAt = NOW.plusSeconds(1);

                int attemptNumber = command.markClaimed(claimedAt);

                assertEquals(1, attemptNumber);

                assertEquals(
                                CommandStatus.CLAIMED,
                                command.getStatus());

                assertEquals(1, command.getAttemptCount());

                assertEquals(claimedAt, command.getUpdatedAt());

                assertNull(command.getCompletedAt());
        }

        @Test
        void shouldClaimAtExactAvailabilityTime() {

                Command command = newCommand(3);

                assertEquals(1, command.markClaimed(NOW));
        }

        @Test
        void shouldRejectClaimAtExactDeadline() {

                Command command = newCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markClaimed(DEADLINE));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectDuplicateClaim() {

                Command command = newClaimedCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markClaimed(
                                                NOW.plusSeconds(1)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectClaimBeforeRetryAvailability() {

                Command command = newClaimedCommand(3);

                command.scheduleRetry(
                                NOW.plusSeconds(20),
                                NOW.plusSeconds(10));

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markClaimed(
                                                NOW.plusSeconds(19)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldAllocateNextAttemptAfterRetry() {

                Command command = newClaimedCommand(3);

                command.scheduleRetry(
                                NOW.plusSeconds(20),
                                NOW.plusSeconds(10));

                int attemptNumber = command.markClaimed(
                                NOW.plusSeconds(20));

                assertEquals(2, attemptNumber);

                assertEquals(2, command.getAttemptCount());

                assertEquals(
                                CommandStatus.CLAIMED,
                                command.getStatus());
        }

        // ========================================================
        // B. Successful and failed completion
        // ========================================================

        @Test
        void shouldCompleteClaimedCommandSuccessfully() {

                Command command = newClaimedCommand(3);

                Instant completedAt = NOW.plusSeconds(5);

                command.markSucceeded(completedAt);

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                command.getStatus());

                assertEquals(
                                completedAt,
                                command.getCompletedAt());

                assertEquals(
                                completedAt,
                                command.getUpdatedAt());

                assertTrue(command.isTerminal());

                assertEquals(1, command.getAttemptCount());
        }

        @Test
        void shouldCompleteClaimedCommandWithFailure() {

                Command command = newClaimedCommand(3);

                Instant completedAt = NOW.plusSeconds(5);

                command.markFailed(completedAt);

                assertEquals(
                                CommandStatus.FAILED,
                                command.getStatus());

                assertEquals(
                                completedAt,
                                command.getCompletedAt());

                assertEquals(
                                completedAt,
                                command.getUpdatedAt());

                assertTrue(command.isTerminal());
        }

        @Test
        void shouldRejectSuccessFromPendingState() {

                Command command = newCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markSucceeded(
                                                NOW.plusSeconds(5)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectFailureFromPendingState() {

                Command command = newCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markFailed(
                                                NOW.plusSeconds(5)));

                assertEquals(before, snapshot(command));
        }

        // ========================================================
        // C. Retry scheduling
        // ========================================================

        @Test
        void shouldScheduleRetryWithoutResettingAttempts() {

                Command command = newClaimedCommand(3);

                Instant retryAt = NOW.plusSeconds(20);

                Instant updatedAt = NOW.plusSeconds(10);

                command.scheduleRetry(retryAt, updatedAt);

                assertEquals(
                                CommandStatus.PENDING,
                                command.getStatus());

                assertEquals(1, command.getAttemptCount());

                assertEquals(
                                retryAt,
                                command.getAvailableAt());

                assertEquals(
                                updatedAt,
                                command.getUpdatedAt());

                assertNull(command.getCompletedAt());
        }

        @Test
        void shouldAllowImmediateRetry() {

                Command command = newClaimedCommand(3);

                Instant time = NOW.plusSeconds(10);

                assertTrue(
                                command.canScheduleRetryAt(time, time));

                command.scheduleRetry(time, time);

                assertEquals(
                                CommandStatus.PENDING,
                                command.getStatus());

                assertEquals(time, command.getAvailableAt());
        }

        @Test
        void shouldRejectRetryWhenAttemptsExhausted() {

                Command command = newClaimedCommand(1);

                Snapshot before = snapshot(command);

                assertFalse(
                                command.canScheduleRetryAt(
                                                NOW.plusSeconds(20),
                                                NOW.plusSeconds(10)));

                assertThrows(
                                IllegalStateException.class,
                                () -> command.scheduleRetry(
                                                NOW.plusSeconds(20),
                                                NOW.plusSeconds(10)));

                assertEquals(before, snapshot(command));
        }

        @ParameterizedTest
        @ValueSource(longs = { 300, 301, 600 })
        void shouldRejectRetryAtOrAfterDeadline(
                        long seconds) {

                Command command = newClaimedCommand(3);

                Snapshot before = snapshot(command);

                Instant retryAt = NOW.plusSeconds(seconds);

                assertFalse(
                                command.canScheduleRetryAt(
                                                retryAt,
                                                NOW.plusSeconds(10)));

                assertThrows(
                                IllegalStateException.class,
                                () -> command.scheduleRetry(
                                                retryAt,
                                                NOW.plusSeconds(10)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldAllowRetryImmediatelyBeforeDeadline() {

                Command command = newClaimedCommand(3);

                Instant retryAt = DEADLINE.minusNanos(1000);

                assertTrue(
                                command.canScheduleRetryAt(
                                                retryAt,
                                                NOW.plusSeconds(10)));

                command.scheduleRetry(
                                retryAt,
                                NOW.plusSeconds(10));

                assertEquals(
                                retryAt,
                                command.getAvailableAt());
        }

        @Test
        void shouldRejectRetryBeforeCurrentTime() {

                Command command = newClaimedCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.scheduleRetry(
                                                NOW.plusSeconds(9),
                                                NOW.plusSeconds(10)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectRetryFromPendingState() {

                Command command = newCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.scheduleRetry(
                                                NOW.plusSeconds(20),
                                                NOW.plusSeconds(10)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldNeverResetAttemptCountAcrossRetries() {

                Command command = newCommand(3);

                assertEquals(1, command.markClaimed(NOW));

                command.scheduleRetry(
                                NOW.plusSeconds(10),
                                NOW.plusSeconds(5));

                assertEquals(
                                2,
                                command.markClaimed(NOW.plusSeconds(10)));

                command.scheduleRetry(
                                NOW.plusSeconds(20),
                                NOW.plusSeconds(15));

                assertEquals(
                                3,
                                command.markClaimed(NOW.plusSeconds(20)));

                assertFalse(command.hasRemainingAttempts());

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.scheduleRetry(
                                                NOW.plusSeconds(30),
                                                NOW.plusSeconds(25)));

                assertEquals(before, snapshot(command));
        }

        // ========================================================
        // D. Reconciliation
        // ========================================================

        @Test
        void shouldMarkClaimedCommandReconciling() {

                Command command = newClaimedCommand(3);

                Instant time = NOW.plusSeconds(30);

                command.markReconciling(time);

                assertEquals(
                                CommandStatus.RECONCILING,
                                command.getStatus());

                assertEquals(time, command.getUpdatedAt());

                assertEquals(1, command.getAttemptCount());

                assertNull(command.getCompletedAt());

                assertFalse(command.isTerminal());
        }

        @Test
        void shouldRejectReconciliationFromPending() {

                Command command = newCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markReconciling(
                                                NOW.plusSeconds(30)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectRepeatedReconciliationTransition() {

                Command command = newReconcilingCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markReconciling(
                                                NOW.plusSeconds(40)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldAllowRetryFromReconciliation() {

                Command command = newReconcilingCommand(3);

                command.scheduleRetry(
                                NOW.plusSeconds(50),
                                NOW.plusSeconds(40));

                assertEquals(
                                CommandStatus.PENDING,
                                command.getStatus());

                assertEquals(1, command.getAttemptCount());

                assertEquals(
                                NOW.plusSeconds(50),
                                command.getAvailableAt());
        }

        @Test
        void shouldAllowConfirmedReconciliationSuccess() {

                Command command = newReconcilingCommand(3);

                command.markSucceeded(
                                NOW.plusSeconds(40));

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                command.getStatus());

                assertTrue(command.isTerminal());
        }

        @Test
        void shouldAllowConfirmedReconciliationFailure() {

                Command command = newReconcilingCommand(3);

                command.markFailed(
                                NOW.plusSeconds(40));

                assertEquals(
                                CommandStatus.FAILED,
                                command.getStatus());

                assertTrue(command.isTerminal());
        }

        @Test
        void shouldAllowReconciliationAfterCommandDeadline() {

                Command command = newReconcilingCommand(3);

                Instant completedAt = DEADLINE.plusSeconds(60);

                command.markSucceeded(completedAt);

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                command.getStatus());

                assertEquals(
                                completedAt,
                                command.getCompletedAt());
        }

        // ========================================================
        // E. Cancellation and expiration
        // ========================================================

        @Test
        void shouldCancelPendingCommand() {

                Command command = newCommand(3);

                Instant time = NOW.plusSeconds(10);

                command.cancel(time);

                assertEquals(
                                CommandStatus.CANCELLED,
                                command.getStatus());

                assertEquals(time, command.getCompletedAt());

                assertEquals(0, command.getAttemptCount());

                assertTrue(command.isTerminal());
        }

        @Test
        void shouldRejectCancellationAtDeadline() {

                Command command = newCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.cancel(DEADLINE));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectCancellationOfClaimedCommand() {

                Command command = newClaimedCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.cancel(
                                                NOW.plusSeconds(10)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldExpirePendingCommandAtExactDeadline() {

                Command command = newCommand(3);

                command.markExpired(DEADLINE);

                assertEquals(
                                CommandStatus.EXPIRED,
                                command.getStatus());

                assertEquals(
                                DEADLINE,
                                command.getCompletedAt());

                assertTrue(command.isTerminal());
        }

        @Test
        void shouldExpirePendingCommandAfterDeadline() {

                Command command = newCommand(3);

                Instant time = DEADLINE.plusSeconds(5);

                command.markExpired(time);

                assertEquals(
                                CommandStatus.EXPIRED,
                                command.getStatus());

                assertEquals(time, command.getCompletedAt());
        }

        @Test
        void shouldRejectPrematureExpiration() {

                Command command = newCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markExpired(
                                                DEADLINE.minusNanos(1000)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectExpirationOfClaimedCommand() {

                Command command = newClaimedCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markExpired(DEADLINE));

                assertEquals(before, snapshot(command));
        }

        // ========================================================
        // F. Terminal state immutability
        // ========================================================

        @ParameterizedTest
        @EnumSource(value = CommandStatus.class, names = {
                        "SUCCEEDED",
                        "FAILED",
                        "CANCELLED",
                        "EXPIRED"
        })
        void shouldRejectEveryMutationOfTerminalCommand(
                        CommandStatus terminalStatus) {

                Command command = newCommand(3);

                switch (terminalStatus) {

                        case SUCCEEDED -> {

                                command.markClaimed(NOW);

                                command.markSucceeded(
                                                NOW.plusSeconds(5));
                        }

                        case FAILED -> {

                                command.markClaimed(NOW);

                                command.markFailed(
                                                NOW.plusSeconds(5));
                        }

                        case CANCELLED ->
                                command.cancel(NOW.plusSeconds(5));

                        case EXPIRED ->
                                command.markExpired(DEADLINE);

                        default ->
                                throw new IllegalArgumentException(
                                                "Expected terminal status");
                }

                Snapshot before = snapshot(command);

                Instant time = DEADLINE.plusSeconds(60);

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markClaimed(time));

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markSucceeded(time));

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markFailed(time));

                assertThrows(
                                IllegalStateException.class,
                                () -> command.scheduleRetry(
                                                time.plusSeconds(1),
                                                time));

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markReconciling(time));

                assertThrows(
                                IllegalStateException.class,
                                () -> command.cancel(time));

                assertThrows(
                                IllegalStateException.class,
                                () -> command.markExpired(time));

                assertEquals(before, snapshot(command));
        }

        // ========================================================
        // G. Timestamp validation
        // ========================================================

        @Test
        void shouldRejectBackwardClaimTimestamp() {

                Command command = newCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalArgumentException.class,
                                () -> command.markClaimed(
                                                NOW.minusSeconds(1)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectBackwardCompletionTimestamp() {

                Command command = newCommand(3);

                command.markClaimed(NOW.plusSeconds(10));

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalArgumentException.class,
                                () -> command.markSucceeded(
                                                NOW.plusSeconds(9)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectBackwardRetryTimestamp() {

                Command command = newCommand(3);

                command.markClaimed(NOW.plusSeconds(10));

                Snapshot before = snapshot(command);

                assertThrows(
                                IllegalArgumentException.class,
                                () -> command.scheduleRetry(
                                                NOW.plusSeconds(20),
                                                NOW.plusSeconds(9)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectNullTransitionTimestamp() {

                Command command = newCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                NullPointerException.class,
                                () -> command.markClaimed(null));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldRejectNullRetryAvailability() {

                Command command = newClaimedCommand(3);

                Snapshot before = snapshot(command);

                assertThrows(
                                NullPointerException.class,
                                () -> command.scheduleRetry(
                                                null,
                                                NOW.plusSeconds(10)));

                assertEquals(before, snapshot(command));
        }

        @Test
        void shouldNormalizeTransitionTimeToMicroseconds() {

                Command command = newCommand(3);

                command.markClaimed(
                                NOW.plusNanos(999));

                assertEquals(NOW, command.getUpdatedAt());

                command.markSucceeded(
                                NOW.plusSeconds(1).plusNanos(999));

                assertEquals(
                                NOW.plusSeconds(1),
                                command.getCompletedAt());
        }

        @Test
        void shouldNotManuallyIncrementJpaVersion() {

                Command command = newCommand(3);

                long initialVersion = command.getVersion();

                command.markClaimed(NOW);

                command.markSucceeded(
                                NOW.plusSeconds(5));

                assertEquals(
                                initialVersion,
                                command.getVersion());
        }

        // ========================================================
        // H. Entity snapshot for mutation protection
        // ========================================================

        private static Snapshot snapshot(Command command) {

                return new Snapshot(
                                command.getStatus(),
                                command.getAttemptCount(),
                                command.getAvailableAt(),
                                command.getCompletedAt(),
                                command.getUpdatedAt(),
                                command.getVersion());
        }

        private record Snapshot(
                        CommandStatus status,
                        int attemptCount,
                        Instant availableAt,
                        Instant completedAt,
                        Instant updatedAt,
                        long version) {
        }

        @Test
        void shouldPreserveInitialAvailabilityDuringCreation() {

                Command command = newCommand(3);

                assertEquals(
                                NOW,
                                command.getInitialAvailableAt());

                assertEquals(
                                command.getInitialAvailableAt(),
                                command.getAvailableAt());
        }

        @Test
        void shouldPreserveInitialAvailabilityAfterRetry() {

                Command command = newClaimedCommand(3);

                Instant initialAvailability = command.getInitialAvailableAt();

                Instant retryAt = NOW.plusSeconds(20);

                command.scheduleRetry(
                                retryAt,
                                NOW.plusSeconds(10));

                assertEquals(
                                initialAvailability,
                                command.getInitialAvailableAt());

                assertEquals(
                                retryAt,
                                command.getAvailableAt());

                assertNotEquals(
                                command.getInitialAvailableAt(),
                                command.getAvailableAt());
        }

        @Test
        void shouldPreserveInitialAvailabilityAcrossMultipleRetries() {

                Command command = newCommand(3);

                Instant initialAvailability = command.getInitialAvailableAt();

                command.markClaimed(NOW);

                command.scheduleRetry(
                                NOW.plusSeconds(20),
                                NOW.plusSeconds(10));

                command.markClaimed(
                                NOW.plusSeconds(20));

                command.scheduleRetry(
                                NOW.plusSeconds(40),
                                NOW.plusSeconds(30));

                command.markClaimed(
                                NOW.plusSeconds(40));

                command.markSucceeded(
                                NOW.plusSeconds(45));

                assertEquals(
                                initialAvailability,
                                command.getInitialAvailableAt());

                assertEquals(
                                NOW.plusSeconds(40),
                                command.getAvailableAt());

                assertEquals(3, command.getAttemptCount());

                assertEquals(
                                CommandStatus.SUCCEEDED,
                                command.getStatus());
        }

}