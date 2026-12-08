package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandLifecycleCoordinatorTest {

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final Instant NOW =
            Instant.parse("2026-12-08T09:00:00.123456Z");

    private static final Instant DEADLINE =
            NOW.plusSeconds(300);

    private static final Duration LEASE =
            Duration.ofSeconds(30);

    private static final Duration RETRY_DELAY =
            Duration.ofSeconds(5);

    private static final String LEASE_HASH =
            "a".repeat(64);

    private final CommandLifecycleCoordinator coordinator =
            new CommandLifecycleCoordinator();

    // ========================================================
    // Test fixtures
    // ========================================================

    private Command newCommand(int maxAttempts) {

        return Command.createPending(
                UUID.randomUUID(),
                UUID.randomUUID(),
                CommandType.NO_OP,
                MAPPER.createObjectNode()
                        .put("message", "Coordinator test"),
                1,
                UUID.randomUUID(),
                0,
                maxAttempts,
                NOW,
                DEADLINE,
                NOW
        );
    }

    private CommandAttempt claim(
            Command command,
            Instant time
    ) {

        return coordinator.claim(
                command,
                UUID.randomUUID(),
                1L,
                LEASE_HASH,
                LEASE,
                time
        );
    }

    private JsonNode successResult() {

        return MAPPER.createObjectNode()
                .put("acknowledged", true);
    }

    private void fail(
            Command command,
            CommandAttempt attempt,
            boolean safeToRetry,
            Instant time
    ) {

        coordinator.fail(
                command,
                attempt,
                "EXECUTION_FAILED",
                "Execution failed",
                null,
                safeToRetry,
                RETRY_DELAY,
                time
        );
    }

    // ========================================================
    // A. Coordinated claim
    // ========================================================

    @Test
    void shouldClaimCommandAndAllocateAttempt() {

        Command command = newCommand(3);

        UUID attemptId = UUID.randomUUID();

        CommandAttempt attempt = coordinator.claim(
                command,
                attemptId,
                1L,
                LEASE_HASH,
                LEASE,
                NOW
        );

        assertEquals(
                CommandStatus.CLAIMED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                attempt.getStatus()
        );

        assertEquals(1, command.getAttemptCount());

        assertEquals(1, attempt.getAttemptNumber());

        assertEquals(attemptId, attempt.getId());

        assertEquals(
                command.getId(),
                attempt.getCommandId()
        );

        assertEquals(
                1L,
                attempt.getRegistrationEpoch()
        );

        assertEquals(
                LEASE_HASH,
                attempt.getLeaseTokenHash()
        );

        assertEquals(
                NOW,
                attempt.getClaimedAt()
        );

        assertEquals(
                NOW.plusSeconds(30),
                attempt.getLeaseExpiresAt()
        );
    }

    @Test
    void shouldCapLeaseAtCommandDeadline() {

        Command command = newCommand(3);

        Instant claimTime = DEADLINE.minusSeconds(10);

        CommandAttempt attempt =
                claim(command, claimTime);

        assertEquals(
                DEADLINE,
                attempt.getLeaseExpiresAt()
        );

        assertEquals(
                Duration.ofSeconds(10),
                Duration.between(
                        attempt.getClaimedAt(),
                        attempt.getLeaseExpiresAt()
                )
        );
    }

    @Test
    void shouldAllowClaimOneMicrosecondBeforeDeadline() {

        Command command = newCommand(3);

        CommandAttempt attempt = claim(
                command,
                DEADLINE.minusNanos(1000)
        );

        assertEquals(
                DEADLINE,
                attempt.getLeaseExpiresAt()
        );

        assertEquals(
                CommandStatus.CLAIMED,
                command.getStatus()
        );
    }

    @Test
    void shouldRejectClaimAtDeadlineWithoutMutation() {

        Command command = newCommand(3);

        CommandSnapshot before = snapshot(command);

        assertThrows(
                IllegalStateException.class,
                () -> claim(command, DEADLINE)
        );

        assertEquals(before, snapshot(command));
    }

    @Test
    void shouldRejectDuplicateClaimWithoutMutation() {

        Command command = newCommand(3);

        claim(command, NOW);

        CommandSnapshot before = snapshot(command);

        assertThrows(
                IllegalStateException.class,
                () -> claim(
                        command,
                        NOW.plusSeconds(1)
                )
        );

        assertEquals(before, snapshot(command));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, -30})
    void shouldRejectInvalidLeaseDuration(
            long seconds
    ) {

        Command command = newCommand(3);

        CommandSnapshot before = snapshot(command);

        assertThrows(
                IllegalArgumentException.class,
                () -> coordinator.claim(
                        command,
                        UUID.randomUUID(),
                        1L,
                        LEASE_HASH,
                        Duration.ofSeconds(seconds),
                        NOW
                )
        );

        assertEquals(before, snapshot(command));
    }

    @Test
    void shouldRejectSubMicrosecondLease() {

        Command command = newCommand(3);

        CommandSnapshot before = snapshot(command);

        assertThrows(
                IllegalArgumentException.class,
                () -> coordinator.claim(
                        command,
                        UUID.randomUUID(),
                        1L,
                        LEASE_HASH,
                        Duration.ofNanos(999),
                        NOW
                )
        );

        assertEquals(before, snapshot(command));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void shouldRejectInvalidRegistrationEpoch(
            long epoch
    ) {

        Command command = newCommand(3);

        CommandSnapshot before = snapshot(command);

        assertThrows(
                IllegalArgumentException.class,
                () -> coordinator.claim(
                        command,
                        UUID.randomUUID(),
                        epoch,
                        LEASE_HASH,
                        LEASE,
                        NOW
                )
        );

        assertEquals(before, snapshot(command));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "invalid",
            "ABCDEF"
    })
    void shouldRejectInvalidLeaseHash(
            String hash
    ) {

        Command command = newCommand(3);

        CommandSnapshot before = snapshot(command);

        assertThrows(
                IllegalArgumentException.class,
                () -> coordinator.claim(
                        command,
                        UUID.randomUUID(),
                        1L,
                        hash,
                        LEASE,
                        NOW
                )
        );

        assertEquals(before, snapshot(command));
    }

    @Test
    void shouldRejectNullAttemptIdentity() {

        Command command = newCommand(3);

        CommandSnapshot before = snapshot(command);

        assertThrows(
                NullPointerException.class,
                () -> coordinator.claim(
                        command,
                        null,
                        1L,
                        LEASE_HASH,
                        LEASE,
                        NOW
                )
        );

        assertEquals(before, snapshot(command));
    }

    // ========================================================
    // B. Coordinated success
    // ========================================================

    @Test
    void shouldCompleteBothEntitiesSuccessfully() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        Instant completedAt = NOW.plusSeconds(5);

        JsonNode result = successResult();

        coordinator.succeed(
                command,
                attempt,
                result,
                completedAt
        );

        assertEquals(
                CommandStatus.SUCCEEDED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.SUCCEEDED,
                attempt.getStatus()
        );

        assertEquals(
                completedAt,
                command.getCompletedAt()
        );

        assertEquals(
                completedAt,
                attempt.getFinishedAt()
        );

        assertEquals(
                result,
                attempt.getResult()
        );

        assertEquals(1, command.getAttemptCount());
    }

    @Test
    void shouldRejectInvalidSuccessResultWithoutMutation() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> coordinator.succeed(
                        command,
                        attempt,
                        MAPPER.createArrayNode(),
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {30, 31, 60})
    void shouldRejectLateSuccessWithoutMutation(
            long seconds
    ) {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.succeed(
                        command,
                        attempt,
                        successResult(),
                        NOW.plusSeconds(seconds)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    @Test
    void shouldRejectDuplicateSuccessfulResult() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        coordinator.succeed(
                command,
                attempt,
                successResult(),
                NOW.plusSeconds(5)
        );

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.succeed(
                        command,
                        attempt,
                        successResult(),
                        NOW.plusSeconds(6)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    // ========================================================
    // C. Failure and retry
    // ========================================================

    @Test
    void shouldScheduleSafeRetryAfterFailure() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        fail(
                command,
                attempt,
                true,
                NOW.plusSeconds(5)
        );

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                attempt.getStatus()
        );

        assertEquals(1, command.getAttemptCount());

        assertEquals(
                NOW.plusSeconds(10),
                command.getAvailableAt()
        );

        assertNull(command.getCompletedAt());
    }

    @Test
    void shouldCompleteCommandWhenRetryIsUnsafe() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        fail(
                command,
                attempt,
                false,
                NOW.plusSeconds(5)
        );

        assertEquals(
                CommandStatus.FAILED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                attempt.getStatus()
        );

        assertEquals(
                NOW.plusSeconds(5),
                command.getCompletedAt()
        );
    }

    @Test
    void shouldFailCommandWhenAttemptBudgetExhausted() {

        Command command = newCommand(1);

        CommandAttempt attempt =
                claim(command, NOW);

        fail(
                command,
                attempt,
                true,
                NOW.plusSeconds(5)
        );

        assertEquals(
                CommandStatus.FAILED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                attempt.getStatus()
        );

        assertFalse(command.hasRemainingAttempts());
    }

    @Test
    void shouldFailCommandWhenRetryReachesDeadline() {

        Command command = newCommand(3);

        CommandAttempt attempt = claim(
                command,
                DEADLINE.minusSeconds(10)
        );

        fail(
                command,
                attempt,
                true,
                DEADLINE.minusSeconds(5)
        );

        assertEquals(
                CommandStatus.FAILED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                attempt.getStatus()
        );
    }

    @Test
    void shouldAllocateNewAttemptAfterRetry() {

        Command command = newCommand(3);

        CommandAttempt first =
                claim(command, NOW);

        fail(
                command,
                first,
                true,
                NOW.plusSeconds(5)
        );

        CommandAttempt second = coordinator.claim(
                command,
                UUID.randomUUID(),
                1L,
                "b".repeat(64),
                LEASE,
                NOW.plusSeconds(10)
        );

        assertEquals(2, second.getAttemptNumber());

        assertEquals(2, command.getAttemptCount());

        assertNotEquals(
                first.getId(),
                second.getId()
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                first.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                second.getStatus()
        );
    }

    @Test
    void shouldCompleteFullRetryLifecycle() {

        Command command = newCommand(3);

        CommandAttempt first =
                claim(command, NOW);

        fail(
                command,
                first,
                true,
                NOW.plusSeconds(5)
        );

        CommandAttempt second = coordinator.claim(
                command,
                UUID.randomUUID(),
                1L,
                "b".repeat(64),
                LEASE,
                NOW.plusSeconds(10)
        );

        fail(
                command,
                second,
                true,
                NOW.plusSeconds(15)
        );

        CommandAttempt third = coordinator.claim(
                command,
                UUID.randomUUID(),
                1L,
                "c".repeat(64),
                LEASE,
                NOW.plusSeconds(20)
        );

        coordinator.succeed(
                command,
                third,
                successResult(),
                NOW.plusSeconds(25)
        );

        assertEquals(3, command.getAttemptCount());

        assertEquals(
                CommandStatus.SUCCEEDED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                first.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                second.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.SUCCEEDED,
                third.getStatus()
        );
    }

    @Test
    void shouldRejectNegativeRetryDelay() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> coordinator.fail(
                        command,
                        attempt,
                        "EXECUTION_FAILED",
                        null,
                        null,
                        true,
                        Duration.ofSeconds(-1),
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    @Test
    void shouldRejectNullRetryDelay() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                NullPointerException.class,
                () -> coordinator.fail(
                        command,
                        attempt,
                        "EXECUTION_FAILED",
                        null,
                        null,
                        true,
                        null,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    @Test
    void shouldRejectInvalidFailureCodeWithoutMutation() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        PairSnapshot before =
                snapshot(command, attempt);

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
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    @Test
    void shouldRejectFailureAtLeaseDeadline() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalStateException.class,
                () -> fail(
                        command,
                        attempt,
                        true,
                        NOW.plusSeconds(30)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    // ========================================================
    // D. Lease expiration and reconciliation
    // ========================================================

    @Test
    void shouldMoveExpiredExecutionToReconciliation() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        coordinator.expireLease(
                command,
                attempt,
                NOW.plusSeconds(30)
        );

        assertEquals(
                CommandStatus.RECONCILING,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                attempt.getStatus()
        );

        assertNull(command.getCompletedAt());

        assertEquals(1, command.getAttemptCount());

        assertFalse(attempt.isActive());
    }

    @Test
    void shouldReconcileEvenWhenAttemptsAreExhausted() {

        Command command = newCommand(1);

        CommandAttempt attempt =
                claim(command, NOW);

        coordinator.expireLease(
                command,
                attempt,
                NOW.plusSeconds(30)
        );

        assertEquals(
                CommandStatus.RECONCILING,
                command.getStatus()
        );

        assertFalse(command.hasRemainingAttempts());

        assertFalse(command.isTerminal());
    }

    @Test
    void shouldRejectPrematureLeaseExpiration() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.expireLease(
                        command,
                        attempt,
                        NOW.plusSeconds(29)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    @Test
    void shouldRejectLateResultAfterReconciliationStarts() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        coordinator.expireLease(
                command,
                attempt,
                NOW.plusSeconds(30)
        );

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.succeed(
                        command,
                        attempt,
                        successResult(),
                        NOW.plusSeconds(31)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    @Test
    void shouldRejectClaimWhileReconciliationRequired() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        coordinator.expireLease(
                command,
                attempt,
                NOW.plusSeconds(30)
        );

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalStateException.class,
                () -> claim(
                        command,
                        NOW.plusSeconds(31)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    // ========================================================
    // E. Cross-entity invariant protection
    // ========================================================

    @Test
    void shouldRejectAttemptBelongingToAnotherCommand() {

        Command first = newCommand(3);

        Command second = newCommand(3);

        CommandAttempt firstAttempt =
                claim(first, NOW);

        CommandAttempt secondAttempt =
                claim(second, NOW);

        PairSnapshot firstBefore =
                snapshot(first, firstAttempt);

        PairSnapshot secondBefore =
                snapshot(second, secondAttempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> coordinator.succeed(
                        first,
                        secondAttempt,
                        successResult(),
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(
                firstBefore,
                snapshot(first, firstAttempt)
        );

        assertEquals(
                secondBefore,
                snapshot(second, secondAttempt)
        );
    }

    @Test
    void shouldRejectHistoricalAttemptNumber() {

        Command command = newCommand(3);

        CommandAttempt first =
                claim(command, NOW);

        fail(
                command,
                first,
                true,
                NOW.plusSeconds(5)
        );

        CommandAttempt current = coordinator.claim(
                command,
                UUID.randomUUID(),
                1L,
                "b".repeat(64),
                LEASE,
                NOW.plusSeconds(10)
        );

        // Simulate an inconsistent stale active object.

        CommandAttempt stale =
                CommandAttempt.createClaimed(
                        UUID.randomUUID(),
                        command.getId(),
                        1,
                        1L,
                        "c".repeat(64),
                        NOW.plusSeconds(10),
                        NOW.plusSeconds(40)
                );

        PairSnapshot currentBefore =
                snapshot(command, current);

        AttemptSnapshot staleBefore =
                snapshot(stale);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.succeed(
                        command,
                        stale,
                        successResult(),
                        NOW.plusSeconds(15)
                )
        );

        assertEquals(
                currentBefore,
                snapshot(command, current)
        );

        assertEquals(staleBefore, snapshot(stale));
    }

    @Test
    void shouldRejectInactiveAttempt() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        // Deliberately inconsistent fixture.

        attempt.markFailed(
                "EXECUTION_FAILED",
                null,
                null,
                NOW.plusSeconds(5)
        );

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.succeed(
                        command,
                        attempt,
                        successResult(),
                        NOW.plusSeconds(6)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    @Test
    void shouldRejectAttemptBeforeCommandAvailability() {

        Command command = newCommand(3);

        command.markClaimed(NOW);

        CommandAttempt invalid =
                CommandAttempt.createClaimed(
                        UUID.randomUUID(),
                        command.getId(),
                        1,
                        1L,
                        LEASE_HASH,
                        NOW.minusSeconds(1),
                        NOW.plusSeconds(30)
                );

        PairSnapshot before =
                snapshot(command, invalid);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.succeed(
                        command,
                        invalid,
                        successResult(),
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(
                before,
                snapshot(command, invalid)
        );
    }

    @Test
    void shouldRejectLeaseBeyondCommandDeadline() {

        Command command = newCommand(3);

        command.markClaimed(NOW);

        CommandAttempt invalid =
                CommandAttempt.createClaimed(
                        UUID.randomUUID(),
                        command.getId(),
                        1,
                        1L,
                        LEASE_HASH,
                        NOW,
                        DEADLINE.plusSeconds(1)
                );

        PairSnapshot before =
                snapshot(command, invalid);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.succeed(
                        command,
                        invalid,
                        successResult(),
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(
                before,
                snapshot(command, invalid)
        );
    }

    @Test
    void shouldRejectBackwardCommandTransitionTime() {

        Command command = newCommand(3);

        CommandAttempt attempt = claim(
                command,
                NOW.plusSeconds(10)
        );

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> coordinator.succeed(
                        command,
                        attempt,
                        successResult(),
                        NOW.plusSeconds(9)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    @Test
    void shouldRejectBackwardAttemptTransitionTime() {

        Command command = newCommand(3);

        command.markClaimed(NOW);

        CommandAttempt attempt =
                CommandAttempt.createClaimed(
                        UUID.randomUUID(),
                        command.getId(),
                        1,
                        1L,
                        LEASE_HASH,
                        NOW.plusSeconds(10),
                        NOW.plusSeconds(40)
                );

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> coordinator.succeed(
                        command,
                        attempt,
                        successResult(),
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    // ========================================================
    // F. Pending command termination
    // ========================================================

    @Test
    void shouldCancelPendingCommand() {

        Command command = newCommand(3);

        coordinator.cancelPending(
                command,
                NOW.plusSeconds(5)
        );

        assertEquals(
                CommandStatus.CANCELLED,
                command.getStatus()
        );

        assertEquals(0, command.getAttemptCount());
    }

    @Test
    void shouldExpirePendingCommand() {

        Command command = newCommand(3);

        coordinator.expirePending(
                command,
                DEADLINE
        );

        assertEquals(
                CommandStatus.EXPIRED,
                command.getStatus()
        );
    }

    @Test
    void shouldRejectPrematureCommandExpiration() {

        Command command = newCommand(3);

        CommandSnapshot before = snapshot(command);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.expirePending(
                        command,
                        DEADLINE.minusNanos(1000)
                )
        );

        assertEquals(before, snapshot(command));
    }

    @Test
    void shouldRejectPendingCancellationOfClaimedCommand() {

        Command command = newCommand(3);

        CommandAttempt attempt =
                claim(command, NOW);

        PairSnapshot before =
                snapshot(command, attempt);

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.cancelPending(
                        command,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(
                before,
                snapshot(command, attempt)
        );
    }

    // ========================================================
    // G. Mutation-protection snapshots
    // ========================================================

    private static CommandSnapshot snapshot(
            Command command
    ) {

        return new CommandSnapshot(
                command.getStatus(),
                command.getAttemptCount(),
                command.getAvailableAt(),
                command.getCompletedAt(),
                command.getUpdatedAt(),
                command.getVersion()
        );
    }

    private static AttemptSnapshot snapshot(
            CommandAttempt attempt
    ) {

        return new AttemptSnapshot(
                attempt.getStatus(),
                attempt.getResult(),
                attempt.getErrorCode(),
                attempt.getErrorMessage(),
                attempt.getFinishedAt(),
                attempt.getUpdatedAt(),
                attempt.getVersion()
        );
    }

    private static PairSnapshot snapshot(
            Command command,
            CommandAttempt attempt
    ) {

        return new PairSnapshot(
                snapshot(command),
                snapshot(attempt)
        );
    }

    private record CommandSnapshot(
            CommandStatus status,
            int attemptCount,
            Instant availableAt,
            Instant completedAt,
            Instant updatedAt,
            long version
    ) {
    }

    private record AttemptSnapshot(
            CommandAttemptStatus status,
            JsonNode result,
            String errorCode,
            String errorMessage,
            Instant finishedAt,
            Instant updatedAt,
            long version
    ) {
    }

    private record PairSnapshot(
            CommandSnapshot command,
            AttemptSnapshot attempt
    ) {
    }
}