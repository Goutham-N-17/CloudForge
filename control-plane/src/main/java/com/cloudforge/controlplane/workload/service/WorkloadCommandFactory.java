package com.cloudforge.controlplane.workload.service;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.workload.WorkloadStartPayload;
import com.cloudforge.common.workload.WorkloadTargetPayload;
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
                        release.getLimits(),
                        release.getPort()
                ),
                idempotencyKey,
                now
        );
    }

    public Command stop(
            Workload workload,
            UUID idempotencyKey,
            Instant now
    ) {
        return command(
                workload,
                CommandType.WORKLOAD_STOP,
                target(workload),
                idempotencyKey,
                now
        );
    }

    public Command restart(
            Workload workload,
            UUID idempotencyKey,
            Instant now
    ) {
        return command(
                workload,
                CommandType.WORKLOAD_RESTART,
                target(workload),
                idempotencyKey,
                now
        );
    }

    private static WorkloadTargetPayload target(Workload workload) {
        return new WorkloadTargetPayload(
                workload.getId(),
                workload.getGeneration()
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
