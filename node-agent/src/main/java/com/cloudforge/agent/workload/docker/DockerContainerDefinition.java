package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Maps a workload to its Docker name, labels and options.
 *
 * Every option other than the validated specification values
 * is a constant defined here.
 */
final class DockerContainerDefinition {

    static final String MANAGED_LABEL =
            "com.cloudforge.managed";

    static final String NODE_ID_LABEL =
            "com.cloudforge.node-id";

    static final String WORKLOAD_ID_LABEL =
            "com.cloudforge.workload-id";

    static final String GENERATION_LABEL =
            "com.cloudforge.generation";

    static final String FINGERPRINT_LABEL =
            "com.cloudforge.spec-fingerprint";

    private static final String NAME_PREFIX = "cloudforge-";

    private static final String PUBLISH_ADDRESS = "127.0.0.1";

    private static final int PROCESS_LIMIT = 256;

    private static final long NANO_CPUS_PER_MILLICORE = 1_000_000;

    private static final long BYTES_PER_MIB = 1_048_576;

    private DockerContainerDefinition() {
    }

    // ========================================================
    // A. Identity
    // ========================================================

    static String containerName(WorkloadIdentity identity) {
        return NAME_PREFIX + identity.workloadId();
    }

    /**
     * Docker filters selecting the managed containers of a node.
     */
    static List<String> nodeFilters(UUID nodeId) {
        return List.of(
                "--filter", "label=" + MANAGED_LABEL + "=true",
                "--filter", "label=" + NODE_ID_LABEL + "=" + nodeId
        );
    }

    /**
     * Reads the workload identity from container labels.
     *
     * Returns empty unless the labels name this node and a
     * valid workload ID and generation.
     */
    static Optional<WorkloadIdentity> identityOf(
            UUID nodeId,
            Map<String, String> labels
    ) {
        try {
            String workloadId = labels.get(WORKLOAD_ID_LABEL);
            UUID parsedId = UUID.fromString(workloadId);

            if (!parsedId.toString().equals(workloadId)) {
                return Optional.empty();
            }

            WorkloadIdentity identity = new WorkloadIdentity(
                    nodeId,
                    parsedId,
                    Long.parseLong(labels.get(GENERATION_LABEL))
            );

            return isOwnedBy(identity, labels)
                    ? Optional.of(identity)
                    : Optional.empty();

        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }

    /**
     * Returns whether container labels carry this identity.
     *
     * The name alone is not proof of ownership, because any
     * user of the Docker host can choose it.
     */
    static boolean isOwnedBy(
            WorkloadIdentity identity,
            Map<String, String> labels
    ) {
        return identityLabels(identity)
                .entrySet()
                .stream()
                .allMatch(expected -> expected.getValue().equals(
                        labels.get(expected.getKey())
                ));
    }

    private static Map<String, String> identityLabels(
            WorkloadIdentity identity
    ) {
        return Map.of(
                MANAGED_LABEL,
                "true",
                NODE_ID_LABEL,
                identity.nodeId().toString(),
                WORKLOAD_ID_LABEL,
                identity.workloadId().toString(),
                GENERATION_LABEL,
                Long.toString(identity.generation())
        );
    }

    /**
     * Returns a stable digest of the container configuration.
     *
     * Port order is irrelevant. The leading version must change
     * whenever the format below changes.
     */
    static String fingerprint(WorkloadSpec spec) {

        StringBuilder canonical = new StringBuilder("v1")
                .append("\nimage=")
                .append(spec.image().value())
                .append("\ncpu=")
                .append(spec.limits().cpuMillicores())
                .append("\nmemory=")
                .append(spec.limits().memoryMib());

        spec.ports()
                .stream()
                .sorted(Comparator.comparingInt(
                        PortMapping::hostPort
                ))
                .forEach(port -> canonical
                        .append("\nport=")
                        .append(port.hostPort())
                        .append(':')
                        .append(port.containerPort()));

        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            canonical.toString().getBytes(
                                    StandardCharsets.UTF_8
                            )
                    )
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 is required",
                    exception
            );
        }
    }

    // ========================================================
    // B. Container creation
    // ========================================================

    static List<String> createArguments(WorkloadSpec spec) {

        String memory = spec.limits().memoryMib() + "m";

        List<String> arguments = new ArrayList<>(List.of(
                "container", "create",
                "--name", containerName(spec.identity()),

                // The image is pulled explicitly beforehand.
                "--pull", "never",

                // Resource limits. Equal memory and swap values
                // prevent the container from using extra swap.
                "--cpus", cpus(spec.limits().cpuMillicores()),
                "--memory", memory,
                "--memory-swap", memory,
                "--pids-limit", Integer.toString(PROCESS_LIMIT),

                "--security-opt", "no-new-privileges",

                // Only the Control Plane decides on restarts.
                "--restart", "no",

                // Container logs must not fill the node disk.
                "--log-driver", "json-file",
                "--log-opt", "max-size=10m",
                "--log-opt", "max-file=3"
        ));

        identityLabels(spec.identity()).forEach(
                (name, value) -> addLabel(arguments, name, value)
        );

        addLabel(arguments, FINGERPRINT_LABEL, fingerprint(spec));

        for (PortMapping port : spec.ports()) {
            arguments.add("--publish");
            arguments.add(
                    PUBLISH_ADDRESS
                            + ":" + port.hostPort()
                            + ":" + port.containerPort()
                            + "/tcp"
            );
        }

        // The image must be last. Docker treats anything after
        // it as a command to run inside the container.
        arguments.add(spec.image().value());

        return List.copyOf(arguments);
    }

    private static void addLabel(
            List<String> arguments,
            String name,
            String value
    ) {
        arguments.add("--label");
        arguments.add(name + "=" + value);
    }

    /**
     * Converts millicores to the decimal CPU count Docker
     * expects, for example 250 to 0.250.
     */
    private static String cpus(int millicores) {
        return BigDecimal.valueOf(millicores, 3).toPlainString();
    }

    // ========================================================
    // C. Comparison with an existing container
    // ========================================================

    /**
     * Returns whether a container has the configuration of this
     * specification, including the limits Docker applies.
     *
     * Limits can be changed outside CloudForge while the
     * fingerprint label stays the same.
     */
    static boolean matches(
            WorkloadSpec spec,
            DockerContainer container
    ) {
        return fingerprint(spec).equals(
                container.labels().get(FINGERPRINT_LABEL)
        ) && appliedLimits(spec.limits()).equals(
                container.limits()
        );
    }

    static DockerContainer.Limits appliedLimits(
            ResourceLimits limits
    ) {
        long memoryBytes = limits.memoryMib() * BYTES_PER_MIB;

        return new DockerContainer.Limits(
                limits.cpuMillicores() * NANO_CPUS_PER_MILLICORE,
                memoryBytes,
                memoryBytes,
                (long) PROCESS_LIMIT
        );
    }
}
