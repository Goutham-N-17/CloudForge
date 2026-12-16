package com.cloudforge.controlplane.gateway.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * One routable workload as read from the database.
 */
public record GatewayBackendRow(
        String project,
        String application,
        UUID deploymentId,
        int hostPort,
        Instant createdAt
) {
}
