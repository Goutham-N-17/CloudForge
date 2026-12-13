package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.domain.CommandRecoveryContext;
import com.cloudforge.controlplane.command.domain.CommandRecoveryLockResult;
import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;
import com.cloudforge.controlplane.command.domain.CommandRetrySchedulingPolicy;

import jakarta.persistence.EntityManager;

import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

/**
 * Performs atomic recovery of expired command execution leases.
 *
 * Lease expiration and the resulting retry decision
 * occur within the same independent database transaction.
 *
 * Database locks remain held until the transaction
 * commits or rolls back.
 */
@Service
public class CommandRecoveryTransaction {

    private final CommandRecoveryLocker locker;

    private final CommandLifecycleCoordinator lifecycleCoordinator;

    private final CommandRetrySchedulingPolicy retrySchedulingPolicy;

    private final EntityManager entityManager;

    public CommandRecoveryTransaction(
            CommandRecoveryLocker locker,
            CommandLifecycleCoordinator lifecycleCoordinator,
            CommandRetrySchedulingPolicy retrySchedulingPolicy,
            EntityManager entityManager
    ) {

        this.locker =
                Objects.requireNonNull(locker);

        this.lifecycleCoordinator =
                Objects.requireNonNull(lifecycleCoordinator);

        this.retrySchedulingPolicy =
                Objects.requireNonNull(retrySchedulingPolicy);

        this.entityManager =
                Objects.requireNonNull(entityManager);
    }

    // ========================================================
    // A. Transactional execution lease recovery
    // ========================================================

    /**
     * Recovers an expired execution attempt and determines
     * whether another execution attempt may be scheduled.
     *
     * Missing or stale candidates do not cause mutations.
     *
     * Unexpected failures propagate to the transaction
     * manager so that all changes can be rolled back.
     */
    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED
    )
    public CommandRecoveryOutcome recoverExpiredLease(
            UUID attemptId
    ) {

        Objects.requireNonNull(
                attemptId,
                "Recovery attempt ID is required"
        );

        CommandRecoveryLockResult lockResult =
                locker.lockExpiredAttempt(attemptId);

        return switch (lockResult.status()) {

            case NOT_FOUND ->
                    CommandRecoveryOutcome.NOT_FOUND;

            case UNCHANGED ->
                    CommandRecoveryOutcome.UNCHANGED;

            case READY ->
                    recoverLockedAttempt(
                            lockResult.requireContext()
                    );
        };
    }

    // ========================================================
    // B. Atomic lease expiration and retry scheduling
    // ========================================================

    private CommandRecoveryOutcome recoverLockedAttempt(
            CommandRecoveryContext context
    ) {

        // 1. Expire the current execution attempt.

        lifecycleCoordinator.expireLease(
                context.command(),
                context.attempt(),
                context.recoveryTime()
        );

        // 2. Determine the final logical command state.
        //
        // Safe commands may return to PENDING.
        // Exhausted safe commands become FAILED.
        // Unsafe commands remain RECONCILING.

        CommandRecoveryOutcome outcome =
                retrySchedulingPolicy.scheduleAfterLeaseExpiration(
                        context.command(),
                        context.recoveryTime()
                );

        // 3. Persist both entities together.

        entityManager.flush();

        // 4. Return the final recovery outcome.
        //
        // The Spring transaction proxy commits before
        // returning this outcome to the external caller.

        return outcome;
    }
}