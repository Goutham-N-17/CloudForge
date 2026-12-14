package com.cloudforge.common.workload;

/**
 * Hard resource limits of one workload.
 *
 * Units match node capacity reporting: CPU millicores
 * (1000 = one logical CPU) and memory MiB.
 *
 * The minimums are the smallest values Docker accepts. The
 * maximums only reject implausible requests. The capacity of
 * a node is checked separately when resources are reserved.
 */
public record ResourceLimits(
        int cpuMillicores,
        long memoryMib
) {

    public static final int MIN_CPU_MILLICORES = 10;

    /** 1024 logical CPUs. */
    public static final int MAX_CPU_MILLICORES = 1_024_000;

    public static final long MIN_MEMORY_MIB = 6;

    /** 16 TiB. */
    public static final long MAX_MEMORY_MIB = 16_777_216;

    public ResourceLimits {

        if (cpuMillicores < MIN_CPU_MILLICORES
                || cpuMillicores > MAX_CPU_MILLICORES) {
            throw new IllegalArgumentException(
                    "Workload CPU limit must be between "
                            + MIN_CPU_MILLICORES + " and "
                            + MAX_CPU_MILLICORES + " millicores"
            );
        }

        if (memoryMib < MIN_MEMORY_MIB
                || memoryMib > MAX_MEMORY_MIB) {
            throw new IllegalArgumentException(
                    "Workload memory limit must be between "
                            + MIN_MEMORY_MIB + " and "
                            + MAX_MEMORY_MIB + " MiB"
            );
        }
    }
}
