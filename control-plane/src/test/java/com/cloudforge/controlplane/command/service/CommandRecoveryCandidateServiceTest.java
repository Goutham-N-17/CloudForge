package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandRecoveryCandidateServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-13T06:00:00Z");

    private CommandRepository commands;

    private CommandAttemptRepository attempts;

    private CommandRecoveryCandidateService service;

    @BeforeEach
    void setUp() {

        commands = mock(CommandRepository.class);

        attempts = mock(CommandAttemptRepository.class);

        service = new CommandRecoveryCandidateService(
                commands,
                attempts
        );
    }

    // ========================================================
    // A. Constructor validation
    // ========================================================

    @Test
    void shouldRejectNullCommandRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryCandidateService(
                        null,
                        attempts
                )
        );
    }

    @Test
    void shouldRejectNullAttemptRepository() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryCandidateService(
                        commands,
                        null
                )
        );
    }

    // ========================================================
    // B. Expired lease discovery
    // ========================================================

    @Test
    void shouldDiscoverExpiredClaimedAttempts() {

        UUID first = UUID.randomUUID();

        UUID second = UUID.randomUUID();

        PageRequest page = PageRequest.of(0, 100);

        when(attempts.findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                NOW,
                page
        )).thenReturn(List.of(first, second));

        assertEquals(
                List.of(first, second),
                service.findExpiredLeaseCandidates(
                        NOW,
                        100
                )
        );

        verify(attempts).findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                NOW,
                page
        );

        verifyNoInteractions(commands);

        verifyNoMoreInteractions(attempts);
    }

    @Test
    void shouldReturnEmptyExpiredLeaseCandidates() {

        when(attempts.findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                NOW,
                PageRequest.of(0, 100)
        )).thenReturn(List.of());

        assertTrue(
                service.findExpiredLeaseCandidates(
                        NOW,
                        100
                ).isEmpty()
        );

        verifyNoInteractions(commands);
    }

    @Test
    void shouldPreserveExpiredLeaseCandidateOrder() {

        List<UUID> expected = List.of(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID()
        );

        when(attempts.findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                NOW,
                PageRequest.of(0, 10)
        )).thenReturn(expected);

        assertEquals(
                expected,
                service.findExpiredLeaseCandidates(
                        NOW,
                        10
                )
        );
    }

    // ========================================================
    // C. Expired pending command discovery
    // ========================================================

    @Test
    void shouldDiscoverExpiredPendingCommands() {

        UUID commandId = UUID.randomUUID();

        PageRequest page = PageRequest.of(0, 100);

        when(commands.findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                NOW,
                page
        )).thenReturn(List.of(commandId));

        assertEquals(
                List.of(commandId),
                service.findExpiredPendingCommandCandidates(
                        NOW,
                        100
                )
        );

        verify(commands).findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                NOW,
                page
        );

        verifyNoInteractions(attempts);

        verifyNoMoreInteractions(commands);
    }

    @Test
    void shouldReturnEmptyPendingCommandCandidates() {

        when(commands.findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                NOW,
                PageRequest.of(0, 100)
        )).thenReturn(List.of());

        assertTrue(
                service.findExpiredPendingCommandCandidates(
                        NOW,
                        100
                ).isEmpty()
        );

        verifyNoInteractions(attempts);
    }

    @Test
    void shouldPreservePendingCommandCandidateOrder() {

        List<UUID> expected = List.of(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID()
        );

        when(commands.findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                NOW,
                PageRequest.of(0, 10)
        )).thenReturn(expected);

        assertEquals(
                expected,
                service.findExpiredPendingCommandCandidates(
                        NOW,
                        10
                )
        );
    }

    // ========================================================
    // D. Batch configuration
    // ========================================================

    @Test
    void shouldUseExpectedBatchSizeLimits() {

        assertEquals(
                100,
                CommandRecoveryCandidateService.DEFAULT_BATCH_SIZE
        );

        assertEquals(
                1,
                CommandRecoveryCandidateService.MIN_BATCH_SIZE
        );

        assertEquals(
                1000,
                CommandRecoveryCandidateService.MAX_BATCH_SIZE
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1, 10, 100, 500, 1000
    })
    void shouldAcceptValidLeaseBatchSizes(
            int batchSize
    ) {

        when(attempts.findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                NOW,
                PageRequest.of(0, batchSize)
        )).thenReturn(List.of());

        service.findExpiredLeaseCandidates(
                NOW,
                batchSize
        );

        verify(attempts).findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                NOW,
                PageRequest.of(0, batchSize)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1, 10, 100, 500, 1000
    })
    void shouldAcceptValidPendingBatchSizes(
            int batchSize
    ) {

        when(commands.findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                NOW,
                PageRequest.of(0, batchSize)
        )).thenReturn(List.of());

        service.findExpiredPendingCommandCandidates(
                NOW,
                batchSize
        );

        verify(commands).findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                NOW,
                PageRequest.of(0, batchSize)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1001,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidLeaseBatchSizes(
            int batchSize
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findExpiredLeaseCandidates(
                        NOW,
                        batchSize
                )
        );

        verifyNoInteractions(commands, attempts);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1001,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidPendingBatchSizes(
            int batchSize
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findExpiredPendingCommandCandidates(
                        NOW,
                        batchSize
                )
        );

        verifyNoInteractions(commands, attempts);
    }

    // ========================================================
    // E. Timestamp validation and normalization
    // ========================================================

    @Test
    void shouldRejectNullLeaseCutoff() {

        assertThrows(
                NullPointerException.class,
                () -> service.findExpiredLeaseCandidates(
                        null,
                        100
                )
        );

        verifyNoInteractions(commands, attempts);
    }

    @Test
    void shouldRejectNullPendingCommandCutoff() {

        assertThrows(
                NullPointerException.class,
                () -> service.findExpiredPendingCommandCandidates(
                        null,
                        100
                )
        );

        verifyNoInteractions(commands, attempts);
    }

    @Test
    void shouldNormalizeLeaseCutoffToMicroseconds() {

        Instant original =
                NOW.plusNanos(123456789);

        Instant expected =
                original.truncatedTo(ChronoUnit.MICROS);

        when(attempts.findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                expected,
                PageRequest.of(0, 100)
        )).thenReturn(List.of());

        service.findExpiredLeaseCandidates(
                original,
                100
        );

        verify(attempts).findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                expected,
                PageRequest.of(0, 100)
        );
    }

    @Test
    void shouldNormalizePendingCutoffToMicroseconds() {

        Instant original =
                NOW.plusNanos(987654321);

        Instant expected =
                original.truncatedTo(ChronoUnit.MICROS);

        when(commands.findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                expected,
                PageRequest.of(0, 100)
        )).thenReturn(List.of());

        service.findExpiredPendingCommandCandidates(
                original,
                100
        );

        verify(commands).findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                expected,
                PageRequest.of(0, 100)
        );
    }

    // ========================================================
    // F. Immutable candidate collections
    // ========================================================

    @Test
    void shouldReturnImmutableLeaseCandidates() {

        when(attempts.findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                NOW,
                PageRequest.of(0, 100)
        )).thenReturn(
                List.of(UUID.randomUUID())
        );

        List<UUID> result =
                service.findExpiredLeaseCandidates(
                        NOW,
                        100
                );

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.add(UUID.randomUUID())
        );
    }

    @Test
    void shouldReturnImmutablePendingCandidates() {

        when(commands.findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                NOW,
                PageRequest.of(0, 100)
        )).thenReturn(
                List.of(UUID.randomUUID())
        );

        List<UUID> result =
                service.findExpiredPendingCommandCandidates(
                        NOW,
                        100
                );

        assertThrows(
                UnsupportedOperationException.class,
                result::clear
        );
    }

    @Test
    void shouldDefensivelyCopyLeaseCandidates() {

        UUID originalId = UUID.randomUUID();

        List<UUID> repositoryResult =
                new ArrayList<>(List.of(originalId));

        when(attempts.findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                NOW,
                PageRequest.of(0, 100)
        )).thenReturn(repositoryResult);

        List<UUID> result =
                service.findExpiredLeaseCandidates(
                        NOW,
                        100
                );

        repositoryResult.clear();

        assertEquals(
                List.of(originalId),
                result
        );
    }

    @Test
    void shouldDefensivelyCopyPendingCandidates() {

        UUID originalId = UUID.randomUUID();

        List<UUID> repositoryResult =
                new ArrayList<>(List.of(originalId));

        when(commands.findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                NOW,
                PageRequest.of(0, 100)
        )).thenReturn(repositoryResult);

        List<UUID> result =
                service.findExpiredPendingCommandCandidates(
                        NOW,
                        100
                );

        repositoryResult.clear();

        assertEquals(
                List.of(originalId),
                result
        );
    }

    // ========================================================
    // G. Database failure propagation
    // ========================================================

    @Test
    void shouldPropagateLeaseRepositoryFailure() {

        RuntimeException failure =
                new IllegalStateException(
                        "Repository unavailable"
                );

        when(attempts.findExpiredLeaseCandidateIds(
                CommandAttemptStatus.CLAIMED,
                NOW,
                PageRequest.of(0, 100)
        )).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        RuntimeException.class,
                        () -> service.findExpiredLeaseCandidates(
                                NOW,
                                100
                        )
                )
        );

        verifyNoInteractions(commands);
    }

    @Test
    void shouldPropagatePendingRepositoryFailure() {

        RuntimeException failure =
                new IllegalStateException(
                        "Repository unavailable"
                );

        when(commands.findExpiredCommandCandidateIds(
                CommandStatus.PENDING,
                NOW,
                PageRequest.of(0, 100)
        )).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        RuntimeException.class,
                        () -> service.findExpiredPendingCommandCandidates(
                                NOW,
                                100
                        )
                )
        );

        verifyNoInteractions(attempts);
    }
}