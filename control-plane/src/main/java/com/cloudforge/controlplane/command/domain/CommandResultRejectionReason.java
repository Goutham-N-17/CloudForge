package com.cloudforge.controlplane.command.domain;

/**
 * Domain-level reasons for rejecting a command result submission.
 *
 * <p>These reasons describe failures detected while validating
 * execution ownership, registration identity, lease authorization,
 * lifecycle state and idempotent result replay.</p>
 *
 * <p>They are internal domain classifications. External HTTP
 * responses must not expose sensitive resource ownership,
 * credential or execution lease information.</p>
 *
 * <p>Rejection of a submission does not authorize automatic
 * command re-execution.</p>
 */
public enum CommandResultRejectionReason {

    // ========================================================
    // A. Registration identity
    // ========================================================

    /**
     * The submitted registration epoch does not match the
     * authenticated node's current registration epoch.
     */
    REGISTRATION_EPOCH_MISMATCH,

    // ========================================================
    // B. Command identity and ownership
    // ========================================================

    /**
     * The requested command does not exist.
     */
    COMMAND_NOT_FOUND,

    /**
     * The command does not belong to the authenticated node.
     */
    COMMAND_OWNERSHIP_MISMATCH,

    // ========================================================
    // C. Execution attempt identity
    // ========================================================

    /**
     * The requested execution attempt does not exist
     * under the requested command.
     */
    ATTEMPT_NOT_FOUND,

    /**
     * The submitted attempt is not the command's
     * current execution attempt.
     */
    STALE_ATTEMPT,

    /**
     * The execution attempt belongs to a different
     * registration epoch.
     */
    ATTEMPT_EPOCH_MISMATCH,

    // ========================================================
    // D. Execution lease authorization
    // ========================================================

    /**
     * The submitted lease token does not authorize
     * the execution attempt.
     */
    INVALID_LEASE_TOKEN,

    // ========================================================
    // E. Lifecycle state validation
    // ========================================================

    /**
     * The command is not in a state that permits
     * acceptance of a new execution result.
     */
    COMMAND_NOT_CLAIMED,

    /**
     * The execution attempt is not in a state that permits
     * acceptance of a new execution result.
     */
    ATTEMPT_NOT_CLAIMED,

    // ========================================================
    // F. Temporal validation
    // ========================================================

    /**
     * The command's absolute validity period has ended.
     */
    COMMAND_EXPIRED,

    /**
     * The execution attempt's lease has expired.
     */
    LEASE_EXPIRED,

    /**
     * The server completion timestamp violates
     * the command or attempt lifecycle time boundaries.
     */
    INVALID_COMPLETION_TIME,

    // ========================================================
    // G. Idempotent replay validation
    // ========================================================

    /**
     * The submitted result differs from the result already
     * persisted for the terminal execution attempt.
     */
    RESULT_MISMATCH
}