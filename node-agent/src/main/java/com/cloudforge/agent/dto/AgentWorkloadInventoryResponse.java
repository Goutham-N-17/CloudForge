package com.cloudforge.agent.dto;

import java.util.Objects;
import java.util.UUID;

/**
 * Counts of the comparison of an inventory with the desired
 * state, as the Control Plane returns them.
 */
public record AgentWorkloadInventoryResponse(
        UUID nodeId,
        long registrationEpoch,
        long acceptedSequence,
        boolean reconciliationRequired,
        int matching,
        int missing,
        int mismatched,
        int uncertain,
        int unexpected,
        int untracked,
        int resolvedCommands
) {

    public AgentWorkloadInventoryResponse {
        Objects.requireNonNull(nodeId, "Node ID is required");
    }
}
