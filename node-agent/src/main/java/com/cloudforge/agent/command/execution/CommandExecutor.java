package com.cloudforge.agent.command.execution;

import com.cloudforge.agent.dto.AgentCommandAssignment;

import com.cloudforge.common.enums.CommandType;

/**
 * Defines the execution contract for an explicitly
 * supported CloudForge command type.
 *
 * Implementations are responsible for command-specific
 * execution behavior and local outcome construction.
 *
 * Executors must not authenticate with the Control Plane,
 * allocate commands, persist command lifecycle state,
 * report execution results or automatically retry
 * command execution.
 *
 * Assignment identity and temporal eligibility must be
 * validated by the execution orchestration layer before
 * invoking an executor.
 */
public interface CommandExecutor {

    // ========================================================
    // A. Supported command type
    // ========================================================

    /**
     * Returns the command type supported by this executor.
     *
     * @return non-null, stable command type
     */
    CommandType commandType();

    // ========================================================
    // B. Command execution
    // ========================================================

    /**
     * Executes a validated command assignment.
     *
     * Implementations must reject incompatible command
     * types and validate command-specific payloads before
     * performing any execution side effects.
     *
     * Implementations must return a non-null execution
     * outcome for completed, reportable execution.
     *
     * Interruption must propagate to the calling
     * execution orchestration layer rather than being
     * converted into a successful or failed outcome.
     *
     * Implementations must not expose credentials,
     * lease tokens or sensitive payload data through
     * diagnostic messages.
     *
     * @param assignment command execution assignment
     *
     * @return local command execution outcome
     *
     * @throws InterruptedException if execution is interrupted
     *
     * @throws IllegalArgumentException if the assignment
     *         belongs to an incompatible command type
     *
     * @throws NullPointerException if the assignment is null
     *
     * @throws CommandOutcomeUnknownException if the command may
     *         or may not have taken effect
     */
    CommandExecutionOutcome execute(
            AgentCommandAssignment assignment
    ) throws InterruptedException;
}