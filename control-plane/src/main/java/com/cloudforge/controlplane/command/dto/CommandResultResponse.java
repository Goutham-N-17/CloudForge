package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Acknowledges an accepted command execution result.
 *
 * The response represents persisted command and attempt
 * state after successful transactional result processing.
 *
 * An idempotent replay acknowledges a previously accepted
 * result without performing another lifecycle transition.
 *
 * This response must never contain node credentials,
 * lease tokens, execution payloads or error details.
 */
public record CommandResultResponse(

        UUID commandId,

        UUID attemptId,

        UUID nodeId,

        long registrationEpoch,

        CommandStatus commandStatus,

        CommandAttemptStatus attemptStatus,

        int attemptNumber,

        Instant finishedAt,

        boolean idempotentReplay

) {

    // ========================================================
    // A. Canonical constructor
    // ========================================================

    public CommandResultResponse {

        Objects.requireNonNull(
                commandId,
                "Command ID is required");

        Objects.requireNonNull(
                attemptId,
                "Command attempt ID is required");

        Objects.requireNonNull(
                nodeId,
                "Node ID is required");

        if (registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive");
        }

        Objects.requireNonNull(
                commandStatus,
                "Command status is required");

        Objects.requireNonNull(
                attemptStatus,
                "Command attempt status is required");

        if (attemptNumber < CommandLimits.MIN_ATTEMPTS
                || attemptNumber > CommandLimits.MAX_ATTEMPTS) {

            throw new IllegalArgumentException(
                    "Invalid command attempt number");
        }

        Objects.requireNonNull(
                finishedAt,
                "Command attempt completion timestamp is required");

        validateTimestampPrecision(finishedAt);

        validateStatusCombination(
                commandStatus,
                attemptStatus);
    }

    // ========================================================
    // B. Completion timestamp validation
    // ========================================================

    private static void validateTimestampPrecision(
            Instant finishedAt) {

        if (finishedAt.getNano() % 1_000 != 0) {

            throw new IllegalArgumentException(
                    "Command attempt completion timestamp "
                            + "must have microsecond precision");
        }
    }

    // ========================================================
    // C. Lifecycle status validation
    // ========================================================

    private static void validateStatusCombination(
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus) {

        switch (attemptStatus) {

            case SUCCEEDED -> {

                if (commandStatus != CommandStatus.SUCCEEDED) {

                    throw new IllegalArgumentException(
                            "Successful attempt requires "
                                    + "a successful command");
                }
            }

            case FAILED -> {

                // D2.09 does not introduce automatic retries.
                //
                // A definitive failed attempt must therefore
                // correspond to a terminal failed command.

                if (commandStatus != CommandStatus.FAILED) {

                    throw new IllegalArgumentException(
                            "Failed attempt requires "
                                    + "a failed command");
                }
            }

            default -> throw new IllegalArgumentException(
                    "Unsupported acknowledged attempt status");
        }
    }

    // ========================================================
    // D. Result acknowledgement helpers
    // ========================================================

    @JsonIgnore
    public boolean isSucceeded() {

        return attemptStatus == CommandAttemptStatus.SUCCEEDED;
    }

    @JsonIgnore
    public boolean isFailed() {

        return attemptStatus == CommandAttemptStatus.FAILED;
    }

    @JsonIgnore
    public boolean isNewlyAccepted() {

        return !idempotentReplay;
    }
}