package com.cloudforge.controlplane.deployment.dto;

import java.util.List;
import java.util.UUID;

/**
 * Deployments, newest first.
 *
 * @param nextBefore the deployment to pass as before for the next
 *                   page, or null on the last page
 */
public record DeploymentPageResponse(
        List<DeploymentResponse> deployments,
        UUID nextBefore
) {

    public DeploymentPageResponse {
        deployments = List.copyOf(deployments);
    }
}
