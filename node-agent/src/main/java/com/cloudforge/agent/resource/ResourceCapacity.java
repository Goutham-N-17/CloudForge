package com.cloudforge.agent.resource;

public record ResourceCapacity(

        int cpuCapacityMillicores,

        long memoryCapacityMib,

        Long diskCapacityMib

) {

    public ResourceCapacity {

        if (cpuCapacityMillicores <= 0) {

            throw new IllegalArgumentException(
                    "CPU capacity must be positive"
            );
        }

        if (memoryCapacityMib <= 0) {

            throw new IllegalArgumentException(
                    "Memory capacity must be positive"
            );
        }

        if (diskCapacityMib != null
                && diskCapacityMib <= 0) {

            throw new IllegalArgumentException(
                    "Disk capacity must be positive"
            );
        }
    }
}