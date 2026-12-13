package com.cloudforge.controlplane.command.domain;

/**
 * Describes the outcome of processing an individual
 * command recovery candidate.
 *
 * Recovery outcomes distinguish successful lifecycle
 * transitions from harmless stale candidate discoveries.
 *
 * Unexpected persistence failures and invariant
 * violations must propagate as exceptions.
 */
public enum CommandRecoveryOutcome {

    LEASE_EXPIRED(true),

    RETRY_SCHEDULED(true),

    RETRY_EXHAUSTED(true),

    RETRY_DEADLINE_EXCEEDED(true),

    COMMAND_EXPIRED(true),

    RECONCILIATION_REQUIRED(true),

    NOT_FOUND(false),

    UNCHANGED(false);

    private final boolean stateChanged;

    CommandRecoveryOutcome(boolean stateChanged) {

        this.stateChanged = stateChanged;
    }

    /**
     * Returns whether the recovery operation
     * applied a lifecycle state transition.
     */
    public boolean isStateChanged() {

        return stateChanged;
    }

    /**
     * Returns whether the candidate required
     * no lifecycle modification.
     */
    public boolean isNoOp() {

        return !stateChanged;
    }

    /**
     * Returns whether another execution attempt
     * was scheduled.
     */
    public boolean isRetryScheduled() {

        return this == RETRY_SCHEDULED;
    }

    /**
     * Returns whether recovery terminated
     * the logical command.
     */
    public boolean isTerminalOutcome() {

        return this == RETRY_EXHAUSTED
                || this == RETRY_DEADLINE_EXCEEDED
                || this == COMMAND_EXPIRED;
    }

    /**
     * Returns whether the command was transitioned
     * into reconciliation.
     */
    public boolean requiresReconciliation() {

        return this == LEASE_EXPIRED
                || this == RECONCILIATION_REQUIRED;
    }
}