package com.cloudforge.controlplane.workload.dto;

import com.cloudforge.controlplane.workload.domain.ObservationOutcome;

import java.util.List;
import java.util.UUID;

/**
 * Outcome of every observation, in the order of the report.
 */
public record WorkloadStatusReportResponse(
        UUID nodeId,
        long registrationEpoch,
        long acceptedSequence,
        List<Result> results
) {

    public WorkloadStatusReportResponse {
        results = List.copyOf(results);
    }

    public record Result(
            UUID workloadId,
            ObservationOutcome outcome
    ) {
    }
}
