package com.cloudforge.agent.resource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class LinuxMemoryCollector {

    private static final Path MEMINFO =
            Path.of("/proc/meminfo");

    private static final long KIB_PER_MIB = 1024;

    public record MemoryReading(
            long capacityMib,
            long usedMib
    ) {

        public MemoryReading {

            if (capacityMib <= 0
                    || usedMib < 0
                    || usedMib > capacityMib) {

                throw new IllegalArgumentException(
                        "Invalid memory reading"
                );
            }
        }
    }

    public MemoryReading collect()
            throws IOException {

        return parseMemoryInfo(
                Files.readAllLines(MEMINFO)
        );
    }

    static MemoryReading parseMemoryInfo(
            List<String> lines
    ) throws IOException {

        Long totalKib = null;
        Long availableKib = null;

        for (String line : lines) {

            if (line.startsWith("MemTotal:")) {

                if (totalKib != null) {

                    throw new IOException(
                            "Duplicate MemTotal field"
                    );
                }

                totalKib = parseKib(line);

            } else if (line.startsWith("MemAvailable:")) {

                if (availableKib != null) {

                    throw new IOException(
                            "Duplicate MemAvailable field"
                    );
                }

                availableKib = parseKib(line);
            }
        }

        if (totalKib == null
                || availableKib == null
                || totalKib < KIB_PER_MIB
                || availableKib > totalKib) {

            throw new IOException(
                    "Invalid Linux memory statistics"
            );
        }

        long capacityMib =
                totalKib / KIB_PER_MIB;

        long usedMib =
                (totalKib - availableKib)
                        / KIB_PER_MIB;

        return new MemoryReading(
                capacityMib,
                usedMib
        );
    }

    private static long parseKib(String line)
            throws IOException {

        String[] fields = line
                .substring(line.indexOf(':') + 1)
                .strip()
                .split("\\s+");

        if (fields.length != 2
                || !"kB".equals(fields[1])
                || !fields[0].matches("[0-9]+")) {

            throw new IOException(
                    "Invalid memory statistic format"
            );
        }

        try {

            return Long.parseLong(fields[0]);

        } catch (NumberFormatException exception) {

            throw new IOException(
                    "Invalid memory statistic value"
            );
        }
    }
}