package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.domain.CommandRecoveryContext;
import com.cloudforge.controlplane.command.domain.CommandRecoveryLockResult;
import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;
import com.cloudforge.controlplane.command.domain.CommandRetrySchedulingPolicy;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.node.entity.Node;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.PessimisticLockException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.InOrder;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandRecoveryTransactionTest {

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID COMMAND_ID =
            UUID.randomUUID();

    private static final UUID ATTEMPT_ID =
            UUID.randomUUID();

    private static final Instant RECOVERY_TIME =
            Instant.parse("2026-12-13T07:30:00.123456Z");

    private CommandRecoveryLocker locker;

    private CommandLifecycleCoordinator coordinator;

    private CommandRetrySchedulingPolicy retrySchedulingPolicy;

    private EntityManager entityManager;

    private Node node;

    private Command command;

    private CommandAttempt attempt;

    private CommandRecoveryContext context;

    private CommandRecoveryTransaction transaction;

    @BeforeEach
    void setUp() {

        locker = mock(CommandRecoveryLocker.class);

        coordinator =
                mock(CommandLifecycleCoordinator.class);

        retrySchedulingPolicy =
                mock(CommandRetrySchedulingPolicy.class);

        entityManager = mock(EntityManager.class);

        node = mock(Node.class);

        command = mock(Command.class);

        attempt = mock(CommandAttempt.class);

        when(node.getId()).thenReturn(NODE_ID);

        when(command.getId()).thenReturn(COMMAND_ID);

        when(command.getNodeId()).thenReturn(NODE_ID);

        when(attempt.getId()).thenReturn(ATTEMPT_ID);

        when(attempt.getCommandId())
                .thenReturn(COMMAND_ID);

        context = new CommandRecoveryContext(
                node,
                command,
                attempt,
                RECOVERY_TIME
        );

        transaction = new CommandRecoveryTransaction(
                locker,
                coordinator,
                retrySchedulingPolicy,
                entityManager
        );

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenReturn(
                        CommandRecoveryLockResult.ready(context)
                );

        when(retrySchedulingPolicy.scheduleAfterLeaseExpiration(
                command,
                RECOVERY_TIME
        )).thenReturn(
                CommandRecoveryOutcome.RETRY_SCHEDULED
        );
    }

    // ========================================================
    // A. Constructor validation
    // ========================================================

    @Test
    void shouldRejectNullLocker() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryTransaction(
                        null,
                        coordinator,
                        retrySchedulingPolicy,
                        entityManager
                )
        );
    }

    @Test
    void shouldRejectNullCoordinator() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryTransaction(
                        locker,
                        null,
                        retrySchedulingPolicy,
                        entityManager
                )
        );
    }

    @Test
    void shouldRejectNullRetrySchedulingPolicy() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryTransaction(
                        locker,
                        coordinator,
                        null,
                        entityManager
                )
        );
    }

    @Test
    void shouldRejectNullEntityManager() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryTransaction(
                        locker,
                        coordinator,
                        retrySchedulingPolicy,
                        null
                )
        );
    }

    // ========================================================
    // B. Input validation
    // ========================================================

    @Test
    void shouldRejectNullAttemptId() {

        assertThrows(
                NullPointerException.class,
                () -> transaction.recoverExpiredLease(null)
        );

        verifyNoInteractions(
                locker,
                coordinator,
                retrySchedulingPolicy,
                entityManager
        );
    }

    // ========================================================
    // C. Successful recovery outcomes
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandRecoveryOutcome.class,
            names = {
                    "RETRY_SCHEDULED",
                    "RETRY_EXHAUSTED",
                    "RETRY_DEADLINE_EXCEEDED",
                    "RECONCILIATION_REQUIRED"
            }
    )
    void shouldReturnFinalRecoveryOutcome(
            CommandRecoveryOutcome expected
    ) {

        when(retrySchedulingPolicy.scheduleAfterLeaseExpiration(
                command,
                RECOVERY_TIME
        )).thenReturn(expected);

        assertEquals(
                expected,
                transaction.recoverExpiredLease(ATTEMPT_ID)
        );

        verify(coordinator).expireLease(
                command,
                attempt,
                RECOVERY_TIME
        );

        verify(retrySchedulingPolicy)
                .scheduleAfterLeaseExpiration(
                        command,
                        RECOVERY_TIME
                );

        verify(entityManager).flush();
    }

    @Test
    void shouldResolveRequestedAttemptExactlyOnce() {

        transaction.recoverExpiredLease(ATTEMPT_ID);

        verify(locker, times(1))
                .lockExpiredAttempt(ATTEMPT_ID);

        verifyNoMoreInteractions(locker);
    }

    @Test
    void shouldExpireLockedCommandAndAttempt() {

        transaction.recoverExpiredLease(ATTEMPT_ID);

        verify(coordinator, times(1))
                .expireLease(
                        command,
                        attempt,
                        RECOVERY_TIME
                );

        verifyNoMoreInteractions(coordinator);
    }

    @Test
    void shouldEvaluateRetrySchedulingExactlyOnce() {

        transaction.recoverExpiredLease(ATTEMPT_ID);

        verify(retrySchedulingPolicy, times(1))
                .scheduleAfterLeaseExpiration(
                        command,
                        RECOVERY_TIME
                );

        verifyNoMoreInteractions(retrySchedulingPolicy);
    }

    @Test
    void shouldFlushExactlyOnceAfterScheduling() {

        transaction.recoverExpiredLease(ATTEMPT_ID);

        verify(entityManager, times(1)).flush();

        verifyNoMoreInteractions(entityManager);
    }

    @Test
    void shouldPreserveTransactionOperationOrder() {

        transaction.recoverExpiredLease(ATTEMPT_ID);

        InOrder order = inOrder(
                locker,
                coordinator,
                retrySchedulingPolicy,
                entityManager
        );

        order.verify(locker)
                .lockExpiredAttempt(ATTEMPT_ID);

        order.verify(coordinator)
                .expireLease(
                        command,
                        attempt,
                        RECOVERY_TIME
                );

        order.verify(retrySchedulingPolicy)
                .scheduleAfterLeaseExpiration(
                        command,
                        RECOVERY_TIME
                );

        order.verify(entityManager).flush();

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldUseSameRecoveryTimestampForBothTransitions() {

        Instant customTime =
                RECOVERY_TIME.plusSeconds(10);

        var customContext =
                new CommandRecoveryContext(
                        node,
                        command,
                        attempt,
                        customTime
                );

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenReturn(
                        CommandRecoveryLockResult.ready(
                                customContext
                        )
                );

        when(retrySchedulingPolicy.scheduleAfterLeaseExpiration(
                command,
                customTime
        )).thenReturn(
                CommandRecoveryOutcome.RETRY_SCHEDULED
        );

        transaction.recoverExpiredLease(ATTEMPT_ID);

        verify(coordinator).expireLease(
                command,
                attempt,
                customTime
        );

        verify(retrySchedulingPolicy)
                .scheduleAfterLeaseExpiration(
                        command,
                        customTime
                );
    }

    @Test
    void shouldReturnStateChangingRetryOutcome() {

        var outcome =
                transaction.recoverExpiredLease(ATTEMPT_ID);

        assertTrue(outcome.isStateChanged());

        assertTrue(outcome.isRetryScheduled());

        assertFalse(outcome.requiresReconciliation());

        assertFalse(outcome.isTerminalOutcome());
    }

    // ========================================================
    // D. Missing and stale candidates
    // ========================================================

    @Test
    void shouldReturnNotFoundForMissingCandidate() {

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenReturn(
                        CommandRecoveryLockResult.notFound()
                );

        assertEquals(
                CommandRecoveryOutcome.NOT_FOUND,
                transaction.recoverExpiredLease(ATTEMPT_ID)
        );

        assertNoRecoveryMutation();
    }

    @Test
    void shouldNotFlushMissingCandidate() {

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenReturn(
                        CommandRecoveryLockResult.notFound()
                );

        transaction.recoverExpiredLease(ATTEMPT_ID);

        verify(entityManager, never()).flush();
    }

    @Test
    void shouldReturnUnchangedForIneligibleCandidate() {

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenReturn(
                        CommandRecoveryLockResult.unchanged()
                );

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                transaction.recoverExpiredLease(ATTEMPT_ID)
        );

        assertNoRecoveryMutation();
    }

    @Test
    void shouldNotModifyAlreadyProcessedCandidate() {

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenReturn(
                        CommandRecoveryLockResult.unchanged()
                );

        var outcome =
                transaction.recoverExpiredLease(ATTEMPT_ID);

        assertTrue(outcome.isNoOp());

        assertFalse(outcome.isStateChanged());

        assertNoRecoveryMutation();
    }

    @Test
    void shouldApplyOnlyOneTransitionForSequentialDiscovery() {

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenReturn(
                        CommandRecoveryLockResult.ready(context),
                        CommandRecoveryLockResult.unchanged()
                );

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                transaction.recoverExpiredLease(ATTEMPT_ID)
        );

        assertEquals(
                CommandRecoveryOutcome.UNCHANGED,
                transaction.recoverExpiredLease(ATTEMPT_ID)
        );

        verify(coordinator, times(1))
                .expireLease(
                        command,
                        attempt,
                        RECOVERY_TIME
                );

        verify(retrySchedulingPolicy, times(1))
                .scheduleAfterLeaseExpiration(
                        command,
                        RECOVERY_TIME
                );

        verify(entityManager, times(1)).flush();
    }

    // ========================================================
    // E. Failure propagation
    // ========================================================

    @Test
    void shouldPropagateOwnershipResolutionFailure() {

        var failure =
                new PersistenceException("Query failed");

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        PersistenceException.class,
                        () -> transaction.recoverExpiredLease(
                                ATTEMPT_ID
                        )
                )
        );

        assertNoRecoveryMutation();
    }

    @Test
    void shouldPropagatePessimisticLockFailure() {

        var failure =
                new PessimisticLockException("Lock failed");

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        PessimisticLockException.class,
                        () -> transaction.recoverExpiredLease(
                                ATTEMPT_ID
                        )
                )
        );

        assertNoRecoveryMutation();
    }

    @Test
    void shouldPropagateLockerInvariantViolation() {

        var failure =
                new IllegalStateException(
                        "Recovery ownership mismatch"
                );

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> transaction.recoverExpiredLease(
                                ATTEMPT_ID
                        )
                )
        );

        assertNoRecoveryMutation();
    }

    @Test
    void shouldPropagateLifecycleTransitionFailure() {

        var failure =
                new IllegalStateException(
                        "Invalid lifecycle transition"
                );

        doThrow(failure)
                .when(coordinator)
                .expireLease(
                        command,
                        attempt,
                        RECOVERY_TIME
                );

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> transaction.recoverExpiredLease(
                                ATTEMPT_ID
                        )
                )
        );

        verifyNoInteractions(
                retrySchedulingPolicy,
                entityManager
        );
    }

    @Test
    void shouldPropagateRetrySchedulingFailure() {

        var failure =
                new IllegalStateException(
                        "Retry scheduling failed"
                );

        when(retrySchedulingPolicy.scheduleAfterLeaseExpiration(
                command,
                RECOVERY_TIME
        )).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> transaction.recoverExpiredLease(
                                ATTEMPT_ID
                        )
                )
        );

        verify(coordinator).expireLease(
                command,
                attempt,
                RECOVERY_TIME
        );

        verifyNoInteractions(entityManager);
    }

    @Test
    void shouldNotRepeatFailedRetryScheduling() {

        when(retrySchedulingPolicy.scheduleAfterLeaseExpiration(
                command,
                RECOVERY_TIME
        )).thenThrow(
                new IllegalStateException(
                        "Retry scheduling failed"
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> transaction.recoverExpiredLease(
                        ATTEMPT_ID
                )
        );

        verify(retrySchedulingPolicy, times(1))
                .scheduleAfterLeaseExpiration(
                        command,
                        RECOVERY_TIME
                );

        verify(coordinator, times(1))
                .expireLease(
                        command,
                        attempt,
                        RECOVERY_TIME
                );

        verifyNoInteractions(entityManager);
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
                        () -> transaction.recoverExpiredLease(
                                ATTEMPT_ID
                        )
                )
        );

        verify(coordinator).expireLease(
                command,
                attempt,
                RECOVERY_TIME
        );

        verify(retrySchedulingPolicy)
                .scheduleAfterLeaseExpiration(
                        command,
                        RECOVERY_TIME
                );
    }

    @Test
    void shouldNotAutomaticallyRetryAfterLockFailure() {

        when(locker.lockExpiredAttempt(ATTEMPT_ID))
                .thenThrow(
                        new PessimisticLockException(
                                "Lock failed"
                        )
                );

        assertThrows(
                PessimisticLockException.class,
                () -> transaction.recoverExpiredLease(
                        ATTEMPT_ID
                )
        );

        verify(locker, times(1))
                .lockExpiredAttempt(ATTEMPT_ID);

        assertNoRecoveryMutation();
    }

    @Test
    void shouldNotRepeatTransitionAfterFlushFailure() {

        doThrow(
                new PersistenceException("Flush failed")
        ).when(entityManager).flush();

        assertThrows(
                PersistenceException.class,
                () -> transaction.recoverExpiredLease(
                        ATTEMPT_ID
                )
        );

        verify(coordinator, times(1))
                .expireLease(
                        command,
                        attempt,
                        RECOVERY_TIME
                );

        verify(retrySchedulingPolicy, times(1))
                .scheduleAfterLeaseExpiration(
                        command,
                        RECOVERY_TIME
                );

        verify(entityManager, times(1)).flush();
    }

    // ========================================================
    // F. Transaction annotation contracts
    // ========================================================

    private Transactional transactionAnnotation()
            throws NoSuchMethodException {

        var method =
                CommandRecoveryTransaction.class.getMethod(
                        "recoverExpiredLease",
                        UUID.class
                );

        var annotation =
                method.getAnnotation(Transactional.class);

        assertNotNull(annotation);

        return annotation;
    }

    @Test
    void shouldDeclareTransactionalRecovery()
            throws NoSuchMethodException {

        assertNotNull(transactionAnnotation());
    }

    @Test
    void shouldRequireIndependentTransaction()
            throws NoSuchMethodException {

        assertEquals(
                Propagation.REQUIRES_NEW,
                transactionAnnotation().propagation()
        );
    }

    @Test
    void shouldUseReadCommittedIsolation()
            throws NoSuchMethodException {

        assertEquals(
                Isolation.READ_COMMITTED,
                transactionAnnotation().isolation()
        );
    }

    @Test
    void shouldAllowTransactionalWrites()
            throws NoSuchMethodException {

        assertFalse(transactionAnnotation().readOnly());
    }

    // ========================================================
    // G. Independent candidate processing
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 5, 10})
    void shouldDelegateEachRecoveryInvocation(
            int invocationCount
    ) {

        for (int index = 0;
             index < invocationCount;
             index++) {

            transaction.recoverExpiredLease(ATTEMPT_ID);
        }

        verify(locker, times(invocationCount))
                .lockExpiredAttempt(ATTEMPT_ID);

        verify(coordinator, times(invocationCount))
                .expireLease(
                        command,
                        attempt,
                        RECOVERY_TIME
                );

        verify(retrySchedulingPolicy, times(invocationCount))
                .scheduleAfterLeaseExpiration(
                        command,
                        RECOVERY_TIME
                );

        verify(entityManager, times(invocationCount))
                .flush();
    }

    @Test
    void shouldProcessIndependentAttemptIdentifiers() {

        UUID otherAttemptId = UUID.randomUUID();

        when(locker.lockExpiredAttempt(otherAttemptId))
                .thenReturn(
                        CommandRecoveryLockResult.notFound()
                );

        assertEquals(
                CommandRecoveryOutcome.RETRY_SCHEDULED,
                transaction.recoverExpiredLease(ATTEMPT_ID)
        );

        assertEquals(
                CommandRecoveryOutcome.NOT_FOUND,
                transaction.recoverExpiredLease(otherAttemptId)
        );

        verify(locker).lockExpiredAttempt(ATTEMPT_ID);

        verify(locker).lockExpiredAttempt(otherAttemptId);

        verify(coordinator, times(1))
                .expireLease(
                        command,
                        attempt,
                        RECOVERY_TIME
                );

        verify(retrySchedulingPolicy, times(1))
                .scheduleAfterLeaseExpiration(
                        command,
                        RECOVERY_TIME
                );

        verify(entityManager, times(1)).flush();
    }

    // ========================================================
    // H. Assertion helper
    // ========================================================

    private void assertNoRecoveryMutation() {

        verifyNoInteractions(
                coordinator,
                retrySchedulingPolicy,
                entityManager
        );
    }
}