package com.cloudforge.controlplane.workload.dto;

import com.cloudforge.controlplane.workload.exception.PlacementException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Nodes that could run a workload when they were read.
 *
 * @param nodeIds    suitable nodes, best first
 * @param rejections number of unsuitable nodes by reason
 */
public record NodeSelection(
        List<UUID> nodeIds,
        Map<PlacementException.Reason, Long> rejections
) {

    public NodeSelection {
        nodeIds = List.copyOf(nodeIds);
        rejections = Map.copyOf(rejections);
    }
}
