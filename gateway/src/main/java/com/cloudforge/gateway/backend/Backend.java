package com.cloudforge.gateway.backend;

import java.time.Instant;
import java.util.Comparator;
import java.util.Objects;
import java.util.UUID;

/**
 * One workload that serves a route.
 *
 * <p>Containers publish their ports on the loopback address of their
 * host, so the gateway always connects to 127.0.0.1 and takes only the
 * host port from the Control Plane. A node cannot direct the gateway to
 * another host.
 *
 * @param createdAt creation time of the deployment, which orders the
 *                  backends of a route
 */
public record Backend(UUID deploymentId, int hostPort, Instant createdAt) {

    public static final String HOST = "127.0.0.1";

    /** Oldest deployment first, ties broken by deployment identifier. */
    public static final Comparator<Backend> OLDEST_FIRST = Comparator
            .comparing(Backend::createdAt)
            .thenComparing(Backend::deploymentId);

    public Backend {

        Objects.requireNonNull(deploymentId, "Deployment identifier is required");
        Objects.requireNonNull(createdAt, "Creation time is required");

        if (hostPort < 1 || hostPort > 65535) {
            throw new IllegalArgumentException("Host port must be between 1 and 65535");
        }
    }

    /** The authority of the backend in a request URI. */
    public String authority() {
        return HOST + ":" + hostPort;
    }
}
