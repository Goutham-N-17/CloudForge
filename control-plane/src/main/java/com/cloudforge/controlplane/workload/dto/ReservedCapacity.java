package com.cloudforge.controlplane.workload.dto;

/**
 * Sum of the active reservations of one node.
 */
public record ReservedCapacity(
        long cpuMillicores,
        long memoryMib
) {
}
