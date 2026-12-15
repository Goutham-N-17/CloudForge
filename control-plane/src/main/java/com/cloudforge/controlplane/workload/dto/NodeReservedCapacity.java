package com.cloudforge.controlplane.workload.dto;

import java.util.UUID;

/**
 * Sum of the active reservations together with their node.
 */
public record NodeReservedCapacity(
        UUID nodeId,
        long cpuMillicores,
        long memoryMib
) {

    public ReservedCapacity capacity() {
        return new ReservedCapacity(cpuMillicores, memoryMib);
    }
}
