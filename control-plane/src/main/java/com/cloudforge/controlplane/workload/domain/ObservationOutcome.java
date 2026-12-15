package com.cloudforge.controlplane.workload.domain;

/**
 * What the Control Plane did with one reported observation.
 */
public enum ObservationOutcome {

    /** Stored and recorded as an event. */
    RECORDED,

    /** Same state as before. Only its time was updated. */
    UNCHANGED,

    /** The container belongs to an older generation. */
    STALE_GENERATION,

    /** No workload with this ID is placed on the node. */
    UNKNOWN_WORKLOAD
}
