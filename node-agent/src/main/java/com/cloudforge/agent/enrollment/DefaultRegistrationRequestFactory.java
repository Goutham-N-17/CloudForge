package com.cloudforge.agent.enrollment;

import com.cloudforge.agent.dto.AgentRegistrationRequest;

import com.sun.management.OperatingSystemMXBean;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;

public final class DefaultRegistrationRequestFactory
        implements AgentEnrollmentService.RegistrationRequestFactory {

    private static final long BYTES_PER_MIB =
            1024L * 1024L;

    private final String agentVersion;

    public DefaultRegistrationRequestFactory(
            String agentVersion
    ) {

        if (agentVersion == null
                || agentVersion.isBlank()) {

            throw new IllegalArgumentException(
                    "Agent version is required"
            );
        }

        this.agentVersion = agentVersion;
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

            String hostname =
                    Files.readString(
                            Path.of("/proc/sys/kernel/hostname")
                    ).strip();

            String architecture =
                    System.getProperty("os.arch");

            String osVersion =
                    System.getProperty("os.version");

            int cpuCapacityMillicores =
                    Math.multiplyExact(
                            Runtime.getRuntime()
                                    .availableProcessors(),
                            1000
                    );

            var operatingSystem =
                    ManagementFactory.getOperatingSystemMXBean();

            if (!(operatingSystem
                    instanceof OperatingSystemMXBean linux)) {

                throw new IOException(
                        "Runtime memory capacity is unavailable"
                );
            }

            long memoryCapacityMib =
                    linux.getTotalMemorySize()
                            / BYTES_PER_MIB;

            return new AgentRegistrationRequest(

                    enrollmentToken,

                    nodeName,

                    hostname,

                    platform,

                    architecture,

                    osVersion,

                    agentVersion,

                    cpuCapacityMillicores,

                    memoryCapacityMib,

                    null
            );

        } catch (IOException | RuntimeException exception) {

            throw new IOException(
                    "Unable to collect Agent registration metadata"
            );
        }
    }
}