package com.cloudforge.controlplane.workload.domain;

/**
 * Lifecycle of reserved node resources.
 */
public enum ReservationStatus {

    /** Counts against the capacity of the node. */
    ACTIVE,

    /** Kept as history only. */
    RELEASED
}
