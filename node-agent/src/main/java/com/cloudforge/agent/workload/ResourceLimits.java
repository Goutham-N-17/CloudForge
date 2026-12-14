package com.cloudforge.agent.workload;

/**
 * Hard resource limits applied to one workload.
 *
 * Units match node capacity reporting: CPU millicores
 * (1000 = one logical CPU) and memory MiB.
 */
public record ResourceLimits(
        int cpuMillicores,
        long memoryMib
) {

    public ResourceLimits {

        if (cpuMillicores <= 0) {
            throw new IllegalArgumentException(
                    "Workload CPU limit must be positive"
            );
        }

        if (memoryMib <= 0) {
            throw new IllegalArgumentException(
                    "Workload memory limit must be positive"
            );
        }
    }
}
