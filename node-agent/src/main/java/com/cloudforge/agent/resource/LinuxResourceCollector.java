package com.cloudforge.agent.resource;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Objects;

public final class LinuxResourceCollector
        implements ResourceCollector {

    private final LinuxCpuCollector cpuCollector;

    private final LinuxMemoryCollector memoryCollector;

    private final LinuxDiskCollector diskCollector;

    private final Clock clock;

    public LinuxResourceCollector(Path storagePath) {

        this(storagePath, Clock.systemUTC());
    }

    LinuxResourceCollector(
            Path storagePath,
            Clock clock
    ) {

        this.clock = Objects.requireNonNull(clock);

        this.cpuCollector = new LinuxCpuCollector();

        this.memoryCollector = new LinuxMemoryCollector();

        this.diskCollector =
                new LinuxDiskCollector(storagePath);
    }

    @Override
    public ResourceCapacity collectCapacity()
            throws IOException {

        requireLinux();

        int cpuCapacity =
                cpuCollector.collectCapacityMillicores();

        var memory = memoryCollector.collect();

        var disk = collectOptionalDisk();

        return new ResourceCapacity(

                cpuCapacity,

                memory.capacityMib(),

                disk == null
                        ? null
                        : disk.capacityMib()
        );
    }

    @Override
    public ResourceSnapshot collectSnapshot()
            throws IOException, InterruptedException {

        requireLinux();

        double cpuUsage =
                cpuCollector.collectUsagePercent();

        int cpuCapacity =
                cpuCollector.collectCapacityMillicores();

        var memory = memoryCollector.collect();

        var disk = collectOptionalDisk();

        var capacity = new ResourceCapacity(

                cpuCapacity,

                memory.capacityMib(),

                disk == null
                        ? null
                        : disk.capacityMib()
        );

        return new ResourceSnapshot(

                capacity,

                cpuUsage,

                memory.usedMib(),

                disk == null
                        ? null
                        : disk.freeMib(),

                clock.instant()
        );
    }

    private LinuxDiskCollector.DiskReading
            collectOptionalDisk() {

        try {

            return diskCollector.collect();

        } catch (IOException exception) {

            // Disk information is optional.
            // Unknown capacity must not be represented as zero.

            return null;
        }
    }

    private static void requireLinux()
            throws IOException {

        if (!"Linux".equalsIgnoreCase(
                System.getProperty("os.name")
        )) {

            throw new IOException(
                    "Linux runtime is required"
            );
        }
    }
}