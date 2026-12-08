package com.cloudforge.agent.dto;

public record AgentHeartbeatRequest(

        long registrationEpoch,

        long sequence,

        double cpuUsagePercent,

        long memoryUsedMib,

        Long diskFreeMib,

        int runningWorkloads

) {

    public AgentHeartbeatRequest {

        if (registrationEpoch <= 0) {
            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }

        if (sequence <= 0) {
            throw new IllegalArgumentException(
                    "Heartbeat sequence must be positive"
            );
        }

        if (!Double.isFinite(cpuUsagePercent)
                || cpuUsagePercent < 0
                || cpuUsagePercent > 100) {

            throw new IllegalArgumentException(
                    "Invalid CPU utilization"
            );
        }

        if (memoryUsedMib < 0) {
            throw new IllegalArgumentException(
                    "Memory usage must be non-negative"
            );
        }

        if (diskFreeMib != null && diskFreeMib < 0) {
            throw new IllegalArgumentException(
                    "Disk availability must be non-negative"
            );
        }

        if (runningWorkloads < 0) {
            throw new IllegalArgumentException(
                    "Running workload count must be non-negative"
            );
        }
    }
}