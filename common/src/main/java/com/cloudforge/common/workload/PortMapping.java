package com.cloudforge.common.workload;

/**
 * Publishes one TCP container port on the node.
 *
 * The bind address is not configurable. The runtime
 * adapter always publishes on the loopback interface.
 */
public record PortMapping(
        int hostPort,
        int containerPort
) {

    private static final int MAX_PORT = 65_535;

    public PortMapping {
        requireValidPort(hostPort, "Host");
        requireValidPort(containerPort, "Container");
    }

    private static void requireValidPort(
            int port,
            String name
    ) {
        if (port < 1 || port > MAX_PORT) {
            throw new IllegalArgumentException(
                    name + " port must be between 1 and "
                            + MAX_PORT
            );
        }
    }
}
