package com.cloudforge.controlplane.workload.domain;

import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.config.WorkloadProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.workload.dto.ReservedCapacity;

/**
 * Resources of one node that can still be reserved.
 *
 * Values are negative when the node has less capacity than its
 * reservations and the headroom require.
 */
public record AvailableCapacity(
        long cpuMillicores,
        long memoryMib
) {

    public static AvailableCapacity of(
            Node node,
            WorkloadProperties headroom,
            ReservedCapacity reserved
    ) {
        return new AvailableCapacity(
                (long) node.getCpuCapacityMillicores()
                        - headroom.headroomCpuMillicores()
                        - reserved.cpuMillicores(),
                node.getMemoryCapacityMib()
                        - headroom.headroomMemoryMib()
                        - reserved.memoryMib()
        );
    }

    public boolean hasCpuFor(ResourceLimits limits) {
        return limits.cpuMillicores() <= cpuMillicores;
    }

    public boolean hasMemoryFor(ResourceLimits limits) {
        return limits.memoryMib() <= memoryMib;
    }

    /**
     * Returns the share of the scarcer resource, from 0 to 1,
     * that stays free after a suitable request.
     *
     * @param total capacity of the same node without any
     *              reservation
     */
    public double freeShareAfter(
            ResourceLimits limits,
            AvailableCapacity total
    ) {
        return Math.min(
                (double) (cpuMillicores - limits.cpuMillicores())
                        / total.cpuMillicores,
                (double) (memoryMib - limits.memoryMib())
                        / total.memoryMib
        );
    }
}
