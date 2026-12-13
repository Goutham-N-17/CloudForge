package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;

import com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate;
import com.cloudforge.controlplane.command.dto.CommandRecoveryCycleResult;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandRecoveryEngineTest {

    private static final Instant NOW =
            Instant.parse(
                    "2026-12-13T09:00:00.123456Z"
            );

    private CommandRecoveryCandidateService candidates;

    private CommandRecoveryTransaction recovery;

    private PendingCommandExpirationTransaction expiration;

    private CommandRecoveryProperties properties;

    private Clock clock;

    private CommandRecoveryEngine engine;

    @BeforeEach
    void setUp() {

        candidates =
                mock(CommandRecoveryCandidateService.class);

        recovery =
                mock(CommandRecoveryTransaction.class);

        expiration =
                mock(PendingCommandExpirationTransaction.class);

        properties = new CommandRecoveryProperties();

        properties.setBatchSize(2);

        properties.setMaxBatchesPerCycle(1);

        clock = mock(Clock.class);

        when(clock.instant()).thenReturn(NOW);

        engine = new CommandRecoveryEngine(
                candidates,
                recovery,
                expiration,
                properties,
                clock
        );
    }

    private CommandRecoveryCandidate candidate(
            long secondsBeforeNow
    ) {

        return new CommandRecoveryCandidate(

                UUID.randomUUID(),

                NOW.minusSeconds(secondsBeforeNow)
        );
    }

    // ========================================================
    // A. Basic processing
    // ========================================================

    @Test
    void shouldPerformEmptyRecoveryCycle() {

        var result = engine.runOnce();

        assertEquals(0, result.totalCandidates());

        assertEquals(1, result.leaseBatches());

        assertEquals(1, result.pendingBatches());

        assertFalse(result.hasFailures());

        verifyNoInteractions(recovery, expiration);
    }

    @Test
    void shouldSkipProcessingWhenDisabled() {

        properties.setEnabled(false);

        var result = engine.runOnce();

        assertEquals(0, result.totalCandidates());

        assertEquals(0, result.leaseBatches());

        assertEquals(0, result.pendingBatches());

        verifyNoInteractions(
                candidates,
                recovery,
                expiration
        );
    }

    @Test
    void shouldProcessBothRecoveryCategories() {

        var lease = candidate(10);

        var pending = candidate(5);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(lease));

        when(candidates.findExpiredPendingPage(
                NOW, 2, null
        )).thenReturn(List.of(pending));

        when(recovery.recoverExpiredLease(
                lease.id()
        )).thenReturn(
                CommandRecoveryOutcome.RETRY_SCHEDULED
        );

        when(expiration.expirePendingCommand(
                pending.id()
        )).thenReturn(
                CommandRecoveryOutcome.COMMAND_EXPIRED
        );

        var result = engine.runOnce();

        assertEquals(2, result.totalCandidates());

        assertEquals(1, result.leaseCandidates());

        assertEquals(1, result.pendingCandidates());

        assertEquals(2, result.stateChanges());

        assertEquals(
                1,
                result.count(
                        CommandRecoveryOutcome.RETRY_SCHEDULED
                )
        );

        assertEquals(
                1,
                result.count(
                        CommandRecoveryOutcome.COMMAND_EXPIRED
                )
        );

        assertFalse(result.hasFailures());
    }

    @Test
    void shouldCountUnchangedAndMissingCandidates() {

        var first = candidate(10);

        var second = candidate(5);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(recovery.recoverExpiredLease(first.id()))
                .thenReturn(CommandRecoveryOutcome.UNCHANGED);

        when(recovery.recoverExpiredLease(second.id()))
                .thenReturn(CommandRecoveryOutcome.NOT_FOUND);

        var result = engine.runOnce();

        assertEquals(2, result.totalCandidates());

        assertEquals(0, result.stateChanges());

        assertEquals(
                1,
                result.count(
                        CommandRecoveryOutcome.UNCHANGED
                )
        );

        assertEquals(
                1,
                result.count(
                        CommandRecoveryOutcome.NOT_FOUND
                )
        );
    }

    // ========================================================
    // B. Failure isolation
    // ========================================================

    @Test
    void shouldContinueAfterIndividualCandidateFailure() {

        var first = candidate(10);

        var second = candidate(5);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(recovery.recoverExpiredLease(first.id()))
                .thenThrow(
                        new IllegalStateException("Failure")
                );

        when(recovery.recoverExpiredLease(second.id()))
                .thenReturn(
                        CommandRecoveryOutcome.RETRY_SCHEDULED
                );

        var result = engine.runOnce();

        assertEquals(2, result.totalCandidates());

        assertEquals(1, result.processingFailures());

        assertEquals(1, result.stateChanges());

        assertTrue(result.hasFailures());

        verify(recovery)
                .recoverExpiredLease(second.id());
    }

    @Test
    void shouldProcessPendingDespiteLeaseDiscoveryFailure() {

        var pending = candidate(5);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenThrow(
                new IllegalStateException("Query failed")
        );

        when(candidates.findExpiredPendingPage(
                NOW, 2, null
        )).thenReturn(List.of(pending));

        when(expiration.expirePendingCommand(
                pending.id()
        )).thenReturn(
                CommandRecoveryOutcome.COMMAND_EXPIRED
        );

        var result = engine.runOnce();

        assertEquals(1, result.discoveryFailures());

        assertEquals(1, result.pendingCandidates());

        assertEquals(1, result.stateChanges());
    }

    @Test
    void shouldCountNullRecoveryOutcomeAsFailure() {

        var lease = candidate(10);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(lease));

        when(recovery.recoverExpiredLease(lease.id()))
                .thenReturn(null);

        var result = engine.runOnce();

        assertEquals(1, result.processingFailures());

        assertEquals(0, result.stateChanges());
    }

    @Test
    void shouldRejectOversizedCandidatePage() {

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(
                List.of(
                        candidate(10),
                        candidate(5),
                        candidate(1)
                )
        );

        var result = engine.runOnce();

        assertEquals(1, result.discoveryFailures());

        assertEquals(0, result.leaseCandidates());

        verifyNoInteractions(recovery);
    }

    // ========================================================
    // C. Fair bounded pagination
    // ========================================================

    @Test
    void shouldRetainLeaseCursorAcrossCycles() {

        var first = candidate(10);

        var second = candidate(5);

        var third = candidate(1);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(candidates.findExpiredLeasePage(
                NOW, 2, second
        )).thenReturn(List.of(third));

        when(recovery.recoverExpiredLease(any(UUID.class)))
                .thenReturn(
                        CommandRecoveryOutcome.RETRY_SCHEDULED
                );

        assertEquals(
                2,
                engine.runOnce().leaseCandidates()
        );

        assertEquals(
                1,
                engine.runOnce().leaseCandidates()
        );

        verify(recovery)
                .recoverExpiredLease(third.id());
    }

    @Test
    void shouldRetainPendingCursorAcrossCycles() {

        var first = candidate(10);

        var second = candidate(5);

        when(candidates.findExpiredPendingPage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(candidates.findExpiredPendingPage(
                NOW, 2, second
        )).thenReturn(List.of());

        when(expiration.expirePendingCommand(any(UUID.class)))
                .thenReturn(
                        CommandRecoveryOutcome.COMMAND_EXPIRED
                );

        engine.runOnce();

        engine.runOnce();

        verify(candidates).findExpiredPendingPage(
                NOW, 2, second
        );
    }

    @Test
    void shouldAdvanceCursorDespiteCandidateFailure() {

        var first = candidate(10);

        var second = candidate(5);

        var third = candidate(1);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(candidates.findExpiredLeasePage(
                NOW, 2, second
        )).thenReturn(List.of(third));

        when(recovery.recoverExpiredLease(first.id()))
                .thenThrow(new IllegalStateException());

        when(recovery.recoverExpiredLease(second.id()))
                .thenThrow(new IllegalStateException());

        when(recovery.recoverExpiredLease(third.id()))
                .thenReturn(
                        CommandRecoveryOutcome.RETRY_SCHEDULED
                );

        assertEquals(
                2,
                engine.runOnce().processingFailures()
        );

        assertEquals(
                1,
                engine.runOnce().stateChanges()
        );

        verify(recovery)
                .recoverExpiredLease(third.id());
    }

    @Test
    void shouldResetCursorAfterShortPage() {

        var lease = candidate(10);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(lease));

        when(recovery.recoverExpiredLease(lease.id()))
                .thenReturn(
                        CommandRecoveryOutcome.UNCHANGED
                );

        engine.runOnce();

        engine.runOnce();

        verify(candidates, times(2))
                .findExpiredLeasePage(NOW, 2, null);
    }

    @Test
    void shouldResetCursorAfterEmptyPage() {

        var first = candidate(10);

        var second = candidate(5);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(candidates.findExpiredLeasePage(
                NOW, 2, second
        )).thenReturn(List.of());

        when(recovery.recoverExpiredLease(any(UUID.class)))
                .thenReturn(
                        CommandRecoveryOutcome.UNCHANGED
                );

        engine.runOnce();

        engine.runOnce();

        engine.runOnce();

        verify(candidates, times(2))
                .findExpiredLeasePage(NOW, 2, null);

        verify(candidates)
                .findExpiredLeasePage(NOW, 2, second);
    }

    @Test
    void shouldRetainFixedCutoffAcrossCycles() {

        var first = candidate(10);

        var second = candidate(5);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(recovery.recoverExpiredLease(any(UUID.class)))
                .thenReturn(
                        CommandRecoveryOutcome.UNCHANGED
                );

        engine.runOnce();

        when(clock.instant())
                .thenReturn(NOW.plusSeconds(5));

        engine.runOnce();

        verify(candidates).findExpiredLeasePage(
                NOW, 2, second
        );

        verify(candidates).findExpiredPendingPage(
                NOW.plusSeconds(5), 2, null
        );
    }

    @Test
    void shouldResumeCursorAfterDiscoveryFailure() {

        var first = candidate(10);

        var second = candidate(5);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(recovery.recoverExpiredLease(any(UUID.class)))
                .thenReturn(
                        CommandRecoveryOutcome.UNCHANGED
                );

        when(candidates.findExpiredLeasePage(
                NOW, 2, second
        )).thenThrow(
                new IllegalStateException()
        ).thenReturn(List.of());

        engine.runOnce();

        assertEquals(
                1,
                engine.runOnce().discoveryFailures()
        );

        assertEquals(
                0,
                engine.runOnce().discoveryFailures()
        );

        verify(candidates, times(2))
                .findExpiredLeasePage(NOW, 2, second);
    }

    @Test
    void shouldResetScanWhenClockMovesBackward() {

        var first = candidate(10);

        var second = candidate(5);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(recovery.recoverExpiredLease(any(UUID.class)))
                .thenReturn(
                        CommandRecoveryOutcome.UNCHANGED
                );

        engine.runOnce();

        Instant earlier = NOW.minusSeconds(30);

        when(clock.instant()).thenReturn(earlier);

        engine.runOnce();

        verify(candidates).findExpiredLeasePage(
                earlier, 2, null
        );
    }

    @Test
    void shouldEnforceMaximumBatchesPerCategory() {

        properties.setMaxBatchesPerCycle(2);

        var first = candidate(10);

        var second = candidate(8);

        var third = candidate(5);

        var fourth = candidate(1);

        when(candidates.findExpiredLeasePage(
                NOW, 2, null
        )).thenReturn(List.of(first, second));

        when(candidates.findExpiredLeasePage(
                NOW, 2, second
        )).thenReturn(List.of(third, fourth));

        when(recovery.recoverExpiredLease(any(UUID.class)))
                .thenReturn(
                        CommandRecoveryOutcome.UNCHANGED
                );

        var result = engine.runOnce();

        assertEquals(2, result.leaseBatches());

        assertEquals(4, result.leaseCandidates());

        verify(candidates, never())
                .findExpiredLeasePage(NOW, 2, fourth);
    }

    // ========================================================
    // D. Configuration validation
    // ========================================================

    @Test
    void shouldProvideDefaultConfiguration() {

        var defaults =
                new CommandRecoveryProperties();

        assertTrue(defaults.isEnabled());

        assertEquals(5000, defaults.getIntervalMs());

        assertEquals(5000, defaults.getInitialDelayMs());

        assertEquals(100, defaults.getBatchSize());

        assertEquals(
                10,
                defaults.getMaxBatchesPerCycle()
        );
    }

    @Test
    void shouldRejectInvalidConfiguration() {

        assertAll(

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> properties.setIntervalMs(0)
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> properties.setInitialDelayMs(-1)
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> properties.setBatchSize(0)
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> properties.setBatchSize(1001)
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> properties.setMaxBatchesPerCycle(0)
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> properties.setMaxBatchesPerCycle(101)
                )
        );
    }

    // ========================================================
    // E. Statistics contracts
    // ========================================================

    @Test
    void shouldExposeImmutableOutcomeStatistics() {

        var result = new CommandRecoveryCycleResult(

                NOW,

                1,

                0,

                1,

                0,

                0,

                0,

                Map.of(
                        CommandRecoveryOutcome.RETRY_SCHEDULED,
                        1
                )
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.outcomes().clear()
        );
    }

    @Test
    void shouldRejectInconsistentCandidateAccounting() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandRecoveryCycleResult(

                        NOW,

                        2,

                        0,

                        1,

                        0,

                        0,

                        0,

                        Map.of(
                                CommandRecoveryOutcome.RETRY_SCHEDULED,
                                1
                        )
                )
        );
    }
}