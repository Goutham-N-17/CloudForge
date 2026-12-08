package com.cloudforge.agent.enrollment;

import com.cloudforge.agent.dto.AgentRegistrationRequest;
import com.cloudforge.agent.resource.ResourceCollector;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

public final class DefaultRegistrationRequestFactory
        implements AgentEnrollmentService.RegistrationRequestFactory {

    private final String agentVersion;

    private final ResourceCollector resourceCollector;

    public DefaultRegistrationRequestFactory(
            String agentVersion,
            ResourceCollector resourceCollector
    ) {

        if (agentVersion == null
                || agentVersion.isBlank()) {

            throw new IllegalArgumentException(
                    "Agent version is required"
            );
        }

        this.agentVersion = agentVersion;

        this.resourceCollector =
                Objects.requireNonNull(resourceCollector);
    }

    @Override
    public AgentRegistrationRequest create(
            String enrollmentToken,
            String nodeName
    ) throws IOException {

        try {

            String platform =
                    System.getProperty("os.name");

            if (!"Linux".equalsIgnoreCase(platform)) {

                throw new IOException(
                        "Linux runtime is required"
                );
            }

            String hostname = Files.readString(
                    Path.of("/proc/sys/kernel/hostname")
            ).strip();

            var capacity =
                    resourceCollector.collectCapacity();

            return new AgentRegistrationRequest(

                    enrollmentToken,

                    nodeName,

                    hostname,

                    platform,

                    System.getProperty("os.arch"),

                    System.getProperty("os.version"),

                    agentVersion,

                    capacity.cpuCapacityMillicores(),

                    capacity.memoryCapacityMib(),

                    capacity.diskCapacityMib()
            );

        } catch (IOException | RuntimeException exception) {

            throw new IOException(
                    "Unable to collect Agent registration metadata"
            );
        }
    }
}