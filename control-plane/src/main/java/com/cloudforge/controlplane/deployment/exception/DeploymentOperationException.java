package com.cloudforge.controlplane.deployment.exception;

import java.util.Objects;

/**
 * An operation that an existing deployment does not allow.
 */
public final class DeploymentOperationException
        extends RuntimeException {

    public enum Reason {

        DEPLOYMENT_NOT_FOUND,

        /** The previous command has no final result yet. */
        OPERATION_IN_PROGRESS
    }

    private final Reason reason;

    public DeploymentOperationException(Reason reason) {
        super("Deployment operation rejected: "
                + Objects.requireNonNull(reason, "reason"));
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
