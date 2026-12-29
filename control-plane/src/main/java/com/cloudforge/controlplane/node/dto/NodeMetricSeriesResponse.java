package com.cloudforge.controlplane.node.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Stored resource samples of one node, oldest first.
 *
 * @param truncated true when the window holds more samples than
 *                  the limit; the oldest ones are left out
 */
public record NodeMetricSeriesResponse(
        UUID nodeId,
        Instant from,
        Instant to,
        boolean truncated,
        List<Sample> samples
) {

    public NodeMetricSeriesResponse {
        samples = List.copyOf(samples);
    }

    /**
     * One sample, as the heartbeat reported it. Disk values are
     * null when the Agent did not report them.
     */
    public record Sample(
            Instant sampledAt,
            double cpuUsagePercent,
            int cpuCapacityMillicores,
            long memoryUsedMib,
            long memoryCapacityMib,
            Long diskFreeMib,
            Long diskCapacityMib,
            int runningWorkloads
    ) {
    }
}
