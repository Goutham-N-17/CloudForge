package com.cloudforge.controlplane.deployment.service;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.deployment.dto.DeploymentResponse;
import com.cloudforge.controlplane.deployment.entity.Application;
import com.cloudforge.controlplane.deployment.entity.Deployment;
import com.cloudforge.controlplane.deployment.entity.Release;
import com.cloudforge.controlplane.deployment.exception.DeploymentOperationException;
import com.cloudforge.controlplane.workload.entity.Workload;
import com.cloudforge.controlplane.workload.repository.WorkloadRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Reads deployments for the operator API.
 */
@Service
public class DeploymentQueryService {

    private final WorkloadRepository workloads;

    private final CommandRepository commands;

    private final CommandAttemptRepository attempts;

    public DeploymentQueryService(
            WorkloadRepository workloads,
            CommandRepository commands,
            CommandAttemptRepository attempts
    ) {
        this.workloads = workloads;
        this.commands = commands;
        this.attempts = attempts;
    }

    @Transactional(readOnly = true)
    public DeploymentResponse get(UUID deploymentId) {

        Workload workload = workloads
                .findByDeployment_Id(deploymentId)
                .orElseThrow(() -> new DeploymentOperationException(
                        DeploymentOperationException.Reason
                                .DEPLOYMENT_NOT_FOUND
                ));

        Deployment deployment = workload.getDeployment();
        Release release = deployment.getRelease();
        Application application = release.getApplication();

        return new DeploymentResponse(
                deployment.getId(),
                application.getProject().getName(),
                application.getName(),
                release.getReleaseNumber(),
                release.getImage(),
                release.getCpuMillicores(),
                release.getMemoryMib(),
                release.getHostPort(),
                release.getContainerPort(),
                deployment.getCreatedAt(),
                workload.getId(),
                workload.getNodeId(),
                workload.getDesiredState(),
                workload.getObservedState(),
                workload.getObservedAt(),
                commands
                        .findFirstByWorkloadIdOrderByCreatedAtDescIdDesc(
                                workload.getId()
                        )
                        .map(this::operation)
                        .orElse(null)
        );
    }

    private DeploymentResponse.Operation operation(Command command) {
        return new DeploymentResponse.Operation(
                command.getId(),
                command.getCommandType(),
                command.getStatus(),
                command.getAttemptCount(),
                attempts
                        .findFirstByCommandIdOrderByAttemptNumberDesc(
                                command.getId()
                        )
                        .map(CommandAttempt::getErrorCode)
                        .orElse(null),
                command.getCreatedAt(),
                command.getCompletedAt()
        );
    }
}
