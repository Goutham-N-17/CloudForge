
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.config.MetricRetentionProperties;
import com.cloudforge.controlplane.node.repository.NodeMetricRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class MetricRetentionServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-02T07:00:00Z");

    private static final Instant CUTOFF =
            NOW.minus(7, ChronoUnit.DAYS);

    private NodeMetricRepository repository;

    private MetricRetentionService service;


    @BeforeEach
    void setUp() {

        repository =
                mock(NodeMetricRepository.class);

        service = createService(7, 1000, NOW);
    }


    private MetricRetentionService createService(
            int retentionDays,
            int batchSize,
            Instant now
    ) {

        return new MetricRetentionService(
                repository,

                new MetricRetentionProperties(
                        true,
                        retentionDays,
                        3600000L,
                        batchSize,
                        10,
                        60000L
                ),

                Clock.fixed(
                        now,
                        ZoneOffset.UTC
                )
        );
    }


    @Test
    void shouldCalculateDefaultRetentionCutoff() {

        assertEquals(
                CUTOFF,
                service.calculateCutoff()
        );
    }


    @Test
    void shouldRespectConfiguredRetentionPeriod() {

        service = createService(
                30,
                1000,
                NOW
        );

        assertEquals(
                NOW.minus(30, ChronoUnit.DAYS),
                service.calculateCutoff()
        );
    }


    @Test
    void shouldNormalizeCutoffToMicroseconds() {

        Instant now = Instant.parse(
                "2026-12-02T07:00:00.123456789Z"
        );

        service = createService(
                7,
                1000,
                now
        );

        assertEquals(
                Instant.parse(
                        "2026-11-25T07:00:00.123456Z"
                ),
                service.calculateCutoff()
        );
    }


    @ParameterizedTest
    @ValueSource(ints = {
            0,
            1,
            500,
            1000
    })
    void shouldReturnDeletedRowCount(
            int deleted
    ) {

        when(
                repository.deleteExpiredMetricsBatch(
                        CUTOFF,
                        1000
                )
        ).thenReturn(deleted);

        assertEquals(
                deleted,
                service.deleteExpiredBatch(CUTOFF)
        );

        verify(repository)
                .deleteExpiredMetricsBatch(
                        CUTOFF,
                        1000
                );
    }


    @Test
    void shouldRespectConfiguredBatchSize() {

        service = createService(
                7,
                250,
                NOW
        );

        when(
                repository.deleteExpiredMetricsBatch(
                        CUTOFF,
                        250
                )
        ).thenReturn(250);

        assertEquals(
                250,
                service.deleteExpiredBatch(CUTOFF)
        );
    }


    @Test
    void shouldAllowOlderCutoff() {

        Instant olderCutoff =
                CUTOFF.minusSeconds(3600);

        when(
                repository.deleteExpiredMetricsBatch(
                        olderCutoff,
                        1000
                )
        ).thenReturn(100);

        assertEquals(
                100,
                service.deleteExpiredBatch(
                        olderCutoff
                )
        );
    }


    @Test
    void shouldRejectCutoffBeyondRetentionBoundary() {

        assertThrows(
                IllegalArgumentException.class,

                () -> service.deleteExpiredBatch(
                        CUTOFF.plusSeconds(1)
                )
        );

        verifyNoInteractions(repository);
    }


    @Test
    void shouldRejectCurrentTimestampAsCutoff() {

        assertThrows(
                IllegalArgumentException.class,

                () -> service.deleteExpiredBatch(NOW)
        );

        verifyNoInteractions(repository);
    }


    @Test
    void shouldRejectNullCutoff() {

        assertThrows(
                NullPointerException.class,

                () -> service.deleteExpiredBatch(null)
        );

        verifyNoInteractions(repository);
    }


    @ParameterizedTest
    @ValueSource(ints = {
            -1,
            1001
    })
    void shouldRejectUnexpectedDeletionCount(
            int deleted
    ) {

        when(
                repository.deleteExpiredMetricsBatch(
                        CUTOFF,
                        1000
                )
        ).thenReturn(deleted);

        assertThrows(
                IllegalStateException.class,

                () -> service.deleteExpiredBatch(CUTOFF)
        );
    }


    @ParameterizedTest
    @ValueSource(ints = {
            -1,
            0,
            10001
    })
    void shouldRejectInvalidBatchSize(
            int batchSize
    ) {

        service = createService(
                7,
                batchSize,
                NOW
        );

        assertThrows(
                IllegalStateException.class,

                () -> service.deleteExpiredBatch(CUTOFF)
        );

        verifyNoInteractions(repository);
    }


    @Test
    void shouldPropagateRepositoryFailure() {

        when(
                repository.deleteExpiredMetricsBatch(
                        CUTOFF,
                        1000
                )
        ).thenThrow(
                new IllegalStateException(
                        "Simulated database failure"
                )
        );

        assertThrows(
                IllegalStateException.class,

                () -> service.deleteExpiredBatch(CUTOFF)
        );
    }
}
