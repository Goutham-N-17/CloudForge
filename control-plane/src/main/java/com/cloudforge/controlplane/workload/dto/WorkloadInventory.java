package com.cloudforge.controlplane.workload.dto;

import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.controlplane.workload.dto.WorkloadStatusReport.Observation;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Every CloudForge container of a node, read in one listing.
 *
 * A workload of the node that the inventory does not name has
 * no container.
 *
 * @param containers             containers with a reportable
 *                               state, never ABSENT
 * @param undetermined           containers without a reportable
 *                               state, such as paused ones
 * @param unidentifiedContainers containers with the labels of
 *                               the node but without a valid
 *                               workload identity
 */
public record WorkloadInventory(

        @NotNull
        @Positive
        Long registrationEpoch,

        @NotNull
        @Positive
        Long sequence,

        @NotNull
        @Size(max = MAX_CONTAINERS)
        List<@NotNull @Valid Observation> containers,

        @NotNull
        @Size(max = MAX_CONTAINERS)
        List<@NotNull @Valid Undetermined> undetermined,

        @NotNull
        @PositiveOrZero
        Integer unidentifiedContainers

) {

    public static final int MAX_CONTAINERS = 500;

    /**
     * A workload whose container exists without a reportable
     * state.
     */
    public record Undetermined(

            @NotNull
            UUID workloadId,

            @NotNull
            @Positive
            Long generation

    ) {
    }

    @JsonIgnore
    @AssertTrue(message = "An inventory lists only existing containers")
    public boolean isWithoutAbsence() {
        return containers == null
                || containers.stream()
                        .allMatch(container -> container == null
                                || container.state()
                                        != WorkloadState.ABSENT);
    }

    @JsonIgnore
    @AssertTrue(message = "A workload is named more than once")
    public boolean isWithoutDuplicates() {

        if (containers == null || undetermined == null) {
            return true;
        }

        Set<UUID> seen = new HashSet<>();

        return containers.stream()
                .allMatch(container -> container == null
                        || seen.add(container.workloadId()))
                && undetermined.stream()
                        .allMatch(entry -> entry == null
                                || seen.add(entry.workloadId()));
    }

    @JsonIgnore
    @AssertTrue(message = "An inventory names too many containers")
    public boolean isWithinLimit() {
        return containers == null
                || undetermined == null
                || containers.size() + undetermined.size()
                        <= MAX_CONTAINERS;
    }
}
