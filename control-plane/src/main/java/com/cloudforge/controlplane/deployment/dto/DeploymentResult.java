package com.cloudforge.controlplane.deployment.dto;

import java.util.UUID;

/**
 * Durable identity of an accepted deployment request.
 *
 * @param created false if an earlier request with the same
 *                idempotency key had already created it
 */
public record DeploymentResult(
        UUID deploymentId,
        UUID workloadId,
        UUID nodeId,
        boolean created
) {
}
