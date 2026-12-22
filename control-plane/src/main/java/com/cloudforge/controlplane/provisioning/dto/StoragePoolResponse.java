package com.cloudforge.controlplane.provisioning.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Capacity of the storage pool of the managed instance, for the
 * operator. Reserved capacity is accounting; the measured size is
 * reported and not enforced.
 *
 * @param capacityBytes   configured capacity
 * @param reservedBytes   sum of the allocations that are not
 *                        released
 * @param availableBytes  capacity that can still be reserved
 * @param usedBytes       sum of the last measured sizes
 * @param allocations     allocations that are not released
 * @param unmeasured      of those, allocations without a measurement
 * @param overReservation allocations whose measured size is larger
 *                        than their reservation
 */
public record StoragePoolResponse(
        String pool,
        String backend,
        long capacityBytes,
        long reservedBytes,
        long availableBytes,
        long usedBytes,
        long allocations,
        long unmeasured,
        List<Over> overReservation
) {

    public record Over(
            UUID databaseId,
            String project,
            String name,
            long requestedBytes,
            long usedBytes,
            Instant measuredAt
    ) {
    }
}
