package com.cloudforge.controlplane.workload.exception;

import java.util.Map;

/**
 * No node can currently run a workload.
 */
public final class UnschedulableWorkloadException
        extends RuntimeException {

    private final Map<PlacementException.Reason, Long> rejections;

    public UnschedulableWorkloadException(
            Map<PlacementException.Reason, Long> rejections
    ) {
        super("No node can run the workload: " + rejections);
        this.rejections = Map.copyOf(rejections);
    }

    /** Returns the number of unsuitable nodes by reason. */
    public Map<PlacementException.Reason, Long> getRejections() {
        return rejections;
    }
}
