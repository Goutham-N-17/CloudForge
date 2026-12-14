package com.cloudforge.agent.workload;

import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable desired configuration of one workload.
 *
 * This is the complete set of options a workload can
 * request. Privileged mode, mounts, entrypoints, commands
 * and raw runtime arguments have no representation here,
 * so they cannot reach the container runtime.
 */
public record WorkloadSpec(
        WorkloadIdentity identity,
        ImageReference image,
        ResourceLimits limits,
        List<PortMapping> ports
) {

    public WorkloadSpec {

        Objects.requireNonNull(
                identity,
                "Workload identity is required"
        );

        Objects.requireNonNull(
                image,
                "Workload image is required"
        );

        Objects.requireNonNull(
                limits,
                "Workload resource limits are required"
        );

        Objects.requireNonNull(
                ports,
                "Workload ports are required"
        );

        // List.copyOf rejects null elements.
        ports = List.copyOf(ports);

        Set<Integer> hostPorts = new HashSet<>();

        for (PortMapping port : ports) {
            if (!hostPorts.add(port.hostPort())) {
                throw new IllegalArgumentException(
                        "Workload host ports must be unique"
                );
            }
        }
    }
}
