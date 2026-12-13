package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.domain.CommandRecoveryContext;
import com.cloudforge.controlplane.command.domain.CommandRecoveryLockResult;

import com.cloudforge.controlplane.command.dto.CommandRecoveryOwnership;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.mockito.InOrder;

import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandRecoveryLockerTest {

    private static final UUID NODE_ID = UUID.randomUUID();

    private static final UUID COMMAND_ID = UUID.randomUUID();

    private static final UUID ATTEMPT_ID = UUID.randomUUID();

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-13T07:00:00Z");

    private static final Instant LEASE_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(30);

    private static final Instant COMMAND_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(300);

    private static final Instant NOW =
            LEASE_EXPIRES_AT.plusSeconds(1);

    private NodeRepository nodes;

    private CommandRepository commands;

    private CommandAttemptRepository attempts;

    private EntityManager entityManager;

    private Clock clock;

    private Node node;

    private Command command;

    private CommandAttempt attempt;

    private CommandRecoveryLocker locker;

    @BeforeEach
    void setUp() {

        nodes = mock(NodeRepository.class);

        commands = mock(CommandRepository.class);

        attempts = mock(CommandAttemptRepository.class);

        entityManager = mock(EntityManager.class);

        clock = mock(Clock.class);

        node = mock(Node.class);

        command = mock(Command.class);

        attempt = mock(CommandAttempt.class);

        locker = new CommandRecoveryLocker(
                nodes,
                commands,
                attempts,
                entityManager,
                clock
        );

        configureOwnership();

        configureLifecycle();

        configureRepositories();
    }

    private void configureOwnership() {

        when(node.getId()).thenReturn(NODE_ID);

        when(command.getId()).thenReturn(COMMAND_ID);

        when(command.getNodeId()).thenReturn(NODE_ID);

        when(attempt.getId()).thenReturn(ATTEMPT_ID);

        when(attempt.getCommandId()).thenReturn(COMMAND_ID);
    }

    private void configureLifecycle() {

        when(command.getStatus())
                .thenReturn(CommandStatus.CLAIMED);

        when(attempt.getStatus())
                .thenReturn(CommandAttemptStatus.CLAIMED);

        when(command.getAttemptCount()).thenReturn(1);

        when(attempt.getAttemptNumber()).thenReturn(1);

        when(command.getAvailableAt())
                .thenReturn(CLAIMED_AT.minusSeconds(1));

        when(command.getExpiresAt())
                .thenReturn(COMMAND_EXPIRES_AT);

        when(command.getUpdatedAt())
                .thenReturn(CLAIMED_AT);

        when(attempt.getUpdatedAt())
                .thenReturn(CLAIMED_AT);

        when(attempt.getClaimedAt())
                .thenReturn(CLAIMED_AT);

        when(attempt.getLeaseExpiresAt())
                .thenReturn(LEASE_EXPIRES_AT);

        when(clock.instant()).thenReturn(NOW);

        when(attempt.isLeaseExpiredAt(NOW))
                .thenReturn(true);
    }

    private void configureRepositories() {

        when(attempts.findRecoveryOwnership(ATTEMPT_ID))
                .thenReturn(Optional.of(
                        new CommandRecoveryOwnership(
                                NODE_ID,
                                COMMAND_ID,
                                ATTEMPT_ID
                        )
                ));

        when(nodes.findByIdForUpdate(NODE_ID))
                .thenReturn(Optional.of(node));

        when(commands.findByIdForUpdate(COMMAND_ID))
                .thenReturn(Optional.of(command));

        when(attempts.findByIdAndCommandIdForUpdate(
                ATTEMPT_ID,
                COMMAND_ID
        )).thenReturn(Optional.of(attempt));
    }

    // ========================================================
    // A. Successful locking
    // ========================================================

    @Test
    void shouldPrepareExpiredAttemptForRecovery() {

        var result = locker.lockExpiredAttempt(ATTEMPT_ID);

        assertTrue(result.isReady());

        var context = result.requireContext();

        assertSame(node, context.node());

        assertSame(command, context.command());

        assertSame(attempt, context.attempt());

        assertEquals(NOW, context.recoveryTime());
    }

    @Test
    void shouldAcquireLocksInEstablishedOrder() {

        locker.lockExpiredAttempt(ATTEMPT_ID);

        InOrder order = inOrder(
                attempts,
                nodes,
                commands,
                entityManager,
                clock
        );

        order.verify(attempts)
                .findRecoveryOwnership(ATTEMPT_ID);

        order.verify(nodes)
                .findByIdForUpdate(NODE_ID);

        order.verify(entityManager)
                .refresh(node, LockModeType.PESSIMISTIC_WRITE);

        order.verify(commands)
                .findByIdForUpdate(COMMAND_ID);

        order.verify(entityManager)
                .refresh(command, LockModeType.PESSIMISTIC_WRITE);

        order.verify(attempts)
                .findByIdAndCommandIdForUpdate(
                        ATTEMPT_ID,
                        COMMAND_ID
                );

        order.verify(entityManager)
                .refresh(attempt, LockModeType.PESSIMISTIC_WRITE);

        order.verify(clock).instant();
    }

    @Test
    void shouldNotFlushDuringLockPreparation() {

        locker.lockExpiredAttempt(ATTEMPT_ID);

        verify(entityManager, never()).flush();

        verify(command, never())
                .markReconciling(any(Instant.class));

        verify(attempt, never())
                .markLeaseExpired(any(Instant.class));
    }

    @Test
    void shouldRequireExistingTransaction()
            throws NoSuchMethodException {

        var method = CommandRecoveryLocker.class.getMethod(
                "lockExpiredAttempt",
                UUID.class
        );

        var annotation =
                method.getAnnotation(Transactional.class);

        assertNotNull(annotation);

        assertEquals(
                Propagation.MANDATORY,
                annotation.propagation()
        );

        assertFalse(annotation.readOnly());
    }

    // ========================================================
    // B. Missing candidates
    // ========================================================

    @Test
    void shouldRejectNullAttemptId() {

        assertThrows(
                NullPointerException.class,
                () -> locker.lockExpiredAttempt(null)
        );

        verifyNoInteractions(
                nodes,
                commands,
                attempts,
                entityManager,
                clock
        );
    }

    @Test
    void shouldReturnNotFoundForMissingOwnership() {

        when(attempts.findRecoveryOwnership(ATTEMPT_ID))
                .thenReturn(Optional.empty());

        assertEquals(
                CommandRecoveryLockResult.Status.NOT_FOUND,
                locker.lockExpiredAttempt(ATTEMPT_ID).status()
        );

        verifyNoInteractions(
                nodes,
                commands,
                entityManager,
                clock
        );
    }

    @Test
    void shouldReturnNotFoundForMissingNode() {

        when(nodes.findByIdForUpdate(NODE_ID))
                .thenReturn(Optional.empty());

        assertEquals(
                CommandRecoveryLockResult.Status.NOT_FOUND,
                locker.lockExpiredAttempt(ATTEMPT_ID).status()
        );

        verifyNoInteractions(commands, entityManager, clock);
    }

    @Test
    void shouldReturnNotFoundForMissingCommand() {

        when(commands.findByIdForUpdate(COMMAND_ID))
                .thenReturn(Optional.empty());

        assertEquals(
                CommandRecoveryLockResult.Status.NOT_FOUND,
                locker.lockExpiredAttempt(ATTEMPT_ID).status()
        );

        verify(attempts, never())
                .findByIdAndCommandIdForUpdate(
                        any(UUID.class),
                        any(UUID.class)
                );
    }

    @Test
    void shouldReturnNotFoundForMissingAttempt() {

        when(attempts.findByIdAndCommandIdForUpdate(
                ATTEMPT_ID,
                COMMAND_ID
        )).thenReturn(Optional.empty());

        assertEquals(
                CommandRecoveryLockResult.Status.NOT_FOUND,
                locker.lockExpiredAttempt(ATTEMPT_ID).status()
        );

        verifyNoInteractions(clock);
    }

    // ========================================================
    // C. Ownership validation
    // ========================================================

    @Test
    void shouldRejectIncorrectProjectedAttemptId() {

        when(attempts.findRecoveryOwnership(ATTEMPT_ID))
                .thenReturn(Optional.of(
                        new CommandRecoveryOwnership(
                                NODE_ID,
                                COMMAND_ID,
                                UUID.randomUUID()
                        )
                ));

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );

        verifyNoInteractions(nodes, commands);
    }

    @Test
    void shouldRejectIncorrectLockedNodeId() {

        when(node.getId()).thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    @Test
    void shouldRejectIncorrectLockedCommandId() {

        when(command.getId()).thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    @Test
    void shouldRejectCommandBelongingToAnotherNode() {

        when(command.getNodeId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    @Test
    void shouldRejectIncorrectLockedAttemptId() {

        when(attempt.getId()).thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    @Test
    void shouldRejectAttemptBelongingToAnotherCommand() {

        when(attempt.getCommandId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    // ========================================================
    // D. Lifecycle revalidation
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandStatus.class,
            names = "CLAIMED",
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldIgnoreNonClaimedCommands(
            CommandStatus status
    ) {

        when(command.getStatus()).thenReturn(status);

        assertEquals(
                CommandRecoveryLockResult.Status.UNCHANGED,
                locker.lockExpiredAttempt(ATTEMPT_ID).status()
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = "CLAIMED",
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldIgnoreInactiveAttempts(
            CommandAttemptStatus status
    ) {

        when(attempt.getStatus()).thenReturn(status);

        assertEquals(
                CommandRecoveryLockResult.Status.UNCHANGED,
                locker.lockExpiredAttempt(ATTEMPT_ID).status()
        );
    }

    @Test
    void shouldIgnoreAttemptWithValidLease() {

        when(attempt.isLeaseExpiredAt(NOW))
                .thenReturn(false);

        assertEquals(
                CommandRecoveryLockResult.Status.UNCHANGED,
                locker.lockExpiredAttempt(ATTEMPT_ID).status()
        );
    }

    @Test
    void shouldPrepareRecoveryAtExactLeaseDeadline() {

        when(clock.instant())
                .thenReturn(LEASE_EXPIRES_AT);

        when(attempt.isLeaseExpiredAt(LEASE_EXPIRES_AT))
                .thenReturn(true);

        assertTrue(
                locker.lockExpiredAttempt(ATTEMPT_ID).isReady()
        );
    }

    @Test
    void shouldRejectIncorrectActiveAttemptNumber() {

        when(command.getAttemptCount()).thenReturn(2);

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    @Test
    void shouldRejectAttemptClaimBeforeAvailability() {

        when(command.getAvailableAt())
                .thenReturn(CLAIMED_AT.plusSeconds(1));

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    @Test
    void shouldRejectLeaseBeyondCommandDeadline() {

        when(attempt.getLeaseExpiresAt())
                .thenReturn(COMMAND_EXPIRES_AT.plusSeconds(1));

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    // ========================================================
    // E. Server timestamp validation
    // ========================================================

    @Test
    void shouldRejectTimeBeforeCommandUpdate() {

        when(command.getUpdatedAt())
                .thenReturn(NOW.plusSeconds(1));

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    @Test
    void shouldRejectTimeBeforeAttemptUpdate() {

        when(attempt.getUpdatedAt())
                .thenReturn(NOW.plusSeconds(1));

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    @Test
    void shouldRejectTimeBeforeAttemptClaim() {

        when(clock.instant())
                .thenReturn(CLAIMED_AT.minusSeconds(1));

        assertThrows(
                IllegalStateException.class,
                () -> locker.lockExpiredAttempt(ATTEMPT_ID)
        );
    }

    @Test
    void shouldNormalizeRecoveryTimeToMicroseconds() {

        Instant original = NOW.plusNanos(123456789);

        Instant normalized =
                original.truncatedTo(ChronoUnit.MICROS);

        when(clock.instant()).thenReturn(original);

        when(attempt.isLeaseExpiredAt(normalized))
                .thenReturn(true);

        assertEquals(
                normalized,
                locker.lockExpiredAttempt(ATTEMPT_ID)
                        .requireContext()
                        .recoveryTime()
        );

        verify(attempt).isLeaseExpiredAt(normalized);
    }

    // ========================================================
    // F. Persistence failure propagation
    // ========================================================

    @Test
    void shouldPropagateOwnershipQueryFailure() {

        var failure = new PersistenceException("Query failed");

        when(attempts.findRecoveryOwnership(ATTEMPT_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> locker.lockExpiredAttempt(ATTEMPT_ID)
                )
        );
    }

    @Test
    void shouldPropagateNodeLockFailure() {

        var failure = new PersistenceException("Lock failed");

        when(nodes.findByIdForUpdate(NODE_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> locker.lockExpiredAttempt(ATTEMPT_ID)
                )
        );
    }

    @Test
    void shouldPropagateCommandLockFailure() {

        var failure = new PersistenceException("Lock failed");

        when(commands.findByIdForUpdate(COMMAND_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> locker.lockExpiredAttempt(ATTEMPT_ID)
                )
        );
    }

    @Test
    void shouldPropagateAttemptLockFailure() {

        var failure = new PersistenceException("Lock failed");

        when(attempts.findByIdAndCommandIdForUpdate(
                ATTEMPT_ID,
                COMMAND_ID
        )).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> locker.lockExpiredAttempt(ATTEMPT_ID)
                )
        );
    }

    @Test
    void shouldPropagateRefreshFailure() {

        var failure = new PersistenceException("Refresh failed");

        doThrow(failure)
                .when(entityManager)
                .refresh(
                        attempt,
                        LockModeType.PESSIMISTIC_WRITE
                );

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> locker.lockExpiredAttempt(ATTEMPT_ID)
                )
        );
    }

    // ========================================================
    // G. Recovery result contracts
    // ========================================================

    @Test
    void shouldExposeContextForReadyResult() {

        var context = new CommandRecoveryContext(
                node,
                command,
                attempt,
                NOW
        );

        var result = CommandRecoveryLockResult.ready(context);

        assertTrue(result.isReady());

        assertSame(context, result.requireContext());

        assertEquals(
                Optional.of(context),
                result.optionalContext()
        );
    }

    @Test
    void shouldRejectReadyResultWithoutContext() {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandRecoveryLockResult.ready(null)
        );
    }

    @Test
    void shouldRejectContextForInactiveResult() {

        var context = new CommandRecoveryContext(
                node,
                command,
                attempt,
                NOW
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandRecoveryLockResult(
                        CommandRecoveryLockResult.Status.UNCHANGED,
                        context
                )
        );
    }

    @Test
    void shouldRejectNullLockStatus() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryLockResult(null, null)
        );
    }

    @Test
    void shouldNotExposeContextForMissingCandidate() {

        var result = CommandRecoveryLockResult.notFound();

        assertFalse(result.isReady());

        assertTrue(result.optionalContext().isEmpty());

        assertThrows(
                IllegalStateException.class,
                result::requireContext
        );
    }

    @Test
    void shouldNotExposeContextForUnchangedCandidate() {

        var result = CommandRecoveryLockResult.unchanged();

        assertFalse(result.isReady());

        assertTrue(result.optionalContext().isEmpty());

        assertThrows(
                IllegalStateException.class,
                result::requireContext
        );
    }

    @Test
    void shouldRejectContextWithIncorrectNodeOwnership() {

        when(command.getNodeId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandRecoveryContext(
                        node,
                        command,
                        attempt,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectContextWithIncorrectAttemptOwnership() {

        when(attempt.getCommandId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandRecoveryContext(
                        node,
                        command,
                        attempt,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectNullContextTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryContext(
                        node,
                        command,
                        attempt,
                        null
                )
        );
    }
}