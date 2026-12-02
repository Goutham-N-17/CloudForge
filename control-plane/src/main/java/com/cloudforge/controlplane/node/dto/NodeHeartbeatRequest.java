
package com.cloudforge.controlplane.node.dto;

import com.cloudforge.controlplane.config.json.StrictDoubleDeserializer;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public record NodeHeartbeatRequest(

        @NotNull
        @Positive
        Long registrationEpoch,

        @NotNull
        @Positive
        Long sequence,

        @NotNull
        @JsonDeserialize(
                using = StrictDoubleDeserializer.class
        )
        Double cpuUsagePercent,

        @NotNull
        @PositiveOrZero
        Long memoryUsedMib,

        @PositiveOrZero
        Long diskFreeMib,

        @NotNull
        @PositiveOrZero
        Integer runningWorkloads

) {

    @JsonIgnore
    @AssertTrue(
            message = "CPU usage must be finite and between 0 and 100"
    )
    public boolean isCpuUsageValid() {

        if (cpuUsagePercent == null) {
            return true;
        }

        return Double.isFinite(cpuUsagePercent)

                && cpuUsagePercent >= 0.0

                && cpuUsagePercent <= 100.0;
    }
}
