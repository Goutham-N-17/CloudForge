package com.cloudforge.agent.workload;

import java.time.Duration;
import java.util.UUID;

/**
 * Manages workload containers on the local node.
 *
 * Callers depend on this interface only. Names, labels,
 * arguments and response formats of a specific container
 * runtime stay inside its implementation.
 *
 * Rules shared by every operation:
 *
 * - Only containers owned by the supplied identity may be
 *   changed. Anything else yields WORKLOAD_CONFLICT.
 * - The timeout is the caller's total time budget. It must be
 *   positive, and an operation that exceeds it is Uncertain.
 * - Runtime problems are returned as outcomes. Exceptions are
 *   reserved for invalid arguments and interruption.
 * - Interruption also leaves the effect of the operation
 *   unknown, so the workload must be inspected afterwards.
 * - Implementations never retry on their own and must be safe
 *   for use by multiple threads.
 */
public interface WorkloadRuntime {

    /**
     * Ensures the workload container exists and is running.
     *
     * Repeating this call is safe: a matching container is
     * reused and never duplicated.
     */
    WorkloadOutcome start(
            WorkloadSpec spec,
            Duration timeout
    ) throws InterruptedException;

    /**
     * Ensures the workload is not running.
     *
     * The container is kept so that it can be restarted. This
     * succeeds for a workload that is already stopped or absent.
     */
    WorkloadOutcome stop(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException;

    /**
     * Restarts an existing container, or starts a stopped one.
     *
     * An absent workload yields WORKLOAD_ABSENT because its
     * specification is not available to recreate it.
     */
    WorkloadOutcome restart(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException;

    /**
     * Reads the current workload state without changing it.
     *
     * Absence is a successful observation, not a failure.
     */
    WorkloadOutcome inspect(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException;

    /**
     * Reads the state of every workload container that carries
     * the labels of this node, without changing anything.
     *
     * A workload ID found on more than one container is left
     * out, because neither container can be trusted.
     */
    WorkloadListing list(
            UUID nodeId,
            Duration timeout
    ) throws InterruptedException;
}
