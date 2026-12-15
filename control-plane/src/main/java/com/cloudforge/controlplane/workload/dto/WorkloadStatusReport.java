package com.cloudforge.controlplane.workload.dto;

import com.cloudforge.common.enums.WorkloadState;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Container states that an Agent read from its runtime.
 *
 * A report does not have to name every workload of the node.
 * Workloads that it does not name keep their last observation.
 *
 * @param sequence next value of the sequence the Agent shares
 *                 between heartbeats and reports
 */
public record WorkloadStatusReport(

        @NotNull
        @Positive
        Long registrationEpoch,

        @NotNull
        @Positive
        Long sequence,

        @NotNull
        @Size(min = 1, max = MAX_OBSERVATIONS)
        List<@NotNull @Valid Observation> observations

) {

    public static final int MAX_OBSERVATIONS = 100;

    /**
     * State of one workload.
     *
     * @param runtimeId full container ID, absent for ABSENT
     * @param exitCode  exit code, present only for EXITED
     */
    public record Observation(

            @NotNull
            UUID workloadId,

            @NotNull
            @Positive
            Long generation,

            @NotNull
            WorkloadState state,

            String runtimeId,

            Integer exitCode

    ) {

        private static final Pattern RUNTIME_ID =
                Pattern.compile("[0-9a-f]{64}");

        @JsonIgnore
        @AssertTrue(message = "Observation fields are inconsistent")
        public boolean isConsistent() {

            if (state == null) {
                return true;
            }

            boolean absent = state == WorkloadState.ABSENT;
            boolean exited = state == WorkloadState.EXITED;

            return absent == (runtimeId == null)
                    && (runtimeId == null
                            || RUNTIME_ID.matcher(runtimeId).matches())
                    && exited == (exitCode != null);
        }
    }

    @JsonIgnore
    @AssertTrue(message = "A workload is named more than once")
    public boolean isWithoutDuplicates() {

        if (observations == null) {
            return true;
        }

        HashSet<UUID> seen = new HashSet<>();

        return observations.stream()
                .allMatch(observation -> observation == null
                        || seen.add(observation.workloadId()));
    }
}
