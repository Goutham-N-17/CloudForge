package com.cloudforge.agent.dto;

import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.common.enums.WorkloadState;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Every CloudForge container of the node, read in one listing.
 */
public record AgentWorkloadInventoryRequest(
        long registrationEpoch,
        long sequence,
        List<AgentWorkloadStatusRequest.Observation> containers,
        List<Undetermined> undetermined,
        int unidentifiedContainers
) {

    /** Largest number of containers the server accepts. */
    public static final int MAX_CONTAINERS = 500;

    public AgentWorkloadInventoryRequest {

        if (registrationEpoch <= 0) {
            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        if (sequence <= 0) {
            throw new IllegalArgumentException(
                    "Inventory sequence must be positive"
            );
        }

        containers = List.copyOf(containers);
        undetermined = List.copyOf(undetermined);

        if (containers.size() + undetermined.size() > MAX_CONTAINERS) {
            throw new IllegalArgumentException(
                    "Too many containers for one inventory"
            );
        }

        if (containers.stream().anyMatch(container ->
                container.state() == WorkloadState.ABSENT)) {
            throw new IllegalArgumentException(
                    "An inventory lists only existing containers"
            );
        }

        if (unidentifiedContainers < 0) {
            throw new IllegalArgumentException(
                    "Unidentified containers cannot be negative"
            );
        }
    }

    public record Undetermined(UUID workloadId, long generation) {

        public Undetermined {
            Objects.requireNonNull(workloadId, "Workload ID is required");
        }

        public static Undetermined of(WorkloadIdentity identity) {
            return new Undetermined(
                    identity.workloadId(),
                    identity.generation()
            );
        }
    }
}
