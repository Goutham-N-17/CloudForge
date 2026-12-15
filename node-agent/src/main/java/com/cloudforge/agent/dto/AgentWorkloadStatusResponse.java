package com.cloudforge.agent.dto;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Acknowledgement of a workload status report.
 */
public record AgentWorkloadStatusResponse(
        UUID nodeId,
        long registrationEpoch,
        long acceptedSequence,
        List<Result> results
) {

    public AgentWorkloadStatusResponse {
        Objects.requireNonNull(nodeId, "Node ID is required");
        results = List.copyOf(results);
    }

    /**
     * @param outcome RECORDED, UNCHANGED, STALE_GENERATION or
     *                UNKNOWN_WORKLOAD
     */
    public record Result(UUID workloadId, String outcome) {

        public Result {
            Objects.requireNonNull(workloadId, "Workload ID is required");
            Objects.requireNonNull(outcome, "Outcome is required");
        }
    }
}
