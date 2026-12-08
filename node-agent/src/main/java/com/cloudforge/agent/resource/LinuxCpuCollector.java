package com.cloudforge.agent.resource;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class LinuxCpuCollector {

    private static final Path CPU_STAT =
            Path.of("/proc/stat");

    private static final long SAMPLE_INTERVAL_MS = 250;

    record CpuTimes(
            long total,
            long idle
    ) {

        CpuTimes {

            if (total < 0 || idle < 0 || idle > total) {

                throw new IllegalArgumentException(
                        "Invalid CPU counters"
                );
            }
        }
    }

    public int collectCapacityMillicores() {

        return Math.multiplyExact(
                Runtime.getRuntime().availableProcessors(),
                1000
        );
    }

    public double collectUsagePercent()
            throws IOException, InterruptedException {

        CpuTimes first = readCpuTimes();

        Thread.sleep(SAMPLE_INTERVAL_MS);

        CpuTimes second = readCpuTimes();

        return calculateUsage(first, second);
    }

    private CpuTimes readCpuTimes()
            throws IOException {

        try (BufferedReader reader =
                     Files.newBufferedReader(CPU_STAT)) {

            return parseCpuLine(reader.readLine());
        }
    }

    static CpuTimes parseCpuLine(String line)
            throws IOException {

        if (line == null || line.isBlank()) {

            throw new IOException(
                    "CPU statistics are unavailable"
            );
        }

        String[] fields = line.strip().split("\\s+");

        if (fields.length < 9
                || !"cpu".equals(fields[0])) {

            throw new IOException(
                    "Invalid aggregate CPU statistics"
            );
        }

        try {

            long[] counters = new long[8];

            long total = 0;

            for (int i = 0; i < counters.length; i++) {

                counters[i] = Long.parseLong(fields[i + 1]);

                if (counters[i] < 0) {

                    throw new IllegalArgumentException();
                }

                total = Math.addExact(total, counters[i]);
            }

            long idle = Math.addExact(
                    counters[3],
                    counters[4]
            );

            return new CpuTimes(total, idle);

        } catch (IllegalArgumentException |
                 ArithmeticException exception) {

            throw new IOException(
                    "Invalid CPU counter values"
            );
        }
    }

    static double calculateUsage(
            CpuTimes first,
            CpuTimes second
    ) throws IOException {

        long totalDelta =
                second.total() - first.total();

        long idleDelta =
                second.idle() - first.idle();

        if (totalDelta <= 0
                || idleDelta < 0
                || idleDelta > totalDelta) {

            throw new IOException(
                    "Invalid CPU sampling interval"
            );
        }

        long activeDelta = totalDelta - idleDelta;

        return (double) activeDelta
                / totalDelta * 100.0;
    }
}