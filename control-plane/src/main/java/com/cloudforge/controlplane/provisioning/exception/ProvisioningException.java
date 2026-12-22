package com.cloudforge.controlplane.provisioning.exception;

import java.util.Objects;

/**
 * A provisioning request that the current state does not allow.
 */
public final class ProvisioningException
        extends RuntimeException {

    public enum Reason {

        /** Provisioning is not configured on this Control Plane. */
        PROVISIONING_DISABLED,

        PROJECT_NOT_FOUND,

        DATABASE_NOT_FOUND,

        /** The project already has a database with this name. */
        DATABASE_NAME_IN_USE,

        /** The project has as many databases as it may have. */
        DATABASE_LIMIT_REACHED,

        /** Only a ready database has credentials. */
        DATABASE_NOT_READY,

        /** Another operation works on the same database. */
        DATABASE_BUSY,

        /** The managed server cannot be reached or used. */
        MANAGED_SERVER_UNAVAILABLE,

        /** The managed server did not complete the operation. */
        MANAGED_SERVER_ERROR,

        /** A deletion did not repeat the name of the database. */
        CONFIRMATION_MISMATCH,

        /** The storage pool cannot hold the requested capacity. */
        STORAGE_CAPACITY_EXHAUSTED
    }

    private final Reason reason;

    public ProvisioningException(Reason reason) {
        super("Provisioning request rejected: "
                + Objects.requireNonNull(reason, "reason"));
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
