
package com.cloudforge.controlplane.node.scheduler;

import com.cloudforge.controlplane.config.HealthMonitorProperties;
import com.cloudforge.controlplane.config.NodeProperties;

import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.service.NodeHealthService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.data.domain.PageRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.List;
import java.util.UUID;

import static com.cloudforge.controlplane.node.service
        .NodeHealthService.EvaluationResult.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class NodeHealthMonitorTest {

    private static final Instant NOW =
            Instant.parse("2026-12-02T07:00:00Z");

    private static final Instant SUSPECT_CUTOFF =
            NOW.minusSeconds(30);

    private static final Instant UNREACHABLE_CUTOFF =
            NOW.minusSeconds(60);

    private static final PageRequest PAGE =
            PageRequest.of(0, 3);

    private static final UUID A =
            new UUID(0, 1);

    private static final UUID B =
            new UUID(0, 2);

    private static final UUID C =
            new UUID(0, 3);

    private static final UUID D =
            new UUID(0, 4);

    private static final UUID E =
            new UUID(0, 5);

    private static final UUID F =
            new UUID(0, 6);


    private NodeRepository repository;

    private NodeHealthService healthService;

    private NodeHealthMonitor monitor;


    @BeforeEach
    void setUp() {

        repository = mock(NodeRepository.class);

        healthService = mock(NodeHealthService.class);

        monitor = new NodeHealthMonitor(
                repository,
                healthService,
                new NodeProperties(10, 30, 60, 60),
                new HealthMonitorProperties(
                        true,
                        5000,
                        3,
                        2,
                        5000
                ),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }


    private void batch(
            UUID cursor,
            UUID... ids
    ) {

        when(
                repository.findHealthCheckCandidateIds(
                        SUSPECT_CUTOFF,
                        UNREACHABLE_CUTOFF,
                        cursor,
                        PAGE
                )
        ).thenReturn(List.of(ids));
    }


    @Test
    void shouldHandleEmptyCandidateSet() {

        batch(null);

        var result = monitor.runOnce();

        assertEquals(0, result.batches());

        assertEquals(0, result.candidates());

        assertEquals(0, result.failures());

        assertFalse(result.batchLimitReached());

        verifyNoInteractions(healthService);
    }


    @Test
    void shouldCalculateCorrectCutoffTimestamps() {

        batch(null);

        monitor.runOnce();

        verify(repository)
                .findHealthCheckCandidateIds(
                        SUSPECT_CUTOFF,
                        UNREACHABLE_CUTOFF,
                        null,
                        PAGE
                );
    }


    @Test
    void shouldCollectLifecycleTransitionCounts() {

        batch(null, A, B, C);

        batch(C, D);

        when(healthService.evaluateNode(A))
                .thenReturn(MARKED_SUSPECT);

        when(healthService.evaluateNode(B))
                .thenReturn(MARKED_UNREACHABLE);

        when(healthService.evaluateNode(C))
                .thenReturn(UNCHANGED);

        when(healthService.evaluateNode(D))
                .thenReturn(NODE_NOT_FOUND);

        var result = monitor.runOnce();

        assertEquals(2, result.batches());

        assertEquals(4, result.candidates());

        assertEquals(1, result.markedSuspect());

        assertEquals(1, result.markedUnreachable());

        assertEquals(1, result.unchanged());

        assertEquals(1, result.missing());

        assertEquals(0, result.failures());

        assertFalse(result.batchLimitReached());
    }


    @Test
    void shouldContinueAfterIndividualNodeFailure() {

        batch(null, A, B);

        when(healthService.evaluateNode(A))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated failure"
                        )
                );

        when(healthService.evaluateNode(B))
                .thenReturn(MARKED_SUSPECT);

        var result = monitor.runOnce();

        assertEquals(2, result.candidates());

        assertEquals(1, result.failures());

        assertEquals(1, result.markedSuspect());

        verify(healthService).evaluateNode(B);
    }


    @Test
    void shouldAdvanceCursorBetweenBatches() {

        batch(null, A, B, C);

        batch(C);

        when(healthService.evaluateNode(any(UUID.class)))
                .thenReturn(UNCHANGED);

        var result = monitor.runOnce();

        assertEquals(3, result.candidates());

        var order = inOrder(repository);

        order.verify(repository)
                .findHealthCheckCandidateIds(
                        SUSPECT_CUTOFF,
                        UNREACHABLE_CUTOFF,
                        null,
                        PAGE
                );

        order.verify(repository)
                .findHealthCheckCandidateIds(
                        SUSPECT_CUTOFF,
                        UNREACHABLE_CUTOFF,
                        C,
                        PAGE
                );
    }


    @Test
    void shouldStopAtMaximumBatchLimit() {

        batch(null, A, B, C);

        batch(C, D, E, F);

        when(healthService.evaluateNode(any(UUID.class)))
                .thenReturn(UNCHANGED);

        var result = monitor.runOnce();

        assertEquals(2, result.batches());

        assertEquals(6, result.candidates());

        assertTrue(result.batchLimitReached());

        verify(repository, times(2))
                .findHealthCheckCandidateIds(
                        eq(SUSPECT_CUTOFF),
                        eq(UNREACHABLE_CUTOFF),
                        nullable(UUID.class),
                        eq(PAGE)
                );
    }


    @Test
    void shouldResumeCursorAfterBatchLimit() {

        batch(null, A, B, C);

        batch(C, D, E, F);

        batch(F);

        when(healthService.evaluateNode(any(UUID.class)))
                .thenReturn(UNCHANGED);

        var first = monitor.runOnce();

        assertTrue(first.batchLimitReached());

        var second = monitor.runOnce();

        assertEquals(0, second.candidates());

        verify(repository)
                .findHealthCheckCandidateIds(
                        SUSPECT_CUTOFF,
                        UNREACHABLE_CUTOFF,
                        F,
                        PAGE
                );
    }


    @Test
    void shouldResetCursorAfterCompletedScan() {

        batch(null, A, B);

        when(healthService.evaluateNode(any(UUID.class)))
                .thenReturn(UNCHANGED);

        monitor.runOnce();

        monitor.runOnce();

        verify(repository, times(2))
                .findHealthCheckCandidateIds(
                        SUSPECT_CUTOFF,
                        UNREACHABLE_CUTOFF,
                        null,
                        PAGE
                );
    }


    @Test
    void shouldPropagateRepositoryFailureFromRunOnce() {

        when(
                repository.findHealthCheckCandidateIds(
                        SUSPECT_CUTOFF,
                        UNREACHABLE_CUTOFF,
                        null,
                        PAGE
                )
        ).thenThrow(
                new IllegalStateException(
                        "Simulated repository failure"
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> monitor.runOnce()
        );
    }


    @Test
    void shouldContainFailureInScheduledEntryPoint() {

        when(
                repository.findHealthCheckCandidateIds(
                        SUSPECT_CUTOFF,
                        UNREACHABLE_CUTOFF,
                        null,
                        PAGE
                )
        ).thenThrow(
                new IllegalStateException(
                        "Simulated repository failure"
                )
        );

        assertDoesNotThrow(
                () -> monitor.monitorNodeHealth()
        );
    }
}
