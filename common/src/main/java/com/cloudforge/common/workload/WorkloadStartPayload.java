package com.cloudforge.common.workload;

import java.util.Objects;
import java.util.UUID;

/**
 * Payload of a WORKLOAD_START command.
 *
 * Contains everything the Agent needs to create the container.
 * The node is already named by the command itself.
 *
 * @param port published port, or null for none
 */
public record WorkloadStartPayload(
        UUID workloadId,
        long generation,
        String image,
        ResourceLimits limits,
        PortMapping port
) {

    public WorkloadStartPayload {

        // Both applications read this payload from JSON, so the
        // rules of the identity and the image apply here too.
        new WorkloadTargetPayload(workloadId, generation);
        new ImageReference(image);

        Objects.requireNonNull(
                limits,
                "Workload resource limits are required"
        );
    }
}
