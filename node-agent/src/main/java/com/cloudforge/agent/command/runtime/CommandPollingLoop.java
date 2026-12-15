package com.cloudforge.agent.command.runtime;

import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandResultException;
import com.cloudforge.agent.command.CommandResultFailureReason;

import com.cloudforge.agent.command.execution
        .CommandExecutionIneligibilityException;

import com.cloudforge.agent.command.execution
        .CommandOutcomeUnknownException;

import com.cloudforge.agent.dto.AgentCommandResultResponse;

import com.cloudforge.agent.heartbeat.HeartbeatRetryPolicy;

import com.cloudforge.agent.identity.AgentIdentity;

import java.time.Duration;

import java.util.Objects;

import java.util.concurrent.atomic.AtomicBoolean;

import java.util.function.Consumer;

/**
 * Continuously polls the Control Plane and processes
 * available command assignments.
 *
 * Only one processing cycle may execute at a time.
 *
 * Empty polling responses introduce an idle delay.
 *
 * Successfully acknowledged execution outcomes permit
 * the worker to continue polling immediately.
 *
 * Temporary failures are followed by a growing delay and the
 * next polling cycle. A command without an acknowledged result
 * is not executed again here. Its lease expires and the
 * Control Plane decides about it.
 *
 * Rejected credentials, invalid responses, unexpected failures
 * and interruption terminate the polling loop.
 */
public final class CommandPollingLoop {

    // ========================================================
    // A. Default polling configuration
    // ========================================================

    public static final Duration DEFAULT_IDLE_POLL_INTERVAL =
            Duration.ofSeconds(2);

    // ========================================================
    // B. Injectable processing contract
    // ========================================================

    @FunctionalInterface
    public interface CommandCycle {

        CommandProcessingResult process(
                AgentIdentity identity
        ) throws CommandClaimException,
                 CommandResultException,
                 CommandExecutionIneligibilityException,
                 InterruptedException;
    }

    // ========================================================
    // C. Injectable sleep contract
    // ========================================================

    @FunctionalInterface
    public interface Sleeper {

        void sleep(
                Duration duration
        ) throws InterruptedException;
    }

    // ========================================================
    // D. Dependencies and configuration
    // ========================================================

    private final AgentIdentity identity;

    private final CommandCycle commandCycle;

    private final Duration idlePollInterval;

    private final Sleeper sleeper;

    private final Consumer<String> logger;

    // ========================================================
    // E. Runtime lifecycle protection
    // ========================================================

    private final AtomicBoolean started =
            new AtomicBoolean(false);

    private final AtomicBoolean running =
            new AtomicBoolean(false);

    private final HeartbeatRetryPolicy retryPolicy =
            new HeartbeatRetryPolicy();

    private int consecutiveFailures;

    // ========================================================
    // F. Default constructor
    // ========================================================

    public CommandPollingLoop(

            AgentIdentity identity,

            CommandProcessor processor,

            Consumer<String> logger

    ) {

        this(

                identity,

                Objects.requireNonNull(
                        processor,
                        "Command processor is required"
                )::processNext,

                DEFAULT_IDLE_POLL_INTERVAL,

                duration -> Thread.sleep(duration),

                logger
        );
    }

    // ========================================================
    // G. Configurable constructor
    // ========================================================

    public CommandPollingLoop(

            AgentIdentity identity,

            CommandCycle commandCycle,

            Duration idlePollInterval,

            Sleeper sleeper,

            Consumer<String> logger

    ) {

        this.identity =
                Objects.requireNonNull(
                        identity,
                        "Agent identity is required"
                );

        this.commandCycle =
                Objects.requireNonNull(
                        commandCycle,
                        "Command processing cycle is required"
                );

        Objects.requireNonNull(
                idlePollInterval,
                "Idle polling interval is required"
        );

        if (idlePollInterval.isZero()
                || idlePollInterval.isNegative()) {

            throw new IllegalArgumentException(
                    "Idle polling interval must be positive"
            );
        }

        this.idlePollInterval =
                idlePollInterval;

        this.sleeper =
                Objects.requireNonNull(
                        sleeper,
                        "Command polling sleeper is required"
                );

        this.logger =
                Objects.requireNonNull(
                        logger,
                        "Command polling logger is required"
                );
    }

    // ========================================================
    // H. Continuous command polling
    // ========================================================

    public void run()

            throws CommandClaimException,
                   CommandResultException,
                   CommandExecutionIneligibilityException,
                   InterruptedException {

        ensureNotInterrupted();

        // A polling loop is deliberately single-use.
        //
        // Once terminated, it must not be restarted
        // automatically because an unresolved execution
        // outcome may still exist.

        if (!started.compareAndSet(false, true)) {

            throw new IllegalStateException(
                    "Command polling loop has already been started"
            );
        }

        running.set(true);

        try {

            logger.accept(
                    "Command polling loop started"
            );

            while (true) {

                ensureNotInterrupted();

                // --------------------------------------------
                // 1. Process at most one command
                // --------------------------------------------

                CommandProcessingResult result;

                try {

                    result = commandCycle.process(identity);

                } catch (CommandClaimException exception) {

                    if (!exception.reason().isTemporary()) {

                        throw exception;
                    }

                    pauseAfterFailure(
                            "CLAIM",
                            exception.reason().name()
                    );

                    continue;

                } catch (CommandResultException exception) {

                    // A conflict means that the attempt is no
                    // longer current, so its result is obsolete.

                    if (!exception.reason().isTemporary()
                            && exception.reason()
                                    != CommandResultFailureReason
                                            .RESULT_CONFLICT) {

                        throw exception;
                    }

                    pauseAfterFailure(
                            "RESULT",
                            exception.reason().name()
                    );

                    continue;

                } catch (
                        CommandExecutionIneligibilityException
                                exception
                ) {

                    if (exception.reason().isIdentityMismatch()) {

                        throw exception;
                    }

                    pauseAfterFailure(
                            "ELIGIBILITY",
                            exception.reason().name()
                    );

                    continue;

                } catch (CommandOutcomeUnknownException exception) {

                    pauseAfterFailure(
                            "EXECUTION",
                            exception.getMessage()
                    );

                    continue;
                }

                Objects.requireNonNull(
                        result,
                        "Command processing result is required"
                );

                consecutiveFailures = 0;

                // --------------------------------------------
                // 2. Wait when no command is available
                // --------------------------------------------

                if (result.isIdle()) {

                    ensureNotInterrupted();

                    sleeper.sleep(
                            idlePollInterval
                    );

                    continue;
                }

                // --------------------------------------------
                // 3. Record acknowledged execution
                // --------------------------------------------

                logAcknowledgedResult(result);

                // --------------------------------------------
                // 4. Continue with the next polling cycle
                // --------------------------------------------

                ensureNotInterrupted();
            }

        } catch (CommandClaimException exception) {

            // The allocation may have been committed
            // even if the HTTP response was not received.

            logger.accept(

                    "Command polling terminated"
                            + "; stage=CLAIM"
                            + "; reason="
                            + exception.reason()
                            + "; allocationUncertain="
                            + exception.isAllocationOutcomeUncertain()
            );

            throw exception;

        } catch (
                CommandExecutionIneligibilityException exception
        ) {

            // Never execute or report an assignment
            // that failed local eligibility checks.

            logger.accept(

                    "Command polling terminated"
                            + "; stage=ELIGIBILITY"
                            + "; reason="
                            + exception.reason()
            );

            throw exception;

        } catch (CommandResultException exception) {

            // A failed submission does not necessarily
            // mean that the result was not committed.

            logger.accept(

                    "Command polling terminated"
                            + "; stage=RESULT"
                            + "; reason="
                            + exception.reason()
                            + "; submissionUncertain="
                            + exception.isSubmissionOutcomeUncertain()
            );

            throw exception;

        } catch (InterruptedException exception) {

            // Propagate cooperative interruption
            // to the supervising runtime.

            throw exception;

        } catch (RuntimeException exception) {

            // Do not log arbitrary exception messages.
            //
            // They may contain sensitive execution
            // information or request data.

            logger.accept(
                    "Command polling terminated"
                            + "; stage=INTERNAL"
            );

            throw exception;

        } finally {

            running.set(false);

            logger.accept(
                    "Command polling loop stopped"
            );
        }
    }

    // ========================================================
    // I. Delay after temporary failures
    // ========================================================

    private void pauseAfterFailure(
            String stage,
            String reason
    ) throws InterruptedException {

        consecutiveFailures++;

        Duration delay =
                retryPolicy.delayFor(consecutiveFailures);

        logger.accept(

                "Command processing failed temporarily"
                        + "; stage=" + stage
                        + "; reason=" + reason
                        + "; nextPollInSeconds="
                        + delay.toSeconds()
        );

        sleeper.sleep(delay);
    }

    // ========================================================
    // J. Sanitized acknowledgement logging
    // ========================================================

    private void logAcknowledgedResult(
            CommandProcessingResult result
    ) {

        AgentCommandResultResponse acknowledgement =
                result.acknowledgementOptional()
                        .orElseThrow();

        logger.accept(

                "Command result acknowledged"

                        + "; commandId="
                        + acknowledgement.commandId()

                        + "; attemptId="
                        + acknowledgement.attemptId()

                        + "; status="
                        + result.status()

                        + "; attemptNumber="
                        + acknowledgement.attemptNumber()

                        + "; idempotentReplay="
                        + acknowledgement.idempotentReplay()
        );
    }

    // ========================================================
    // K. Runtime state inspection
    // ========================================================

    public boolean hasStarted() {

        return started.get();
    }

    public boolean isRunning() {

        return running.get();
    }

    public Duration idlePollInterval() {

        return idlePollInterval;
    }

    // ========================================================
    // L. Cooperative interruption handling
    // ========================================================

    private static void ensureNotInterrupted()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "Command polling loop interrupted"
            );
        }
    }
}