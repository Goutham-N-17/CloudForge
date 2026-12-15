package com.cloudforge.controlplane.deployment.dto;

import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.deployment.exception.InvalidDeploymentException;

import java.util.UUID;

/**
 * HTTP body of a deploy request.
 *
 * Contains every setting an operator can choose. Commands,
 * volumes, privileges and other Docker options do not exist.
 */
public record DeploymentCreateRequest(
        String project,
        String application,
        String image,
        Integer cpuMillicores,
        Long memoryMib,
        Integer hostPort,
        Integer containerPort
) {

    /**
     * @throws InvalidDeploymentException if a value is missing
     *                                    or not acceptable
     */
    public DeploymentRequest toRequest(UUID idempotencyKey) {
        try {
            return new DeploymentRequest(
                    idempotencyKey,
                    project,
                    application,
                    new ImageReference(required(image, "image")),
                    new ResourceLimits(
                            required(cpuMillicores, "cpuMillicores"),
                            required(memoryMib, "memoryMib")
                    ),
                    port()
            );
        } catch (IllegalArgumentException exception) {
            throw new InvalidDeploymentException(
                    exception.getMessage()
            );
        }
    }

    private PortMapping port() {

        if (hostPort == null && containerPort == null) {
            return null;
        }

        return new PortMapping(
                required(hostPort, "hostPort"),
                required(containerPort, "containerPort")
        );
    }

    private static <T> T required(T value, String name) {

        if (value == null) {
            throw new IllegalArgumentException(
                    name + " is required"
            );
        }

        return value;
    }
}
