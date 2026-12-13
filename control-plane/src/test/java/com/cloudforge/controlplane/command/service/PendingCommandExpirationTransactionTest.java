package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandStatus;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.repository.CommandRepository;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.InOrder;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PendingCommandExpirationTransactionTest {

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID COMMAND_ID =
            UUID.randomUUID();

    private static final Instant DEADLINE =
            Instant.parse(
                    "2026-12-13T08:30:00.123456Z"
            );

    private NodeRepository nodes;

    private CommandRepository commands;

    private CommandLifecycleCoordinator coordinator;

    private EntityManager entityManager;

    private Clock clock;

    private Node node;

    private Command command;

    private PendingCommandExpirationTransaction transaction;

    @BeforeEach
    void setUp() {

        nodes = mock(NodeRepository.class);

        commands = mock(CommandRepository.class);

        coordinator =
                mock(CommandLifecycleCoordinator.class);

        entityManager = mock(EntityManager.class);

        clock = mock(Clock.class);

        node = mock(Node.class);

        command = mock(Command.class);

        transaction =
                new PendingCommandExpirationTransaction(
                        nodes,
                        commands,
                        coordinator,
                        entityManager,
                        clock
                );

        when(node.getId()).thenReturn(NODE_ID);

        when(command.getId()).thenReturn(COMMAND_ID);

        when(command.getNodeId()).thenReturn(NODE_ID);

        when(command.getStatus())
                .thenReturn(CommandStatus.PENDING);

        when(command.getUpdatedAt())
                .thenReturn(DEADLINE.minusSeconds(60));

        when(command.isExpiredAt(any(Instant.class)))
                .thenAnswer(invocation -> {

                    Instant timestamp =
                            invocation.getArgument(0);

                    return !timestamp.isBefore(DEADLINE);
                });

        when(clock.instant()).thenReturn(DEADLINE);

        when(commands.findNodeIdByCommandId(COMMAND_ID))
                .thenReturn(Optional.of(NODE_ID));

        when(nodes.findByIdForUpdate(NODE_ID))
                .thenReturn(Optional.of(node));

        when(commands.findByIdForUpdate(COMMAND_ID))
                .thenReturn(Optional.of(command));
    }

    // ========================================================
    // A. Input validation
    // ========================================================

    @Test
    void shouldRejectNullCommandId() {

        assertThrows(
                NullPointerException.class,
                () -> transaction.expirePendingCommand(null)
        );

        verifyNoInteractions(
                nodes,
                commands,
                coordinator,
                entityManager,
                clock
        );
    }

    // ========================================================
    // B. Successful pending expiration
    // ========================================================

    @Test
    void shouldExpirePendingCommandAtDeadline() {

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        verify(coordinator).expirePending(
                command,
                DEADLINE
        );

        verify(entityManager).flush();
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 10, 60, 3600})
    void shouldExpirePendingCommandAfterDeadline(
            long elapsedSeconds
    ) {

        Instant now =
                DEADLINE.plusSeconds(elapsedSeconds);

        when(clock.instant()).thenReturn(now);

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        verify(coordinator).expirePending(command, now);

        verify(entityManager).flush();
    }

    @Test
    void shouldAcquireLocksInEstablishedOrder() {

        transaction.expirePendingCommand(COMMAND_ID);

        InOrder order = inOrder(
                commands,
                nodes,
                entityManager,
                clock,
                coordinator
        );

        order.verify(commands)
                .findNodeIdByCommandId(COMMAND_ID);

        order.verify(nodes)
                .findByIdForUpdate(NODE_ID);

        order.verify(entityManager)
                .refresh(
                        node,
                        LockModeType.PESSIMISTIC_WRITE
                );

        order.verify(commands)
                .findByIdForUpdate(COMMAND_ID);

        order.verify(entityManager)
                .refresh(
                        command,
                        LockModeType.PESSIMISTIC_WRITE
                );

        order.verify(clock).instant();

        order.verify(coordinator)
                .expirePending(command, DEADLINE);

        order.verify(entityManager).flush();
    }

    @Test
    void shouldNormalizeTimeToMicroseconds() {

        Instant original = DEADLINE.plusNanos(999);

        Instant normalized =
                original.truncatedTo(ChronoUnit.MICROS);

        when(clock.instant()).thenReturn(original);

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        verify(command).isExpiredAt(normalized);

        verify(coordinator).expirePending(
                command,
                normalized
        );
    }

    @Test
    void shouldFlushExactlyOnceAfterExpiration() {

        transaction.expirePendingCommand(COMMAND_ID);

        verify(entityManager, times(1)).flush();

        verify(coordinator, times(1))
                .expirePending(command, DEADLINE);
    }

    // ========================================================
    // C. Missing candidates
    // ========================================================

    @Test
    void shouldReturnNotFoundForMissingOwnership() {

        when(commands.findNodeIdByCommandId(COMMAND_ID))
                .thenReturn(Optional.empty());

        assertEquals(
                CommandRecoveryOutcome.NOT_FOUND,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        verifyNoInteractions(
                nodes,
                coordinator,
                entityManager,
                clock
        );
    }

    @Test
    void shouldReturnNotFoundForMissingNode() {

        when(nodes.findByIdForUpdate(NODE_ID))
                .thenReturn(Optional.empty());

        assertEquals(
                CommandRecoveryOutcome.NOT_FOUND,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        verify(commands, never())
                .findByIdForUpdate(any(UUID.class));

        verifyNoInteractions(
                coordinator,
                entityManager,
                clock
        );
    }

    @Test
    void shouldReturnNotFoundForMissingCommand() {

        when(commands.findByIdForUpdate(COMMAND_ID))
                .thenReturn(Optional.empty());

        assertEquals(
                CommandRecoveryOutcome.NOT_FOUND,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        assertNoMutation();

        verifyNoInteractions(clock);
    }

    // ========================================================
    // D. Ownership validation
    // ========================================================

    @Test
    void shouldRejectIncorrectLockedNodeIdentity() {

        when(node.getId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalStateException.class,
                () -> transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        verify(commands, never())
                .findByIdForUpdate(any(UUID.class));

        assertNoMutation();
    }

    @Test
    void shouldRejectIncorrectLockedCommandIdentity() {

        when(command.getId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalStateException.class,
                () -> transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectCommandBelongingToAnotherNode() {

        when(command.getNodeId())
                .thenReturn(UUID.randomUUID());

        assertThrows(
                IllegalStateException.class,
                () -> transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        assertNoMutation();
    }

    // ========================================================
    // E. Lifecycle revalidation
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandStatus.class,
            names = "PENDING",
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldIgnoreNonPendingCommands(
            CommandStatus status
    ) {

        when(command.getStatus()).thenReturn(status);

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        assertNoMutation();

        verifyNoInteractions(clock);
    }

    @Test
    void shouldPreserveCommandBeforeDeadline() {

        when(clock.instant())
                .thenReturn(DEADLINE.minusNanos(1000));

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectServerTimeBeforeCommandUpdate() {

        when(command.getUpdatedAt())
                .thenReturn(DEADLINE.plusSeconds(1));

        assertThrows(
                IllegalStateException.class,
                () -> transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldExpireSameCommandOnlyOnce() {

        when(command.getStatus()).thenReturn(
                CommandStatus.PENDING,
                CommandStatus.EXPIRED
        );

        assertEquals(
                CommandRecoveryOutcome.COMMAND_EXPIRED,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                transaction.expirePendingCommand(
                        COMMAND_ID
                )
        );

        verify(coordinator, times(1))
                .expirePending(command, DEADLINE);

        verify(entityManager, times(1)).flush();
    }

    // ========================================================
    // F. Failure propagation
    // ========================================================

    @Test
    void shouldPropagateOwnershipQueryFailure() {

        var failure =
                new PersistenceException("Query failed");

        when(commands.findNodeIdByCommandId(COMMAND_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> transaction.expirePendingCommand(
                                COMMAND_ID
                        )
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldPropagateNodeLockFailure() {

        var failure =
                new PersistenceException("Node lock failed");

        when(nodes.findByIdForUpdate(NODE_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> transaction.expirePendingCommand(
                                COMMAND_ID
                        )
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldPropagateCommandLockFailure() {

        var failure =
                new PersistenceException(
                        "Command lock failed"
                );

        when(commands.findByIdForUpdate(COMMAND_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> transaction.expirePendingCommand(
                                COMMAND_ID
                        )
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldPropagateRefreshFailure() {

        var failure =
                new PersistenceException("Refresh failed");

        doThrow(failure)
                .when(entityManager)
                .refresh(
                        command,
                        LockModeType.PESSIMISTIC_WRITE
                );

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> transaction.expirePendingCommand(
                                COMMAND_ID
                        )
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldPropagateLifecycleFailure() {

        var failure =
                new IllegalStateException(
                        "Expiration transition failed"
                );

        doThrow(failure)
                .when(coordinator)
                .expirePending(command, DEADLINE);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> transaction.expirePendingCommand(
                                COMMAND_ID
                        )
                )
        );

        verify(entityManager, never()).flush();
    }

    @Test
    void shouldPropagateFlushFailure() {

        var failure =
                new PersistenceException("Flush failed");

        doThrow(failure)
                .when(entityManager)
                .flush();

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> transaction.expirePendingCommand(
                                COMMAND_ID
                        )
                )
        );

        verify(coordinator, times(1))
                .expirePending(command, DEADLINE);
    }

    // ========================================================
    // G. Transaction contract
    // ========================================================

    @Test
    void shouldRequireIndependentWriteTransaction()
            throws NoSuchMethodException {

        var method =
                PendingCommandExpirationTransaction.class
                        .getMethod(
                                "expirePendingCommand",
                                UUID.class
                        );

        var annotation =
                method.getAnnotation(Transactional.class);

        assertNotNull(annotation);

        assertEquals(
                Propagation.REQUIRES_NEW,
                annotation.propagation()
        );

        assertEquals(
                Isolation.READ_COMMITTED,
                annotation.isolation()
        );

        assertFalse(annotation.readOnly());
    }

    // ========================================================
    // H. Assertion helper
    // ========================================================

    private void assertNoMutation() {

        verifyNoInteractions(coordinator);

        verify(entityManager, never()).flush();
    }
}