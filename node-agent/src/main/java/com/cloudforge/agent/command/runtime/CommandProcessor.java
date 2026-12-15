package com.cloudforge.agent.command.runtime;

import com.cloudforge.agent.client.ControlPlaneClient;

import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandResultException;

import com.cloudforge.agent.command.execution.CommandDispatcher;
import com.cloudforge.agent.command.execution.CommandExecutionEligibility;
import com.cloudforge.agent.command.execution.CommandExecutionIneligibilityException;
import com.cloudforge.agent.command.execution.CommandExecutionOutcome;

import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.dto.AgentCommandClaimRequest;
import com.cloudforge.agent.dto.AgentCommandResultRequest;
import com.cloudforge.agent.dto.AgentCommandResultResponse;
import com.cloudforge.agent.heartbeat.HeartbeatRetryPolicy;

import com.cloudforge.agent.identity.AgentIdentity;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Processes at most one command allocation during
 * each invocation.
 *
 * Responsibilities:
 *
 * 1. Claim an available command.
 * 2. Validate local execution eligibility.
 * 3. Dispatch to a registered executor.
 * 4. Construct the definitive result submission.
 * 5. Submit and validate the acknowledgement.
 *
 * Allocation and execution are not repeated. The result is
 * submitted again after a temporary failure, as long as the
 * lease of the attempt allows it.
 *
 * Unexpected failures and interruptions propagate
 * to the supervising runtime.
 */
public final class CommandProcessor {

    // ========================================================
    // A. Dependencies
    // ========================================================

    private final ControlPlaneClient controlPlaneClient;

    private final CommandExecutionEligibility eligibility;

    private final CommandDispatcher dispatcher;

    private final Clock clock;

    private final CommandPollingLoop.Sleeper sleeper;

    private final HeartbeatRetryPolicy retryPolicy =
            new HeartbeatRetryPolicy();

    // ========================================================
    // B. Concurrent invocation protection
    // ========================================================

    private final AtomicBoolean processing =
            new AtomicBoolean(false);

    // ========================================================
    // C. Constructor
    // ========================================================

    public CommandProcessor(

            ControlPlaneClient controlPlaneClient,

            CommandExecutionEligibility eligibility,

            CommandDispatcher dispatcher

    ) {

        this(
                controlPlaneClient,
                eligibility,
                dispatcher,
                Clock.systemUTC(),
                Thread::sleep
        );
    }

    public CommandProcessor(

            ControlPlaneClient controlPlaneClient,

            CommandExecutionEligibility eligibility,

            CommandDispatcher dispatcher,

            Clock clock,

            CommandPollingLoop.Sleeper sleeper

    ) {

        this.controlPlaneClient =
                Objects.requireNonNull(
                        controlPlaneClient,
                        "Control Plane client is required"
                );

        this.eligibility =
                Objects.requireNonNull(
                        eligibility,
                        "Execution eligibility policy is required"
                );

        this.dispatcher =
                Objects.requireNonNull(
                        dispatcher,
                        "Command dispatcher is required"
                );

        this.clock =
                Objects.requireNonNull(
                        clock,
                        "Clock is required"
                );

        this.sleeper =
                Objects.requireNonNull(
                        sleeper,
                        "Sleeper is required"
                );
    }

    // ========================================================
    // D. Single-command processing operation
    // ========================================================

    public CommandProcessingResult processNext(
            AgentIdentity identity
    ) throws CommandClaimException,
             CommandResultException,
             CommandExecutionIneligibilityException,
             InterruptedException {

        Objects.requireNonNull(
                identity,
                "Agent identity is required"
        );

        ensureNotInterrupted();

        // Prevent overlapping processing cycles on
        // the same processor instance.

        if (!processing.compareAndSet(false, true)) {

            throw new IllegalStateException(
                    "Command processing is already in progress"
            );
        }

        try {

            return processOnce(identity);

        } finally {

            // Release the invocation guard on both
            // successful and exceptional completion.

            processing.set(false);
        }
    }

    // ========================================================
    // E. Internal processing lifecycle
    // ========================================================

    private CommandProcessingResult processOnce(
            AgentIdentity identity
    ) throws CommandClaimException,
             CommandResultException,
             CommandExecutionIneligibilityException,
             InterruptedException {

        ensureNotInterrupted();

        // ----------------------------------------------------
        // 1. Construct the authenticated claim request
        // ----------------------------------------------------

        AgentCommandClaimRequest claimRequest =
                new AgentCommandClaimRequest(
                        identity.registrationEpoch()
                );

        // ----------------------------------------------------
        // 2. Attempt command allocation exactly once
        // ----------------------------------------------------

        Optional<AgentCommandAssignment> allocation =

                controlPlaneClient.claimCommand(
                        identity,
                        claimRequest
                );

        Objects.requireNonNull(
                allocation,
                "Command allocation response is required"
        );

        ensureNotInterrupted();

        if (allocation.isEmpty()) {

            return CommandProcessingResult.idle();
        }

        AgentCommandAssignment assignment =
                allocation.get();

        // ----------------------------------------------------
        // 3. Verify supported command type
        // ----------------------------------------------------

        if (!dispatcher.supports(
                assignment.commandType()
        )) {

            throw new IllegalStateException(
                    "Allocated command type is not supported"
            );
        }

        // ----------------------------------------------------
        // 4. Validate local execution eligibility
        // ----------------------------------------------------

        eligibility.validate(
                identity,
                assignment
        );

        // ----------------------------------------------------
        // 5. Execute the allocated command exactly once
        // ----------------------------------------------------

        CommandExecutionOutcome outcome =
                dispatcher.dispatch(
                        assignment
                );

        ensureNotInterrupted();

        // ----------------------------------------------------
        // 6. Construct the definitive result submission
        // ----------------------------------------------------

        AgentCommandResultRequest resultRequest =

                AgentCommandResultRequest.from(

                        assignment,

                        outcome
                );

        ensureNotInterrupted();

        // ----------------------------------------------------
        // 7. Submit the result until it is acknowledged
        // ----------------------------------------------------

        AgentCommandResultResponse acknowledgement =

                submitResult(

                        identity,

                        assignment,

                        resultRequest
                );

        Objects.requireNonNull(
                acknowledgement,
                "Command result acknowledgement is required"
        );

        // ----------------------------------------------------
        // 8. Verify acknowledgement consistency
        // ----------------------------------------------------

        if (!acknowledgement.acknowledges(
                assignment,
                resultRequest
        )) {

            throw new IllegalStateException(
                    "Command result acknowledgement is inconsistent"
            );
        }

        // A validated acknowledgement establishes the
        // completed outcome of this processing cycle.

        return CommandProcessingResult.acknowledged(
                acknowledgement
        );
    }

    // ========================================================
    // F. Result submission
    // ========================================================

    /**
     * Repeats temporary failures until the lease expires.
     *
     * After that the Control Plane rejects the result and
     * decides itself about the command.
     */
    private AgentCommandResultResponse submitResult(
            AgentIdentity identity,
            AgentCommandAssignment assignment,
            AgentCommandResultRequest request
    ) throws CommandResultException,
             InterruptedException {

        for (int failures = 1; ; failures++) {

            try {

                return controlPlaneClient.submitCommandResult(
                        identity,
                        assignment,
                        request
                );

            } catch (CommandResultException exception) {

                Duration delay = retryPolicy.delayFor(failures);

                if (!exception.reason().isTemporary()
                        || assignment.isLeaseExpiredAt(
                                clock.instant().plus(delay)
                        )) {

                    throw exception;
                }

                sleeper.sleep(delay);
            }
        }
    }

    // ========================================================
    // G. Processing state inspection
    // ========================================================

    public boolean isProcessing() {

        return processing.get();
    }

    // ========================================================
    // H. Cooperative interruption handling
    // ========================================================

    private static void ensureNotInterrupted()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "Command processing interrupted"
            );
        }
    }
}