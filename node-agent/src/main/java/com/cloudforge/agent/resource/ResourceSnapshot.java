package com.cloudforge.agent.resource;

import java.time.Instant;
import java.util.Objects;

public record ResourceSnapshot(

        ResourceCapacity capacity,

        double cpuUsagePercent,

        long memoryUsedMib,

        Long diskFreeMib,

        Instant sampledAt

) {

    public ResourceSnapshot {

        Objects.requireNonNull(
                capacity,
                "Resource capacity is required"
        );

        Objects.requireNonNull(
                sampledAt,
                "Sample timestamp is required"
        );

        if (!Double.isFinite(cpuUsagePercent)
                || cpuUsagePercent < 0
                || cpuUsagePercent > 100) {

            throw new IllegalArgumentException(
                    "Invalid CPU usage percentage"
            );
        }

        if (memoryUsedMib < 0
                || memoryUsedMib > capacity.memoryCapacityMib()) {

            throw new IllegalArgumentException(
                    "Invalid memory utilization"
            );
        }

        if (diskFreeMib != null) {

            if (capacity.diskCapacityMib() == null
                    || diskFreeMib < 0
                    || diskFreeMib > capacity.diskCapacityMib()) {

                throw new IllegalArgumentException(
                        "Invalid available disk capacity"
                );
            }
        }
    }
}