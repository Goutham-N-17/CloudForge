package com.cloudforge.agent.dto;

import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.common.enums.WorkloadState;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Workload status report sent to the Control Plane.
 */
public record AgentWorkloadStatusRequest(
        long registrationEpoch,
        long sequence,
        List<Observation> observations
) {

    /** Largest number of observations the server accepts. */
    public static final int MAX_OBSERVATIONS = 100;

    public AgentWorkloadStatusRequest {

        if (registrationEpoch <= 0) {
            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        if (sequence <= 0) {
            throw new IllegalArgumentException(
                    "Report sequence must be positive"
            );
        }

        observations = List.copyOf(observations);

        if (observations.isEmpty()
                || observations.size() > MAX_OBSERVATIONS) {
            throw new IllegalArgumentException(
                    "Invalid number of observations"
            );
        }
    }

    public record Observation(
            UUID workloadId,
            long generation,
            WorkloadState state,
            String runtimeId,
            Integer exitCode
    ) {

        public Observation {
            Objects.requireNonNull(workloadId, "Workload ID is required");
            Objects.requireNonNull(state, "Workload state is required");
        }

        public static Observation of(WorkloadObservation observation) {
            return new Observation(
                    observation.identity().workloadId(),
                    observation.identity().generation(),
                    observation.state(),
                    observation.runtimeId(),
                    observation.exitCode()
            );
        }
    }
}
