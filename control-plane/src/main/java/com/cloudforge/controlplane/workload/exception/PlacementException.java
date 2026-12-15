package com.cloudforge.controlplane.workload.exception;

import java.util.Objects;

/**
 * A workload cannot be placed on a specific node.
 */
public final class PlacementException extends RuntimeException {

    public enum Reason {

        /** Not ready, not reconciled or no fresh heartbeat. */
        NODE_NOT_ELIGIBLE,

        INSUFFICIENT_CPU,

        INSUFFICIENT_MEMORY,

        /** Another workload on the node reserved the port. */
        PORT_UNAVAILABLE
    }

    private final Reason reason;

    public PlacementException(Reason reason) {
        super("Workload placement rejected: "
                + Objects.requireNonNull(reason, "reason"));
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
