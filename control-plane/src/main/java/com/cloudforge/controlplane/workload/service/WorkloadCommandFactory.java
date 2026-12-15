package com.cloudforge.controlplane.workload.service;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.common.workload.WorkloadStartPayload;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.deployment.entity.Release;
import com.cloudforge.controlplane.workload.entity.Workload;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Builds the durable commands that act on a workload.
 */
@Component
public class WorkloadCommandFactory {

    private final ObjectMapper objectMapper;

    public WorkloadCommandFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Command start(
            Workload workload,
            Release release,
            UUID idempotencyKey,
            Instant now
    ) {
        return command(
                workload,
                CommandType.WORKLOAD_START,
                new WorkloadStartPayload(
                        workload.getId(),
                        workload.getGeneration(),
                        release.getImage(),
                        new ResourceLimits(
                                release.getCpuMillicores(),
                                release.getMemoryMib()
                        ),
                        release.getHostPort() == null
                                ? null
                                : new PortMapping(
                                        release.getHostPort(),
                                        release.getContainerPort()
                                )
                ),
                idempotencyKey,
                now
        );
    }

    private Command command(
            Workload workload,
            CommandType type,
            Object payload,
            UUID idempotencyKey,
            Instant now
    ) {
        return Command.createForWorkload(
                workload.getNodeId(),
                workload.getId(),
                type,
                objectMapper.valueToTree(payload),
                idempotencyKey,
                now
        );
    }
}
