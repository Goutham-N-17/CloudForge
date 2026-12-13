package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.dto.CommandRecoveryCandidate;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.data.domain.PageRequest;

import java.time.Instant;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandRecoveryPaginationTest {

    private static final Instant CUTOFF =
            Instant.parse(
                    "2026-12-13T09:00:00.123456Z"
            );

    private static final CommandRecoveryCandidate CURSOR =
            new CommandRecoveryCandidate(
                    UUID.randomUUID(),
                    CUTOFF.minusSeconds(10)
            );

    private static final CommandRecoveryCandidate NEXT =
            new CommandRecoveryCandidate(
                    UUID.randomUUID(),
                    CUTOFF.minusSeconds(5)
            );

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
    // A. Candidate projection validation
    // ========================================================

    @Test
    void shouldRejectNullCandidateId() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryCandidate(
                        null,
                        CUTOFF
                )
        );
    }

    @Test
    void shouldRejectNullCandidateDeadline() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryCandidate(
                        UUID.randomUUID(),
                        null
                )
        );
    }

    @Test
    void shouldNormalizeCandidateDeadline() {

        var candidate = new CommandRecoveryCandidate(
                UUID.randomUUID(),
                CUTOFF.plusNanos(999)
        );

        assertEquals(CUTOFF, candidate.deadline());
    }

    // ========================================================
    // B. Execution lease pagination
    // ========================================================

    @Test
    void shouldDiscoverFirstExpiredLeasePage() {

        when(attempts.findFirstExpiredLeasePage(
                CommandAttemptStatus.CLAIMED,
                CUTOFF,
                PageRequest.of(0, 100)
        )).thenReturn(List.of(CURSOR, NEXT));

        assertEquals(
                List.of(CURSOR, NEXT),
                service.findExpiredLeasePage(
                        CUTOFF,
                        100,
                        null
                )
        );

        verify(attempts).findFirstExpiredLeasePage(
                CommandAttemptStatus.CLAIMED,
                CUTOFF,
                PageRequest.of(0, 100)
        );

        verifyNoMoreInteractions(attempts);

        verifyNoInteractions(commands);
    }

    @Test
    void shouldDiscoverNextExpiredLeasePage() {

        when(attempts.findNextExpiredLeasePage(
                CommandAttemptStatus.CLAIMED,
                CUTOFF,
                CURSOR.deadline(),
                CURSOR.id(),
                PageRequest.of(0, 100)
        )).thenReturn(List.of(NEXT));

        assertEquals(
                List.of(NEXT),
                service.findExpiredLeasePage(
                        CUTOFF,
                        100,
                        CURSOR
                )
        );

        verify(attempts).findNextExpiredLeasePage(
                CommandAttemptStatus.CLAIMED,
                CUTOFF,
                CURSOR.deadline(),
                CURSOR.id(),
                PageRequest.of(0, 100)
        );

        verifyNoMoreInteractions(attempts);

        verifyNoInteractions(commands);
    }

    // ========================================================
    // C. Pending command pagination
    // ========================================================

    @Test
    void shouldDiscoverFirstExpiredPendingPage() {

        when(commands.findFirstExpiredCommandPage(
                CommandStatus.PENDING,
                CUTOFF,
                PageRequest.of(0, 100)
        )).thenReturn(List.of(CURSOR, NEXT));

        assertEquals(
                List.of(CURSOR, NEXT),
                service.findExpiredPendingPage(
                        CUTOFF,
                        100,
                        null
                )
        );

        verify(commands).findFirstExpiredCommandPage(
                CommandStatus.PENDING,
                CUTOFF,
                PageRequest.of(0, 100)
        );

        verifyNoMoreInteractions(commands);

        verifyNoInteractions(attempts);
    }

    @Test
    void shouldDiscoverNextExpiredPendingPage() {

        when(commands.findNextExpiredCommandPage(
                CommandStatus.PENDING,
                CUTOFF,
                CURSOR.deadline(),
                CURSOR.id(),
                PageRequest.of(0, 100)
        )).thenReturn(List.of(NEXT));

        assertEquals(
                List.of(NEXT),
                service.findExpiredPendingPage(
                        CUTOFF,
                        100,
                        CURSOR
                )
        );

        verify(commands).findNextExpiredCommandPage(
                CommandStatus.PENDING,
                CUTOFF,
                CURSOR.deadline(),
                CURSOR.id(),
                PageRequest.of(0, 100)
        );

        verifyNoMoreInteractions(commands);

        verifyNoInteractions(attempts);
    }

    // ========================================================
    // D. Request validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 1001, Integer.MAX_VALUE})
    void shouldRejectInvalidBatchSize(int batchSize) {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findExpiredLeasePage(
                        CUTOFF,
                        batchSize,
                        null
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findExpiredPendingPage(
                        CUTOFF,
                        batchSize,
                        null
                )
        );

        verifyNoInteractions(commands, attempts);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 100, 1000})
    void shouldAcceptValidBatchSize(int batchSize) {

        assertTrue(
                service.findExpiredLeasePage(
                        CUTOFF,
                        batchSize,
                        null
                ).isEmpty()
        );

        assertTrue(
                service.findExpiredPendingPage(
                        CUTOFF,
                        batchSize,
                        null
                ).isEmpty()
        );

        verify(attempts).findFirstExpiredLeasePage(
                CommandAttemptStatus.CLAIMED,
                CUTOFF,
                PageRequest.of(0, batchSize)
        );

        verify(commands).findFirstExpiredCommandPage(
                CommandStatus.PENDING,
                CUTOFF,
                PageRequest.of(0, batchSize)
        );
    }

    @Test
    void shouldRejectNullCutoff() {

        assertThrows(
                NullPointerException.class,
                () -> service.findExpiredLeasePage(
                        null,
                        100,
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> service.findExpiredPendingPage(
                        null,
                        100,
                        null
                )
        );

        verifyNoInteractions(commands, attempts);
    }

    @Test
    void shouldRejectCursorBeyondCutoff() {

        var futureCursor =
                new CommandRecoveryCandidate(
                        UUID.randomUUID(),
                        CUTOFF.plusSeconds(1)
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findExpiredLeasePage(
                        CUTOFF,
                        100,
                        futureCursor
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findExpiredPendingPage(
                        CUTOFF,
                        100,
                        futureCursor
                )
        );

        verifyNoInteractions(commands, attempts);
    }

    @Test
    void shouldNormalizeCutoffTimestamp() {

        service.findExpiredLeasePage(
                CUTOFF.plusNanos(999),
                100,
                null
        );

        service.findExpiredPendingPage(
                CUTOFF.plusNanos(999),
                100,
                null
        );

        verify(attempts).findFirstExpiredLeasePage(
                CommandAttemptStatus.CLAIMED,
                CUTOFF,
                PageRequest.of(0, 100)
        );

        verify(commands).findFirstExpiredCommandPage(
                CommandStatus.PENDING,
                CUTOFF,
                PageRequest.of(0, 100)
        );
    }

    @Test
    void shouldAcceptCursorAtExactCutoff() {

        var cursor = new CommandRecoveryCandidate(
                UUID.randomUUID(),
                CUTOFF
        );

        service.findExpiredLeasePage(
                CUTOFF,
                100,
                cursor
        );

        service.findExpiredPendingPage(
                CUTOFF,
                100,
                cursor
        );

        verify(attempts).findNextExpiredLeasePage(
                CommandAttemptStatus.CLAIMED,
                CUTOFF,
                CUTOFF,
                cursor.id(),
                PageRequest.of(0, 100)
        );

        verify(commands).findNextExpiredCommandPage(
                CommandStatus.PENDING,
                CUTOFF,
                CUTOFF,
                cursor.id(),
                PageRequest.of(0, 100)
        );
    }

    // ========================================================
    // E. Result isolation and failure propagation
    // ========================================================

    @Test
    void shouldReturnImmutableCandidateSnapshot() {

        var source = new ArrayList<>(
                List.of(CURSOR, NEXT)
        );

        when(attempts.findFirstExpiredLeasePage(
                CommandAttemptStatus.CLAIMED,
                CUTOFF,
                PageRequest.of(0, 100)
        )).thenReturn(source);

        var result = service.findExpiredLeasePage(
                CUTOFF,
                100,
                null
        );

        source.clear();

        assertEquals(
                List.of(CURSOR, NEXT),
                result
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.add(CURSOR)
        );
    }

    @Test
    void shouldPropagateRepositoryFailure() {

        var failure =
                new IllegalStateException(
                        "Candidate query failed"
                );

        when(commands.findFirstExpiredCommandPage(
                CommandStatus.PENDING,
                CUTOFF,
                PageRequest.of(0, 100)
        )).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> service.findExpiredPendingPage(
                                CUTOFF,
                                100,
                                null
                        )
                )
        );
    }
}