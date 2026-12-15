package com.cloudforge.common.workload;

import java.util.Objects;
import java.util.UUID;

/**
 * Payload of commands that act on an existing container, such
 * as WORKLOAD_STOP and WORKLOAD_RESTART.
 */
public record WorkloadTargetPayload(
        UUID workloadId,
        long generation
) {

    public WorkloadTargetPayload {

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
