package com.cloudforge.agent.workload;

import java.util.Objects;
import java.util.UUID;

/**
 * Identifies one generation of a workload on one node.
 *
 * Identity is assigned by the Control Plane and does not
 * depend on command or attempt identifiers, so a retried
 * command always refers to the same workload.
 *
 * @param nodeId node that owns the workload
 * @param workloadId stable workload identifier
 * @param generation positive desired-state generation
 */
public record WorkloadIdentity(
        UUID nodeId,
        UUID workloadId,
        long generation
) {

    public WorkloadIdentity {

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                workloadId,
                "Workload ID is required"
        );

        if (generation <= 0) {
            throw new IllegalArgumentException(
                    "Workload generation must be positive"
            );
        }
    }
}
