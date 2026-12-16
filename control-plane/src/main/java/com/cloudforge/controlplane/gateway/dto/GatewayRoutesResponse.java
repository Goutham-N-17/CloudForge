package com.cloudforge.controlplane.gateway.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The applications that the gateway may route to and their
 * running workloads.
 *
 * Only the host port of a workload is given. The gateway connects
 * to the loopback address of its own host, so no node address
 * reported by an Agent reaches it.
 */
public record GatewayRoutesResponse(
        Instant generatedAt,
        List<Route> routes
) {

    public record Route(
            String project,
            String application,
            List<Backend> backends
    ) {
    }

    public record Backend(
            UUID deploymentId,
            int hostPort,
            Instant createdAt
    ) {
    }
}
