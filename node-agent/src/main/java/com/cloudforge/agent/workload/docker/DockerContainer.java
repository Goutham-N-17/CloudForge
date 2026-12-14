package com.cloudforge.agent.workload.docker;

import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadObservation;
import com.cloudforge.agent.workload.WorkloadState;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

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
 */
record DockerContainer(
        String id,
        String status,
        Integer exitCode,
        String startedAt,
        Map<String, String> labels
) {

    /**
     * Docker template selecting exactly the fields above.
     */
    static final String INSPECT_FORMAT =
            "{\"id\":{{json .Id}}"
                    + ",\"status\":{{json .State.Status}}"
                    + ",\"exitCode\":{{json .State.ExitCode}}"
                    + ",\"startedAt\":{{json .State.StartedAt}}"
                    + ",\"labels\":{{json .Config.Labels}}}";

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

    DockerContainer {

        if (id == null || id.isBlank()
                || status == null
                || exitCode == null
                || startedAt == null) {
            throw new IllegalArgumentException(
                    "Container details are incomplete"
            );
        }

        // Docker reports null for a container without labels.
        labels = labels == null ? Map.of() : Map.copyOf(labels);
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
