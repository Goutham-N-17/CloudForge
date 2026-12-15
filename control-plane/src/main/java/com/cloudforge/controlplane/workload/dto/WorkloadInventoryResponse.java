package com.cloudforge.controlplane.workload.dto;

import java.util.UUID;

/**
 * Result of comparing an inventory with the desired state.
 *
 * @param matching         workloads whose container agrees with
 *                         the desired state
 * @param missing          workloads that should run but have no
 *                         container
 * @param mismatched       workloads whose container disagrees
 *                         with the desired state or generation
 * @param uncertain        workloads whose container has no
 *                         reportable state
 * @param unexpected       containers of no workload of the node
 * @param untracked        containers that may run without an
 *                         active reservation; they keep the
 *                         node from being reconciled
 * @param resolvedCommands restarts with an unknown outcome that
 *                         were ended as failed
 */
public record WorkloadInventoryResponse(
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
}
