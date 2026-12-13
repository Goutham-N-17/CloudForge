package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.command.entity.Command;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandRetrySchedulingPolicyTest {

    private static final Instant NOW =
            Instant.parse(
                    "2026-12-13T08:00:00.123456Z"
            );

    private CommandRetrySafetyPolicy safetyPolicy;

    private CommandRetryBackoffPolicy backoffPolicy;

    private CommandRetrySchedulingPolicy policy;

    private Command command;

    @BeforeEach
    void setUp() {

        safetyPolicy =
                mock(CommandRetrySafetyPolicy.class);

        backoffPolicy =
                spy(new CommandRetryBackoffPolicy());

        command = mock(Command.class);

        policy = new CommandRetrySchedulingPolicy(
                safetyPolicy,
                backoffPolicy
        );

        when(command.getStatus())
                .thenReturn(CommandStatus.RECONCILING);

        when(command.getUpdatedAt())
                .thenReturn(NOW);

        when(command.getCommandType())
                .thenReturn(CommandType.NO_OP);

        when(safetyPolicy.isSafeToRetry(
                CommandType.NO_OP
        )).thenReturn(true);

        when(command.hasRemainingAttempts())
                .thenReturn(true);

        when(command.getAttemptCount())
                .thenReturn(1);

        when(command.getExpiresAt())
                .thenReturn(NOW.plusSeconds(300));

        when(command.canScheduleRetryAt(
                any(Instant.class),
                eq(NOW)
        )).thenReturn(true);
    }

    // ========================================================
    // A. Constructor and input validation
    // ========================================================

    @Test
    void shouldRejectNullSafetyPolicy() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRetrySchedulingPolicy(
                        null,
                        backoffPolicy
                )
        );
    }

    @Test
    void shouldRejectNullBackoffPolicy() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRetrySchedulingPolicy(
                        safetyPolicy,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullCommand() {

        assertThrows(
                NullPointerException.class,
                () -> policy.scheduleAfterLeaseExpiration(
                        null,
                        NOW
                )
        );

        verifyNoInteractions(safetyPolicy, backoffPolicy);
    }

    @Test
    void shouldRejectNullRecoveryTime() {

        assertThrows(
                NullPointerException.class,
                () -> policy.scheduleAfterLeaseExpiration(
                        command,
                        null
                )
        );

        assertNoMutation();
    }

    // ========================================================
    // B. Lifecycle and timestamp validation
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandStatus.class,
            names = "RECONCILING",
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectNonReconcilingCommands(
            CommandStatus status
    ) {

        when(command.getStatus()).thenReturn(status);

        assertThrows(
                IllegalStateException.class,
                () -> policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        assertNoMutation();

        verifyNoInteractions(safetyPolicy, backoffPolicy);
    }

    @Test
    void shouldRejectRecoveryTimeBeforeCommandUpdate() {

        when(command.getUpdatedAt())
                .thenReturn(NOW.plusSeconds(1));

        assertThrows(
                IllegalStateException.class,
                () -> policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldNormalizeRecoveryTimestamp() {

        Instant original = NOW.plusNanos(999);

        Instant normalized =
                original.truncatedTo(ChronoUnit.MICROS);

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                policy.scheduleAfterLeaseExpiration(
                        command,
                        original
                )
        );

        verify(command).scheduleRetry(
                normalized.plusSeconds(2),
                normalized
        );
    }

    // ========================================================
    // C. Unsafe execution outcomes
    // ========================================================

    @Test
    void shouldRequireReconciliationForUnsafeCommand() {

        when(safetyPolicy.isSafeToRetry(
                CommandType.NO_OP
        )).thenReturn(false);

        assertEquals(
                CommandRecoveryOutcome.RECONCILIATION_REQUIRED,
                policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        assertNoMutation();

        verifyNoInteractions(backoffPolicy);
    }

    @Test
    void shouldPreserveUnsafeCommandWithExhaustedBudget() {

        when(safetyPolicy.isSafeToRetry(
                CommandType.NO_OP
        )).thenReturn(false);

        when(command.hasRemainingAttempts())
                .thenReturn(false);

        assertEquals(
                CommandRecoveryOutcome.RECONCILIATION_REQUIRED,
                policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        assertNoMutation();

        verify(command, never()).hasRemainingAttempts();

        verifyNoInteractions(backoffPolicy);
    }

    @Test
    void shouldPreserveUnsafeCommandAfterDeadline() {

        when(safetyPolicy.isSafeToRetry(
                CommandType.NO_OP
        )).thenReturn(false);

        when(command.getExpiresAt())
                .thenReturn(NOW.minusSeconds(1));

        assertEquals(
                CommandRecoveryOutcome.RECONCILIATION_REQUIRED,
                policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        assertNoMutation();
    }

    // ========================================================
    // D. Exhausted attempt budget
    // ========================================================

    @Test
    void shouldFailCommandWhenAttemptBudgetIsExhausted() {

        when(command.hasRemainingAttempts())
                .thenReturn(false);

        assertEquals(
                CommandRecoveryOutcome.RETRY_EXHAUSTED,
                policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        verify(command).markFailed(NOW);

        verify(command, never()).scheduleRetry(
                any(Instant.class),
                any(Instant.class)
        );

        verifyNoInteractions(backoffPolicy);
    }

    // ========================================================
    // E. Retry deadline boundaries
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "-1, RETRY_DEADLINE_EXCEEDED",
            "0, RETRY_DEADLINE_EXCEEDED",
            "1, RETRY_DEADLINE_EXCEEDED",
            "2, RETRY_DEADLINE_EXCEEDED",
            "3, RETRY_SCHEDULED"
    })
    void shouldEnforceExclusiveRetryDeadline(
            long secondsUntilDeadline,
            CommandRecoveryOutcome expected
    ) {

        when(command.getExpiresAt())
                .thenReturn(
                        NOW.plusSeconds(secondsUntilDeadline)
                );

        assertEquals(
                expected,
                policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        if (expected
                == CommandRecoveryOutcome.RETRY_SCHEDULED) {

            verify(command).scheduleRetry(
                    NOW.plusSeconds(2),
                    NOW
            );

            verify(command, never())
                    .markFailed(any(Instant.class));

        } else {

            verify(command).markFailed(NOW);

            verify(command, never()).scheduleRetry(
                    any(Instant.class),
                    any(Instant.class)
            );
        }
    }

    @Test
    void shouldPermitRetryOneMicrosecondBeforeDeadline() {

        when(command.getExpiresAt())
                .thenReturn(
                        NOW.plusSeconds(2).plusNanos(1000)
                );

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        verify(command).scheduleRetry(
                NOW.plusSeconds(2),
                NOW
        );
    }

    // ========================================================
    // F. Bounded exponential retry scheduling
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "1, 2",
            "2, 4",
            "3, 8",
            "4, 16",
            "5, 32",
            "6, 60",
            "7, 60",
            "8, 60",
            "9, 60"
    })
    void shouldScheduleRetryUsingAttemptCount(
            int attemptCount,
            long expectedDelaySeconds
    ) {

        when(command.getAttemptCount())
                .thenReturn(attemptCount);

        Instant retryAt =
                NOW.plusSeconds(expectedDelaySeconds);

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        verify(backoffPolicy)
                .calculateDelay(attemptCount);

        verify(command).canScheduleRetryAt(
                retryAt,
                NOW
        );

        verify(command).scheduleRetry(
                retryAt,
                NOW
        );

        verify(command, never())
                .markFailed(any(Instant.class));
    }

    @Test
    void shouldNotIncrementAttemptCountWhenScheduling() {

        policy.scheduleAfterLeaseExpiration(
                command,
                NOW
        );

        verify(command, never())
                .markClaimed(any(Instant.class));
    }

    // ========================================================
    // G. Invariant and failure propagation
    // ========================================================

    @Test
    void shouldRejectUnexpectedRetryEligibilityFailure() {

        when(command.canScheduleRetryAt(
                NOW.plusSeconds(2),
                NOW
        )).thenReturn(false);

        assertThrows(
                IllegalStateException.class,
                () -> policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldPropagateInvalidAttemptCount() {

        when(command.getAttemptCount())
                .thenReturn(0);

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.scheduleAfterLeaseExpiration(
                        command,
                        NOW
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldPropagateSchedulingFailure() {

        var failure = new IllegalStateException(
                "Scheduling failed"
        );

        doThrow(failure)
                .when(command)
                .scheduleRetry(
                        NOW.plusSeconds(2),
                        NOW
                );

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> policy.scheduleAfterLeaseExpiration(
                                command,
                                NOW
                        )
                )
        );

        verify(command, never())
                .markFailed(any(Instant.class));
    }

    @Test
    void shouldPropagateTerminalTransitionFailure() {

        when(command.hasRemainingAttempts())
                .thenReturn(false);

        var failure = new IllegalStateException(
                "Terminal transition failed"
        );

        doThrow(failure)
                .when(command)
                .markFailed(NOW);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> policy.scheduleAfterLeaseExpiration(
                                command,
                                NOW
                        )
                )
        );

        verify(command, never()).scheduleRetry(
                any(Instant.class),
                any(Instant.class)
        );
    }

    // ========================================================
    // H. Assertion helper
    // ========================================================

    private void assertNoMutation() {

        verify(command, never())
                .markFailed(any(Instant.class));

        verify(command, never()).scheduleRetry(
                any(Instant.class),
                any(Instant.class)
        );

        verify(command, never())
                .markClaimed(any(Instant.class));
    }
}