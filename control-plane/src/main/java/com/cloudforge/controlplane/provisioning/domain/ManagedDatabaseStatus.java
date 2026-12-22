package com.cloudforge.controlplane.provisioning.domain;

import java.util.Set;

/**
 * Lifecycle of a managed database.
 *
 * REQUESTED, PROVISIONING and DELETING are intents that the
 * provisioning worker still has to fulfil. READY, FAILED and
 * DELETED are results.
 */
public enum ManagedDatabaseStatus {

    /** Stored, but nothing was created on the managed server. */
    REQUESTED,

    /** An attempt was started. Objects may already exist. */
    PROVISIONING,

    /** The database and its role exist and were verified. */
    READY,

    /**
     * Given up after the last attempt of a provisioning or of a
     * deletion. Objects may exist; a deletion can be asked again.
     */
    FAILED,

    /** Deletion was confirmed. Objects may still exist. */
    DELETING,

    /** The database and its role no longer exist. */
    DELETED;

    /**
     * States that may follow this one. An operation that is
     * repeated keeps its state.
     */
    private Set<ManagedDatabaseStatus> successors() {
        return switch (this) {
            case REQUESTED -> Set.of(PROVISIONING, DELETING);
            case PROVISIONING -> Set.of(READY, FAILED);
            case READY, FAILED -> Set.of(DELETING);
            case DELETING -> Set.of(DELETED, FAILED);
            case DELETED -> Set.of();
        };
    }

    public boolean canBecome(ManagedDatabaseStatus next) {
        return successors().contains(next);
    }

    /** Whether the provisioning worker still has work to do. */
    public boolean isPending() {
        return this == REQUESTED
                || this == PROVISIONING
                || this == DELETING;
    }
}
