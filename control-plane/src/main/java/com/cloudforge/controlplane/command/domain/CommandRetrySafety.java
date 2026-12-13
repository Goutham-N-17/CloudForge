package com.cloudforge.controlplane.command.domain;

/**
 * Describes whether a command can safely be repeated
 * when its previous execution outcome is uncertain.
 *
 * Retry safety does not imply scheduling eligibility.
 * Attempt limits and command deadlines must still
 * be evaluated independently.
 */
public enum CommandRetrySafety {

    SAFE_TO_RETRY,

    REQUIRES_RECONCILIATION;

    /**
     * Returns whether automatic execution retry
     * is permitted by this safety classification.
     */
    public boolean allowsAutomaticRetry() {

        return this == SAFE_TO_RETRY;
    }
}