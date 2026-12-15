package com.cloudforge.gateway.backend;

import java.util.Objects;
import java.util.UUID;

/**
 * One workload that serves a route.
 *
 * <p>Containers publish their ports on the loopback address of their
 * host, so the gateway always connects to 127.0.0.1 and takes only the
 * host port from the Control Plane. A node cannot direct the gateway to
 * another host.
 */
public record Backend(UUID deploymentId, int hostPort) {

    public static final String HOST = "127.0.0.1";

    public Backend {

        Objects.requireNonNull(deploymentId, "Deployment identifier is required");

        if (hostPort < 1 || hostPort > 65535) {
            throw new IllegalArgumentException("Host port must be between 1 and 65535");
        }
    }

    /** The authority of the backend in a request URI. */
    public String authority() {
        return HOST + ":" + hostPort;
    }
}
