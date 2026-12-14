package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.common.enums.WorkloadState;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Container details read from docker container inspect.
 *
 * @param id full container ID
 * @param status Docker state name, such as running
 * @param exitCode last process exit code
 * @param startedAt last start time, used only for comparison
 * @param labels container labels
 * @param limits resource limits Docker applies
 * @param networkAttached whether the container has a network
 * @param requestedPorts port bindings requested at creation
 * @param publishedPorts port bindings currently in effect
 */
record DockerContainer(
        String id,
        String status,
        Integer exitCode,
        String startedAt,
        Map<String, String> labels,
        Limits limits,
        Boolean networkAttached,
        Map<String, List<Map<String, String>>> requestedPorts,
        Map<String, List<Map<String, String>>> publishedPorts
) {

    /**
     * Resource limits in the units of the Docker Engine.
     */
    record Limits(
            Long nanoCpus,
            Long memoryBytes,
            Long memorySwapBytes,
            Long processes
    ) {
    }

    /**
     * Docker template selecting exactly the fields above.
     */
    static final String INSPECT_FORMAT =
            "{\"id\":{{json .Id}}"
                    + ",\"status\":{{json .State.Status}}"
                    + ",\"exitCode\":{{json .State.ExitCode}}"
                    + ",\"startedAt\":{{json .State.StartedAt}}"
                    + ",\"labels\":{{json .Config.Labels}}"
                    + ",\"limits\":{"
                    + "\"nanoCpus\":{{json .HostConfig.NanoCpus}}"
                    + ",\"memoryBytes\":"
                    + "{{json .HostConfig.Memory}}"
                    + ",\"memorySwapBytes\":"
                    + "{{json .HostConfig.MemorySwap}}"
                    + ",\"processes\":"
                    + "{{json .HostConfig.PidsLimit}}}"
                    + ",\"networkAttached\":"
                    + "{{if .NetworkSettings.Networks}}true"
                    + "{{else}}false{{end}}"
                    + ",\"requestedPorts\":"
                    + "{{json .HostConfig.PortBindings}}"
                    + ",\"publishedPorts\":"
                    + "{{json .NetworkSettings.Ports}}}";

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

    DockerContainer {

        if (id == null || id.isBlank()
                || status == null
                || exitCode == null
                || startedAt == null
                || limits == null
                || networkAttached == null) {
            throw new IllegalArgumentException(
                    "Container details are incomplete"
            );
        }

        // Docker may report null instead of an empty object.
        labels = labels == null ? Map.of() : Map.copyOf(labels);

        requestedPorts = requestedPorts == null
                ? Map.of()
                : requestedPorts;

        publishedPorts = publishedPorts == null
                ? Map.of()
                : publishedPorts;
    }

    /**
     * Returns whether every requested port is in effect.
     *
     * A container can run without its network, in which case
     * it is not reachable on any port.
     */
    boolean hasRequestedPorts() {
        return requestedPorts.entrySet()
                .stream()
                .allMatch(requested -> requested.getValue().equals(
                        publishedPorts.get(requested.getKey())
                ));
    }

    /**
     * Parses inspection output, or returns empty when it is
     * not a complete container description.
     */
    static Optional<DockerContainer> parse(String json) {
        try {
            return Optional.ofNullable(
                    MAPPER.readValue(json, DockerContainer.class)
            );
        } catch (JsonProcessingException exception) {
            return Optional.empty();
        }
    }

    /**
     * Converts to a workload observation.
     *
     * Returns empty for states CloudForge never requests or
     * that are still changing, such as paused or removing.
     */
    Optional<WorkloadObservation> observe(
            WorkloadIdentity identity
    ) {
        return switch (status) {
            case "created" -> Optional.of(
                    new WorkloadObservation(
                            identity,
                            WorkloadState.CREATED,
                            id,
                            null
                    )
            );
            case "running" -> Optional.of(
                    new WorkloadObservation(
                            identity,
                            WorkloadState.RUNNING,
                            id,
                            null
                    )
            );
            case "exited" -> Optional.of(
                    new WorkloadObservation(
                            identity,
                            WorkloadState.EXITED,
                            id,
                            exitCode
                    )
            );
            default -> Optional.empty();
        };
    }
}
