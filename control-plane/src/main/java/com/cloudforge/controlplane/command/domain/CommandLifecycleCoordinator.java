package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.fasterxml.jackson.databind.JsonNode;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Coordinates logical command and execution attempt transitions.
 *
 * Callers must provide authenticated, current entities
 * under the appropriate transactional database locks.
 *
 * This component does not perform database operations.
 */
@Component
public final class CommandLifecycleCoordinator {

    // ========================================================
    // A. Attempt allocation
    // ========================================================

    public CommandAttempt claim(
            Command command,
            UUID attemptId,
            long registrationEpoch,
            String leaseTokenHash,
            Duration leaseDuration,
            Instant now
    ) {

        Objects.requireNonNull(command);

        Objects.requireNonNull(leaseDuration);

        Instant transitionTime = normalizeTime(now);

        validateCommandTime(command, transitionTime);

        if (!command.isClaimableAt(transitionTime)) {

            throw new IllegalStateException(
                    "Command is not eligible for claiming"
            );
        }

        if (leaseDuration.isZero()
                || leaseDuration.isNegative()) {

            throw new IllegalArgumentException(
                    "Lease duration must be positive"
            );
        }

        Instant leaseExpiresAt = normalizeTime(
                transitionTime.plus(leaseDuration)
        );

        // Do not allocate a lease beyond the command deadline.

        if (leaseExpiresAt.isAfter(
                command.getExpiresAt()
        )) {

            leaseExpiresAt = command.getExpiresAt();
        }

        int nextAttemptNumber =
                command.getAttemptCount() + 1;

        // Validate and construct the attempt before
        // mutating the logical command.

        CommandAttempt attempt =
                CommandAttempt.createClaimed(
                        attemptId,
                        command.getId(),
                        nextAttemptNumber,
                        registrationEpoch,
                        leaseTokenHash,
                        transitionTime,
                        leaseExpiresAt
                );

        command.markClaimed(transitionTime);

        return attempt;
    }

    // ========================================================
    // B. Successful result
    // ========================================================

    public void succeed(
            Command command,
            CommandAttempt attempt,
            JsonNode result,
            Instant now
    ) {

        Instant transitionTime = normalizeTime(now);

        validateActivePair(
                command,
                attempt,
                transitionTime
        );

        attempt.markSucceeded(
                result,
                transitionTime
        );

        command.markSucceeded(transitionTime);
    }

    // ========================================================
    // C. Definitive failure and optional retry
    // ========================================================

    public void fail(
            Command command,
            CommandAttempt attempt,
            String errorCode,
            String errorMessage,
            JsonNode result,
            boolean safeToRetry,
            Duration retryDelay,
            Instant now
    ) {

        Instant transitionTime = normalizeTime(now);

        validateActivePair(
                command,
                attempt,
                transitionTime
        );

        Objects.requireNonNull(retryDelay);

        if (retryDelay.isNegative()) {

            throw new IllegalArgumentException(
                    "Retry delay cannot be negative"
            );
        }

        Instant retryAt = null;

        boolean retryAllowed = false;

        if (safeToRetry) {

            retryAt = normalizeTime(
                    transitionTime.plus(retryDelay)
            );

            retryAllowed = command.canScheduleRetryAt(
                    retryAt,
                    transitionTime
            );
        }

        // All command-level scheduling calculations
        // occur before mutating either entity.

        attempt.markFailed(
                errorCode,
                errorMessage,
                result,
                transitionTime
        );

        if (retryAllowed) {

            command.scheduleRetry(
                    retryAt,
                    transitionTime
            );

        } else {

            command.markFailed(transitionTime);
        }
    }

    // ========================================================
    // D. Uncertain execution outcome
    // ========================================================

    public void expireLease(
            Command command,
            CommandAttempt attempt,
            Instant now
    ) {

        Instant transitionTime = normalizeTime(now);

        validateActivePair(
                command,
                attempt,
                transitionTime
        );

        attempt.markLeaseExpired(
                transitionTime
        );

        // Lease expiry does not prove execution stopped.

        command.markReconciling(
                transitionTime
        );
    }

    // ========================================================
    // E. Pending command termination
    // ========================================================

    public void cancelPending(
            Command command,
            Instant now
    ) {

        Objects.requireNonNull(command);

        command.cancel(
                normalizeTime(now)
        );
    }

    public void expirePending(
            Command command,
            Instant now
    ) {

        Objects.requireNonNull(command);

        command.markExpired(
                normalizeTime(now)
        );
    }

    // ========================================================
    // F. Cross-entity validation
    // ========================================================

    private void validateActivePair(
            Command command,
            CommandAttempt attempt,
            Instant now
    ) {

        Objects.requireNonNull(command);

        Objects.requireNonNull(attempt);

        if (!command.getId().equals(
                attempt.getCommandId()
        )) {

            throw new IllegalArgumentException(
                    "Attempt does not belong to command"
            );
        }

        if (command.getStatus()
                != CommandStatus.CLAIMED) {

            throw new IllegalStateException(
                    "Command is not claimed"
            );
        }

        if (attempt.getStatus()
                != CommandAttemptStatus.CLAIMED) {

            throw new IllegalStateException(
                    "Attempt is not active"
            );
        }

        if (command.getAttemptCount()
                != attempt.getAttemptNumber()) {

            throw new IllegalStateException(
                    "Attempt is not the current execution attempt"
            );
        }

        if (attempt.getClaimedAt().isBefore(
                command.getAvailableAt()
        )) {

            throw new IllegalStateException(
                    "Attempt claim precedes command availability"
            );
        }

        if (attempt.getLeaseExpiresAt().isAfter(
                command.getExpiresAt()
        )) {

            throw new IllegalStateException(
                    "Attempt lease exceeds command deadline"
            );
        }

        validateCommandTime(command, now);

        if (now.isBefore(attempt.getUpdatedAt())) {

            throw new IllegalArgumentException(
                    "Transition cannot precede attempt update"
            );
        }
    }

    private void validateCommandTime(
            Command command,
            Instant now
    ) {

        if (now.isBefore(command.getUpdatedAt())) {

            throw new IllegalArgumentException(
                    "Transition cannot precede command update"
            );
        }
    }

    private static Instant normalizeTime(
            Instant value
    ) {

        return Objects.requireNonNull(value)
                .truncatedTo(ChronoUnit.MICROS);
    }
}