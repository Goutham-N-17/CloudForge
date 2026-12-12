package com.cloudforge.agent.dto;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Represents a Control Plane acknowledgement of an
 * accepted command execution result.
 *
 * Structural validation is performed during construction.
 *
 * Assignment and submission matching must be performed
 * before treating the acknowledgement as valid.
 *
 * This DTO does not perform authentication, networking
 * or command execution.
 */
public record AgentCommandResultResponse(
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

    public AgentCommandResultResponse {

        Objects.requireNonNull(
                commandId,
                "Command ID is required"
        );

        Objects.requireNonNull(
                attemptId,
                "Command attempt ID is required"
        );

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        if (registrationEpoch <= 0) {
            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        Objects.requireNonNull(
                commandStatus,
                "Command status is required"
        );

        Objects.requireNonNull(
                attemptStatus,
                "Command attempt status is required"
        );

        if (attemptNumber < CommandLimits.MIN_ATTEMPTS
                || attemptNumber > CommandLimits.MAX_ATTEMPTS) {

            throw new IllegalArgumentException(
                    "Invalid command attempt number"
            );
        }

        Objects.requireNonNull(
                finishedAt,
                "Command attempt completion timestamp is required"
        );

        validateTimestampPrecision(finishedAt);

        validateStatusCombination(
                commandStatus,
                attemptStatus
        );
    }

    // ========================================================
    // B. Timestamp precision validation
    // ========================================================

    private static void validateTimestampPrecision(
            Instant finishedAt
    ) {

        if (finishedAt.getNano() % 1_000 != 0) {

            throw new IllegalArgumentException(
                    "Command attempt completion timestamp "
                            + "must have microsecond precision"
            );
        }
    }

    // ========================================================
    // C. Lifecycle status validation
    // ========================================================

    private static void validateStatusCombination(
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus
    ) {

        switch (attemptStatus) {

            case SUCCEEDED -> {

                if (commandStatus != CommandStatus.SUCCEEDED) {
                    throw new IllegalArgumentException(
                            "Successful attempt requires "
                                    + "a successful command"
                    );
                }
            }

            case FAILED -> {

                if (commandStatus != CommandStatus.FAILED) {
                    throw new IllegalArgumentException(
                            "Failed attempt requires "
                                    + "a failed command"
                    );
                }
            }

            default -> throw new IllegalArgumentException(
                    "Unsupported acknowledged attempt status"
            );
        }
    }

    // ========================================================
    // D. Original assignment identity matching
    // ========================================================

    /**
     * Checks whether the acknowledgement belongs to
     * the supplied original command assignment.
     */
    public boolean matchesAssignment(
            AgentCommandAssignment assignment
    ) {

        if (assignment == null) {
            return false;
        }

        return commandId.equals(assignment.commandId())
                && attemptId.equals(assignment.attemptId())
                && nodeId.equals(assignment.nodeId())
                && registrationEpoch
                        == assignment.registrationEpoch()
                && attemptNumber
                        == assignment.attemptNumber();
    }

    // ========================================================
    // E. Authoritative completion window validation
    // ========================================================

    /**
     * Checks whether the reported completion timestamp
     * falls within the original assignment's lease and
     * absolute command validity window.
     *
     * The timestamp is supplied by the Control Plane.
     * The Agent's current local clock is not used here.
     */
    public boolean hasValidCompletionTimeFor(
            AgentCommandAssignment assignment
    ) {

        if (assignment == null) {
            return false;
        }

        return !finishedAt.isBefore(assignment.claimedAt())
                && finishedAt.isBefore(
                        assignment.leaseExpiresAt()
                )
                && finishedAt.isBefore(
                        assignment.commandExpiresAt()
                );
    }

    // ========================================================
    // F. Submitted result matching
    // ========================================================

    /**
     * Checks the acknowledgement against the identity
     * and execution status of the submitted result.
     *
     * The response intentionally does not contain
     * the raw lease token or execution result contents.
     */
    public boolean matchesSubmission(
            AgentCommandResultRequest request
    ) {

        if (request == null) {
            return false;
        }

        return attemptId.equals(request.attemptId())
                && registrationEpoch
                        == request.registrationEpoch()
                && attemptStatus == request.status();
    }

    // ========================================================
    // G. Combined acknowledgement verification
    // ========================================================

    /**
     * Verifies that the acknowledgement corresponds to
     * both the original assignment and submitted result.
     *
     * This is a consistency check, not independent
     * proof of remote database persistence.
     */
    public boolean acknowledges(
            AgentCommandAssignment assignment,
            AgentCommandResultRequest request
    ) {

        if (assignment == null || request == null) {
            return false;
        }

        return matchesAssignment(assignment)
                && matchesSubmission(request)
                && assignment.leaseToken()
                        .equals(request.leaseToken())
                && hasValidCompletionTimeFor(assignment);
    }

    // ========================================================
    // H. Acknowledgement status helpers
    // ========================================================

    public boolean isSucceeded() {

        return attemptStatus == CommandAttemptStatus.SUCCEEDED;
    }

    public boolean isFailed() {

        return attemptStatus == CommandAttemptStatus.FAILED;
    }

    public boolean isNewlyAccepted() {

        return !idempotentReplay;
    }
}