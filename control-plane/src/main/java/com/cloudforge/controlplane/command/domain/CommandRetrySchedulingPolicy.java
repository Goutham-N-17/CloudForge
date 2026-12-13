package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandStatus;

import com.cloudforge.controlplane.command.entity.Command;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Objects;

/**
 * Determines and applies the next logical command
 * state after an execution lease has expired.
 *
 * The caller must hold the appropriate database locks
 * and must already have transitioned the command
 * into RECONCILING.
 *
 * This policy does not perform database operations,
 * allocate execution attempts or generate lease tokens.
 */
@Component
public final class CommandRetrySchedulingPolicy {

    private final CommandRetrySafetyPolicy safetyPolicy;

    private final CommandRetryBackoffPolicy backoffPolicy;

    public CommandRetrySchedulingPolicy(
            CommandRetrySafetyPolicy safetyPolicy,
            CommandRetryBackoffPolicy backoffPolicy
    ) {

        this.safetyPolicy =
                Objects.requireNonNull(safetyPolicy);

        this.backoffPolicy =
                Objects.requireNonNull(backoffPolicy);
    }

    /**
     * Applies the appropriate retry decision after
     * an execution attempt has expired.
     */
    public CommandRecoveryOutcome scheduleAfterLeaseExpiration(
            Command command,
            Instant recoveryTime
    ) {

        Objects.requireNonNull(
                command,
                "Recovery command is required"
        );

        Instant now = Objects.requireNonNull(
                recoveryTime,
                "Recovery timestamp is required"
        ).truncatedTo(ChronoUnit.MICROS);

        // 1. Validate the command lifecycle state.

        if (command.getStatus()
                != CommandStatus.RECONCILING) {

            throw new IllegalStateException(
                    "Retry scheduling requires reconciliation"
            );
        }

        if (now.isBefore(command.getUpdatedAt())) {

            throw new IllegalStateException(
                    "Retry time precedes command state"
            );
        }

        // 2. Never automatically retry unsafe commands.

        if (!safetyPolicy.isSafeToRetry(
                command.getCommandType()
        )) {

            return CommandRecoveryOutcome
                    .RECONCILIATION_REQUIRED;
        }

        // 3. Enforce the remaining attempt budget.

        if (!command.hasRemainingAttempts()) {

            command.markFailed(now);

            return CommandRecoveryOutcome
                    .RETRY_EXHAUSTED;
        }

        // 4. Calculate the bounded retry delay.

        Duration delay =
                backoffPolicy.calculateDelay(
                        command.getAttemptCount()
                );

        Instant retryAt = now.plus(delay)
                .truncatedTo(ChronoUnit.MICROS);

        // 5. Enforce the exclusive command deadline.

        if (!retryAt.isBefore(command.getExpiresAt())) {

            command.markFailed(now);

            return CommandRecoveryOutcome
                    .RETRY_DEADLINE_EXCEEDED;
        }

        // 6. Validate existing domain invariants.

        if (!command.canScheduleRetryAt(
                retryAt,
                now
        )) {

            throw new IllegalStateException(
                    "Command retry eligibility invariant violated"
            );
        }

        // 7. Schedule another execution opportunity.

        command.scheduleRetry(
                retryAt,
                now
        );

        return CommandRecoveryOutcome.RETRY_SCHEDULED;
    }
}