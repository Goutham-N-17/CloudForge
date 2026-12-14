package com.cloudforge.agent.workload;

/**
 * Container state observed on the node.
 *
 * These are facts, not judgements. Whether EXITED means a
 * requested stop or a crash depends on the desired state,
 * which only the Control Plane knows.
 */
public enum WorkloadState {

    /** No container exists for the workload. */
    ABSENT,

    /** The container exists but has never been started. */
    CREATED,

    /** The container process is running. */
    RUNNING,

    /** The container process has ended. */
    EXITED
}
