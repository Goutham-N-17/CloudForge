package com.cloudforge.controlplane.provisioning.dto;

import com.cloudforge.controlplane.provisioning.domain.StorageAllocationStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Storage of the managed databases of one project that is not
 * released.
 *
 * @param reservedBytes sum of the requested capacities
 * @param usedBytes     sum of the last measured sizes
 */
public record ProjectStorageResponse(
        String project,
        long reservedBytes,
        long usedBytes,
        List<Allocation> allocations
) {

    /**
     * @param usedBytes  last measured size, null before the first
     *                   measurement
     * @param measuredAt time of that measurement
     */
    public record Allocation(
            UUID databaseId,
            String name,
            StorageAllocationStatus status,
            long requestedBytes,
            Long usedBytes,
            Instant measuredAt
    ) {
    }
}
