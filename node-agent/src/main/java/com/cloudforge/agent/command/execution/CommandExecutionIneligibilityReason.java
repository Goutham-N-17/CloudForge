package com.cloudforge.agent.command.execution;

/**
 * Classifies why an allocated command assignment
 * cannot safely begin local execution.
 *
 * These reasons describe local execution eligibility.
 *
 * They do not establish that the Control Plane has
 * cancelled, expired or failed the command.
 *
 * Rejection before execution must not be treated as
 * an ordinary completed execution outcome.
 */
public enum CommandExecutionIneligibilityReason {

    /**
     * The assignment belongs to a different node.
     */
    NODE_ID_MISMATCH,

    /**
     * The assignment belongs to a different
     * node registration generation.
     */
    REGISTRATION_EPOCH_MISMATCH,

    /**
     * The local clock is earlier than the
     * assignment's claim timestamp.
     */
    CLAIM_TIMESTAMP_IN_FUTURE,

    /**
     * The command's absolute execution deadline
     * has been reached or exceeded.
     */
    COMMAND_EXPIRED,

    /**
     * The execution attempt's lease expiration
     * has been reached or exceeded.
     */
    LEASE_EXPIRED,

    /**
     * The assignment remains temporally valid,
     * but insufficient lease time remains to
     * safely begin execution.
     */
    INSUFFICIENT_LEASE_TIME;

    /**
     * Returns whether the assignment can never belong to this
     * Agent. Every other reason depends on the current time.
     */
    public boolean isIdentityMismatch() {

        return this == NODE_ID_MISMATCH
                || this == REGISTRATION_EPOCH_MISMATCH;
    }
}