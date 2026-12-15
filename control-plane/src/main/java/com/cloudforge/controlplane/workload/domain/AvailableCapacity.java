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
}
