package com.cloudforge.agent.command.execution;

import com.cloudforge.agent.dto.AgentCommandAssignment;

import com.cloudforge.common.enums.CommandType;

import java.util.Collection;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Dispatches command assignments exclusively to
 * explicitly registered command executors.
 *
 * The executor registry is immutable after construction.
 *
 * This dispatcher does not allocate commands, establish
 * lease ownership, report results or retry execution.
 *
 * Identity and temporal eligibility must be validated
 * by the execution orchestration layer before dispatch.
 */
public final class CommandDispatcher {

    // ========================================================
    // A. Immutable executor registry
    // ========================================================

    private final Map<CommandType, CommandExecutor>
            executors;

    // ========================================================
    // B. Constructor and executor registration
    // ========================================================

    public CommandDispatcher(
            Collection<? extends CommandExecutor>
                    registeredExecutors
    ) {

        Objects.requireNonNull(
                registeredExecutors,
                "Registered command executors are required"
        );

        if (registeredExecutors.isEmpty()) {

            throw new IllegalArgumentException(
                    "At least one command executor is required"
            );
        }

        EnumMap<CommandType, CommandExecutor> registry =
                new EnumMap<>(CommandType.class);

        for (CommandExecutor executor
                : registeredExecutors) {

            Objects.requireNonNull(
                    executor,
                    "Command executor is required"
            );

            CommandType commandType =
                    Objects.requireNonNull(
                            executor.commandType(),
                            "Executor command type is required"
                    );

            CommandExecutor previous =
                    registry.putIfAbsent(
                            commandType,
                            executor
                    );

            if (previous != null) {

                throw new IllegalArgumentException(
                        "Duplicate command executor registration: "
                                + commandType.name()
                );
            }
        }

        // Create an immutable registry that does not
        // depend on the original executor collection.

        this.executors = Map.copyOf(registry);
    }

    // ========================================================
    // C. Supported command inspection
    // ========================================================

    /**
     * Returns whether the specified command type has
     * an explicitly registered executor.
     */
    public boolean supports(
            CommandType commandType
    ) {

        return commandType != null

                && executors.containsKey(commandType);
    }

    /**
     * Returns an immutable set of registered command types.
     */
    public Set<CommandType> supportedCommandTypes() {

        return executors.keySet();
    }

    // ========================================================
    // D. Command dispatch
    // ========================================================

    /**
     * Dispatches an eligible command assignment to its
     * explicitly registered executor.
     *
     * Execution is attempted once. Unexpected failures
     * and interruption propagate to the caller.
     */
    public CommandExecutionOutcome dispatch(
            AgentCommandAssignment assignment
    ) throws InterruptedException {

        Objects.requireNonNull(
                assignment,
                "Command assignment is required"
        );

        ensureNotInterrupted();

        CommandType commandType =
                assignment.commandType();

        CommandExecutor executor =
                executors.get(commandType);

        if (executor == null) {

            throw new IllegalArgumentException(
                    "No registered executor for command type: "
                            + commandType.name()
            );
        }

        // Detect an executor that violates its stable
        // command type registration contract.

        if (executor.commandType() != commandType) {

            throw new IllegalStateException(
                    "Registered executor command type changed"
            );
        }

        ensureNotInterrupted();

        // Invoke the selected executor exactly once
        // during this dispatch call.

        CommandExecutionOutcome outcome =
                executor.execute(assignment);

        ensureNotInterrupted();

        if (outcome == null) {

            throw new IllegalStateException(
                    "Command executor returned no outcome"
            );
        }

        return outcome;
    }

    // ========================================================
    // E. Cooperative interruption handling
    // ========================================================

    private static void ensureNotInterrupted()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "Command dispatch interrupted"
            );
        }
    }
}