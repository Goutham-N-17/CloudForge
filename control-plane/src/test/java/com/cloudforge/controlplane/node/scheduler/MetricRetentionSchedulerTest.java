
package com.cloudforge.controlplane.node.scheduler;

import com.cloudforge.controlplane.config.MetricRetentionProperties;
import com.cloudforge.controlplane.node.service.MetricRetentionService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class MetricRetentionSchedulerTest {

    private static final Instant CUTOFF =
            Instant.parse("2026-11-25T07:00:00Z");

    private MetricRetentionService service;

    private MetricRetentionScheduler scheduler;


    @BeforeEach
    void setUp() {

        service = mock(
                MetricRetentionService.class
        );

        scheduler = new MetricRetentionScheduler(
                service,

                new MetricRetentionProperties(
                        true,
                        7,
                        3600000L,
                        1000,
                        3,
                        60000L
                )
        );

        when(service.calculateCutoff())
                .thenReturn(CUTOFF);
    }


    @Test
    void shouldHandleEmptyCleanup() {

        when(service.deleteExpiredBatch(CUTOFF))
                .thenReturn(0);

        var result = scheduler.runOnce();

        assertEquals(CUTOFF, result.cutoff());

        assertEquals(1, result.batches());

        assertEquals(0L, result.deletedRows());

        assertFalse(result.batchLimitReached());

        assertFalse(result.failed());

        verify(service, times(1))
                .deleteExpiredBatch(CUTOFF);
    }


    @Test
    void shouldStopAfterPartialBatch() {

        when(service.deleteExpiredBatch(CUTOFF))
                .thenReturn(250);

        var result = scheduler.runOnce();

        assertEquals(1, result.batches());

        assertEquals(250L, result.deletedRows());

        assertFalse(result.batchLimitReached());

        assertFalse(result.failed());

        verify(service, times(1))
                .deleteExpiredBatch(CUTOFF);
    }


    @Test
    void shouldContinueAfterFullBatch() {

        when(service.deleteExpiredBatch(CUTOFF))
                .thenReturn(1000, 250);

        var result = scheduler.runOnce();

        assertEquals(2, result.batches());

        assertEquals(1250L, result.deletedRows());

        assertFalse(result.batchLimitReached());

        assertFalse(result.failed());
    }


    @Test
    void shouldStopAfterMaximumBatches() {

        when(service.deleteExpiredBatch(CUTOFF))
                .thenReturn(1000);

        var result = scheduler.runOnce();

        assertEquals(3, result.batches());

        assertEquals(3000L, result.deletedRows());

        assertTrue(result.batchLimitReached());

        assertFalse(result.failed());

        verify(service, times(3))
                .deleteExpiredBatch(CUTOFF);
    }


    @Test
    void shouldReuseSameCutoffForEveryBatch() {

        when(service.deleteExpiredBatch(CUTOFF))
                .thenReturn(1000, 1000, 100);

        var result = scheduler.runOnce();

        assertEquals(2100L, result.deletedRows());

        verify(service, times(1))
                .calculateCutoff();

        verify(service, times(3))
                .deleteExpiredBatch(CUTOFF);

        assertFalse(result.batchLimitReached());
    }


    @Test
    void shouldStopWhenFullBatchIsFollowedByEmptyBatch() {

        when(service.deleteExpiredBatch(CUTOFF))
                .thenReturn(1000, 0);

        var result = scheduler.runOnce();

        assertEquals(2, result.batches());

        assertEquals(1000L, result.deletedRows());

        assertFalse(result.batchLimitReached());

        assertFalse(result.failed());
    }


    @Test
    void shouldPreserveCommittedDeletionStatisticsOnFailure() {

        when(service.deleteExpiredBatch(CUTOFF))
                .thenReturn(1000)
                .thenThrow(
                        new IllegalStateException(
                                "Simulated database failure"
                        )
                );

        var result = scheduler.runOnce();

        assertEquals(1, result.batches());

        assertEquals(1000L, result.deletedRows());

        assertTrue(result.failed());

        assertFalse(result.batchLimitReached());

        verify(service, times(2))
                .deleteExpiredBatch(CUTOFF);
    }


    @Test
    void shouldStopIfFirstBatchFails() {

        when(service.deleteExpiredBatch(CUTOFF))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated database failure"
                        )
                );

        var result = scheduler.runOnce();

        assertEquals(0, result.batches());

        assertEquals(0L, result.deletedRows());

        assertTrue(result.failed());

        assertFalse(result.batchLimitReached());

        verify(service, times(1))
                .deleteExpiredBatch(CUTOFF);
    }


    @Test
    void shouldCalculateNewCutoffForNextExecution() {

        Instant nextCutoff =
                CUTOFF.plusSeconds(3600);

        when(service.calculateCutoff())
                .thenReturn(CUTOFF, nextCutoff);

        when(service.deleteExpiredBatch(CUTOFF))
                .thenReturn(100);

        when(service.deleteExpiredBatch(nextCutoff))
                .thenReturn(200);

        var first = scheduler.runOnce();

        var second = scheduler.runOnce();

        assertEquals(CUTOFF, first.cutoff());

        assertEquals(nextCutoff, second.cutoff());

        assertEquals(100L, first.deletedRows());

        assertEquals(200L, second.deletedRows());
    }


    @Test
    void shouldContainFailureInScheduledEntryPoint() {

        when(service.calculateCutoff())
                .thenThrow(
                        new IllegalStateException(
                                "Simulated clock failure"
                        )
                );

        assertDoesNotThrow(
                () -> scheduler.cleanupExpiredMetrics()
        );

        verify(service, never())
                .deleteExpiredBatch(any());
    }
}
