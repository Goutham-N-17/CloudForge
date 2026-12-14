package com.cloudforge.agent.workload;

/**
 * Reasons the effect of an operation is unknown.
 */
public enum WorkloadUncertaintyReason {

    /** The time budget ended before the runtime answered. */
    TIMED_OUT,

    /** Contact with the runtime was lost during the operation. */
    CONNECTION_LOST,

    /** The runtime answered with something that cannot be verified. */
    UNVERIFIABLE_RESPONSE
}
