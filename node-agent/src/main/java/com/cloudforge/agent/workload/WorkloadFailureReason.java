package com.cloudforge.agent.workload;

/**
 * Reasons an operation definitively did not succeed.
 */
public enum WorkloadFailureReason {

    /** The runtime was unreachable before the operation began. */
    RUNTIME_UNAVAILABLE,

    /** The image does not exist or could not be pulled. */
    IMAGE_UNAVAILABLE,

    /** A requested host port is already in use. */
    PORT_UNAVAILABLE,

    /** The operation needs an existing container and none exists. */
    WORKLOAD_ABSENT,

    /**
     * A container already holds this workload's name but does
     * not match its node, generation or specification.
     * It is never adopted, replaced or deleted.
     */
    WORKLOAD_CONFLICT,

    /** The container was created but did not stay running. */
    START_FAILED,

    /** The runtime rejected the operation for another reason. */
    RUNTIME_ERROR
}
