package com.cloudforge.controlplane.deployment.dto;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.controlplane.workload.domain.DesiredWorkloadState;

import java.time.Instant;
import java.util.UUID;

/**
 * Deployment with its workload and latest operation.
 *
 * @param observedState last state reported by the Agent, or
 *                      null if nothing was reported yet
 */
public record DeploymentResponse(
        UUID deploymentId,
        String project,
        String application,
        int releaseNumber,
        String image,
        int cpuMillicores,
        long memoryMib,
        Integer hostPort,
        Integer containerPort,
        Instant createdAt,
        UUID workloadId,
        UUID nodeId,
        DesiredWorkloadState desiredState,
        WorkloadState observedState,
        Instant observedAt,
        Operation lastOperation
) {

    /**
     * Durable command of the latest operation.
     *
     * @param errorCode reason of the last failed attempt, or
     *                  null
     */
    public record Operation(
            UUID commandId,
            CommandType type,
            CommandStatus status,
            int attempts,
            String errorCode,
            Instant createdAt,
            Instant completedAt
    ) {
    }
}
