package com.cloudforge.agent.command.execution;

import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.identity.AgentIdentity;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Determines whether an allocated command assignment
 * is locally eligible to begin execution.
 *
 * Validation checks assignment identity, registration
 * generation, temporal validity and remaining lease time.
 *
 * This policy does not establish authoritative server-side
 * lease ownership or guarantee successful result reporting.
 *
 * The execution orchestration layer must invoke this policy
 * immediately before dispatching a command.
 */
public final class CommandExecutionEligibility {

    // ========================================================
    // A. Default execution safety margin
    // ========================================================

    public static final Duration DEFAULT_MINIMUM_REMAINING_LEASE =
            Duration.ofSeconds(2);

    // ========================================================
    // B. Dependencies and configuration
    // ========================================================

    private final Clock clock;

    private final Duration minimumRemainingLease;

    // ========================================================
    // C. Default constructor
    // ========================================================

    public CommandExecutionEligibility() {

        this(
                Clock.systemUTC(),
                DEFAULT_MINIMUM_REMAINING_LEASE
        );
    }

    // ========================================================
    // D. Configurable constructor
    // ========================================================

    public CommandExecutionEligibility(
            Clock clock,
            Duration minimumRemainingLease
    ) {

        this.clock = Objects.requireNonNull(
                clock,
                "Execution clock is required"
        );

        Objects.requireNonNull(
                minimumRemainingLease,
                "Minimum remaining lease is required"
        );

        if (minimumRemainingLease.isZero()
                || minimumRemainingLease.isNegative()) {

            throw new IllegalArgumentException(
                    "Minimum remaining lease must be positive"
            );
        }

        this.minimumRemainingLease =
                minimumRemainingLease;
    }

    // ========================================================
    // E. Configuration inspection
    // ========================================================

    public Duration minimumRemainingLease() {

        return minimumRemainingLease;
    }

    // ========================================================
    // F. Execution eligibility validation
    // ========================================================

    /**
     * Validates whether an assignment may begin
     * local execution under the current identity.
     *
     * @throws CommandExecutionIneligibilityException
     *         if the assignment fails eligibility checks
     *
     * @throws InterruptedException
     *         if the executing thread is interrupted
     *
     * @throws NullPointerException
     *         if identity or assignment is null
     */
    public void validate(
            AgentIdentity identity,
            AgentCommandAssignment assignment
    ) throws CommandExecutionIneligibilityException,
             InterruptedException {

        Objects.requireNonNull(
                identity,
                "Agent identity is required"
        );

        Objects.requireNonNull(
                assignment,
                "Command assignment is required"
        );

        ensureNotInterrupted();

        validateIdentity(
                identity,
                assignment
        );

        // Use one consistent timestamp throughout
        // this eligibility validation.

        Instant now = clock.instant();

        validateTemporalEligibility(
                assignment,
                now
        );

        ensureNotInterrupted();
    }

    // ========================================================
    // G. Assignment identity validation
    // ========================================================

    private static void validateIdentity(
            AgentIdentity identity,
            AgentCommandAssignment assignment
    ) throws CommandExecutionIneligibilityException {

        if (!identity.nodeId().equals(
                assignment.nodeId()
        )) {

            throw new CommandExecutionIneligibilityException(
                    CommandExecutionIneligibilityReason
                            .NODE_ID_MISMATCH
            );
        }

        if (identity.registrationEpoch()
                != assignment.registrationEpoch()) {

            throw new CommandExecutionIneligibilityException(
                    CommandExecutionIneligibilityReason
                            .REGISTRATION_EPOCH_MISMATCH
            );
        }
    }

    // ========================================================
    // H. Temporal execution eligibility
    // ========================================================

    private void validateTemporalEligibility(
            AgentCommandAssignment assignment,
            Instant now
    ) throws CommandExecutionIneligibilityException {

        // Reject assignments whose claim timestamp
        // is later than the current local time.

        if (now.isBefore(
                assignment.claimedAt()
        )) {

            throw new CommandExecutionIneligibilityException(
                    CommandExecutionIneligibilityReason
                            .CLAIM_TIMESTAMP_IN_FUTURE
            );
        }

        // The command's absolute deadline takes
        // precedence over attempt lease expiration.

        if (assignment.isCommandExpiredAt(now)) {

            throw new CommandExecutionIneligibilityException(
                    CommandExecutionIneligibilityReason
                            .COMMAND_EXPIRED
            );
        }

        // Execution cannot begin at or after
        // the attempt's lease expiration.

        if (assignment.isLeaseExpiredAt(now)) {

            throw new CommandExecutionIneligibilityException(
                    CommandExecutionIneligibilityReason
                            .LEASE_EXPIRED
            );
        }

        validateRemainingLease(
                assignment,
                now
        );
    }

    // ========================================================
    // I. Remaining execution lease validation
    // ========================================================

    private void validateRemainingLease(
            AgentCommandAssignment assignment,
            Instant now
    ) throws CommandExecutionIneligibilityException {

        Duration remainingLease = Duration.between(

                now,

                assignment.leaseExpiresAt()
        );

        if (remainingLease.compareTo(
                minimumRemainingLease
        ) < 0) {

            throw new CommandExecutionIneligibilityException(
                    CommandExecutionIneligibilityReason
                            .INSUFFICIENT_LEASE_TIME
            );
        }
    }

    // ========================================================
    // J. Cooperative interruption handling
    // ========================================================

    private static void ensureNotInterrupted()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "Command eligibility validation interrupted"
            );
        }
    }
}