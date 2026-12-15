package com.cloudforge.agent.dto;

import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadListing;
import com.cloudforge.common.enums.WorkloadState;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentWorkloadInventoryRequestTest {

    private static final String CONTAINER_ID = "c".repeat(64);

    @Test
    void shouldCopyLists() {

        List<AgentWorkloadStatusRequest.Observation> containers =
                new ArrayList<>(List.of(running()));

        AgentWorkloadInventoryRequest request = request(
                containers, List.of(), 0);
        containers.clear();

        assertEquals(1, request.containers().size());
        assertThrows(
                UnsupportedOperationException.class,
                () -> request.undetermined().add(undetermined())
        );
    }

    @Test
    void shouldRequirePositiveEpochAndSequence() {

        assertThrows(IllegalArgumentException.class, () ->
                new AgentWorkloadInventoryRequest(
                        0, 1, List.of(), List.of(), 0));
        assertThrows(IllegalArgumentException.class, () ->
                new AgentWorkloadInventoryRequest(
                        1, 0, List.of(), List.of(), 0));
    }

    @Test
    void shouldRejectAbsentContainerAndNegativeCount() {

        assertThrows(IllegalArgumentException.class, () -> request(
                List.of(new AgentWorkloadStatusRequest.Observation(
                        UUID.randomUUID(), 1, WorkloadState.ABSENT,
                        null, null)),
                List.of(),
                0
        ));
        assertThrows(IllegalArgumentException.class, () ->
                request(List.of(), List.of(), -1));
        assertThrows(IllegalArgumentException.class, () ->
                new WorkloadListing.Listed(List.of(), List.of(), -1));
    }

    @Test
    void shouldLimitNumberOfContainers() {

        List<AgentWorkloadStatusRequest.Observation> containers =
                new ArrayList<>();
        List<AgentWorkloadInventoryRequest.Undetermined> undetermined =
                new ArrayList<>();

        for (int index = 0;
                index < AgentWorkloadInventoryRequest.MAX_CONTAINERS;
                index++) {
            if (index % 2 == 0) {
                containers.add(running());
            } else {
                undetermined.add(undetermined());
            }
        }

        assertDoesNotThrow(() -> request(containers, undetermined, 0));

        undetermined.add(undetermined());

        assertThrows(IllegalArgumentException.class, () ->
                request(containers, undetermined, 0));
    }

    @Test
    void shouldTakeUndeterminedWorkloadFromIdentity() {

        WorkloadIdentity identity =
                new WorkloadIdentity(UUID.randomUUID(), UUID.randomUUID(), 4);

        assertEquals(
                new AgentWorkloadInventoryRequest.Undetermined(
                        identity.workloadId(), 4),
                AgentWorkloadInventoryRequest.Undetermined.of(identity)
        );
        assertThrows(NullPointerException.class, () ->
                new AgentWorkloadInventoryRequest.Undetermined(null, 1));
    }

    // ========================================================
    // Helpers
    // ========================================================

    private static AgentWorkloadStatusRequest.Observation running() {
        return new AgentWorkloadStatusRequest.Observation(
                UUID.randomUUID(), 1, WorkloadState.RUNNING,
                CONTAINER_ID, null);
    }

    private static AgentWorkloadInventoryRequest.Undetermined
            undetermined() {
        return new AgentWorkloadInventoryRequest.Undetermined(
                UUID.randomUUID(), 1);
    }

    private static AgentWorkloadInventoryRequest request(
            List<AgentWorkloadStatusRequest.Observation> containers,
            List<AgentWorkloadInventoryRequest.Undetermined> undetermined,
            int unidentified
    ) {
        return new AgentWorkloadInventoryRequest(
                1, 1, containers, undetermined, unidentified);
    }
}
