package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Evaluates whether an authorized command result submission
 * is an identical replay of an already persisted result.
 *
 * <p>The caller must authenticate the node, acquire the
 * appropriate database locks, validate execution authorization
 * and validate the submitted result before invoking this policy.</p>
 *
 * <p>A replay never performs another lifecycle transition
 * or changes the original completion timestamp.</p>
 *
 * <p>This policy does not acquire database locks, modify
 * persistent entities or perform command execution.</p>
 */
@Component
public final class CommandResultReplayPolicy {

    // ========================================================
    // A. Public replay evaluation
    // ========================================================

    /**
     * Returns the persisted acknowledgement when the submission
     * is an identical authorized replay.
     *
     * <p>An empty Optional indicates that neither the command
     * nor the attempt has a successful or failed terminal
     * result. The caller must still validate eligibility
     * before accepting a new result.</p>
     *
     * <p>Conflicting terminal submissions are rejected.</p>
     */
    public Optional<CommandResultResponse> evaluateReplay(
            Command command,
            CommandAttempt attempt,
            CommandResultRequest request
    ) {

        Objects.requireNonNull(
                command,
                "Command is required"
        );

        Objects.requireNonNull(
                attempt,
                "Command attempt is required"
        );

        Objects.requireNonNull(
                request,
                "Command result request is required"
        );

        validateExecutionIdentity(
                command,
                attempt,
                request
        );

        if (!hasPersistedResultState(
                command,
                attempt
        )) {

            return Optional.empty();
        }

        validatePersistedStatus(
                command,
                attempt,
                request
        );

        validatePersistedResult(
                attempt,
                request
        );

        validatePersistedCompletionTime(
                command,
                attempt
        );

        return Optional.of(
                createReplayResponse(
                        command,
                        attempt
                )
        );
    }

    // ========================================================
    // B. Execution identity consistency
    // ========================================================

    private static void validateExecutionIdentity(
            Command command,
            CommandAttempt attempt,
            CommandResultRequest request
    ) {

        if (!command.getId().equals(
                attempt.getCommandId()
        ) || !request.attemptId().equals(
                attempt.getId()
        )) {

            throw rejected(
                    CommandResultRejectionReason
                            .ATTEMPT_NOT_FOUND
            );
        }

        if (attempt.getAttemptNumber()
                != command.getAttemptCount()) {

            throw rejected(
                    CommandResultRejectionReason
                            .STALE_ATTEMPT
            );
        }

        if (!attempt.matchesRegistrationEpoch(
                request.registrationEpoch()
        )) {

            throw rejected(
                    CommandResultRejectionReason
                            .ATTEMPT_EPOCH_MISMATCH
            );
        }
    }

    // ========================================================
    // C. Persisted result state detection
    // ========================================================

    private static boolean hasPersistedResultState(
            Command command,
            CommandAttempt attempt
    ) {

        CommandStatus commandStatus =
                command.getStatus();

        CommandAttemptStatus attemptStatus =
                attempt.getStatus();

        return commandStatus == CommandStatus.SUCCEEDED

                || commandStatus == CommandStatus.FAILED

                || attemptStatus
                        == CommandAttemptStatus.SUCCEEDED

                || attemptStatus
                        == CommandAttemptStatus.FAILED;
    }

    // ========================================================
    // D. Terminal status consistency
    // ========================================================

    private static void validatePersistedStatus(
            Command command,
            CommandAttempt attempt,
            CommandResultRequest request
    ) {

        boolean successfulReplay =

                command.getStatus()
                        == CommandStatus.SUCCEEDED

                && attempt.getStatus()
                        == CommandAttemptStatus.SUCCEEDED

                && request.status()
                        == CommandAttemptStatus.SUCCEEDED;

        boolean failedReplay =

                command.getStatus()
                        == CommandStatus.FAILED

                && attempt.getStatus()
                        == CommandAttemptStatus.FAILED

                && request.status()
                        == CommandAttemptStatus.FAILED;

        if (!successfulReplay && !failedReplay) {

            throw rejected(
                    CommandResultRejectionReason
                            .RESULT_MISMATCH
            );
        }
    }

    // ========================================================
    // E. Persisted result equality
    // ========================================================

    private static void validatePersistedResult(
            CommandAttempt attempt,
            CommandResultRequest request
    ) {

        boolean sameResult =
                Objects.equals(
                        attempt.getResult(),
                        request.result()
                );

        boolean sameErrorCode =
                Objects.equals(
                        attempt.getErrorCode(),
                        request.errorCode()
                );

        boolean sameErrorMessage =
                Objects.equals(
                        attempt.getErrorMessage(),
                        request.errorMessage()
                );

        if (!sameResult
                || !sameErrorCode
                || !sameErrorMessage) {

            throw rejected(
                    CommandResultRejectionReason
                            .RESULT_MISMATCH
            );
        }
    }

    // ========================================================
    // F. Persisted completion timestamp validation
    // ========================================================

    private static void validatePersistedCompletionTime(
            Command command,
            CommandAttempt attempt
    ) {

        Instant finishedAt =
                attempt.getFinishedAt();

        Instant completedAt =
                command.getCompletedAt();

        if (finishedAt == null
                || completedAt == null) {

            throw rejected(
                    CommandResultRejectionReason
                            .INVALID_COMPLETION_TIME
            );
        }

        boolean matchingCompletionTimes =
                finishedAt.equals(completedAt);

        boolean validPrecision =
                finishedAt.getNano() % 1000 == 0;

        boolean completedAfterClaim =
                !finishedAt.isBefore(
                        attempt.getClaimedAt()
                );

        boolean completedBeforeLeaseExpiration =
                finishedAt.isBefore(
                        attempt.getLeaseExpiresAt()
                );

        boolean completedBeforeCommandExpiration =
                finishedAt.isBefore(
                        command.getExpiresAt()
                );

        if (!matchingCompletionTimes

                || !validPrecision

                || !completedAfterClaim

                || !completedBeforeLeaseExpiration

                || !completedBeforeCommandExpiration) {

            throw rejected(
                    CommandResultRejectionReason
                            .INVALID_COMPLETION_TIME
            );
        }
    }

    // ========================================================
    // G. Replay acknowledgement construction
    // ========================================================

    private static CommandResultResponse createReplayResponse(
            Command command,
            CommandAttempt attempt
    ) {

        return new CommandResultResponse(

                command.getId(),

                attempt.getId(),

                command.getNodeId(),

                attempt.getRegistrationEpoch(),

                command.getStatus(),

                attempt.getStatus(),

                attempt.getAttemptNumber(),

                attempt.getFinishedAt(),

                true
        );
    }

    // ========================================================
    // H. Sanitized rejection
    // ========================================================

    private static CommandResultRejectedException rejected(
            CommandResultRejectionReason reason
    ) {

        return new CommandResultRejectedException(
                reason
        );
    }
}