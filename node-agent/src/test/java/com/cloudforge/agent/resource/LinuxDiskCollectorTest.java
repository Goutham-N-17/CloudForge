package com.cloudforge.agent.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LinuxDiskCollectorTest {

    private static final long MIB =
            1024L * 1024L;

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldConvertBytesToMib()
            throws IOException {

        var reading = LinuxDiskCollector.fromBytes(
                10000 * MIB,
                4000 * MIB
        );

        assertEquals(10000, reading.capacityMib());
        assertEquals(4000, reading.freeMib());
    }

    @Test
    void shouldAllowZeroFreeSpace()
            throws IOException {

        var reading = LinuxDiskCollector.fromBytes(
                1000 * MIB,
                0
        );

        assertEquals(0, reading.freeMib());
    }

    @Test
    void shouldAllowFullyAvailableDisk()
            throws IOException {

        var reading = LinuxDiskCollector.fromBytes(
                1000 * MIB,
                1000 * MIB
        );

        assertEquals(1000, reading.freeMib());
    }

    @Test
    void shouldRejectNegativeCapacity() {

        assertThrows(
                IOException.class,
                () -> LinuxDiskCollector.fromBytes(-1, 0)
        );
    }

    @Test
    void shouldRejectInsufficientCapacity() {

        assertThrows(
                IOException.class,
                () -> LinuxDiskCollector.fromBytes(100, 0)
        );
    }

    @Test
    void shouldRejectNegativeFreeSpace() {

        assertThrows(
                IOException.class,
                () -> LinuxDiskCollector.fromBytes(
                        1000 * MIB, -1
                )
        );
    }

    @Test
    void shouldRejectFreeSpaceExceedingCapacity() {

        assertThrows(
                IOException.class,
                () -> LinuxDiskCollector.fromBytes(
                        1000 * MIB, 2000 * MIB
                )
        );
    }

    @Test
    void shouldRejectRelativeStoragePath() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new LinuxDiskCollector(
                        Path.of("relative")
                )
        );
    }

    @Test
    void shouldCollectRealFilesystemCapacity()
            throws IOException {

        var collector =
                new LinuxDiskCollector(
                        temporaryDirectory.toAbsolutePath()
                );

        var reading = collector.collect();

        assertTrue(reading.capacityMib() > 0);

        assertTrue(reading.freeMib() >= 0);

        assertTrue(
                reading.freeMib() <= reading.capacityMib()
        );
    }

    @Test
    void shouldRejectMissingStoragePath() {

        var collector =
                new LinuxDiskCollector(
                        temporaryDirectory.resolve("missing")
                );

        assertThrows(
                IOException.class,
                collector::collect
        );
    }

    @Test
    void shouldRejectInvalidDiskReading() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new LinuxDiskCollector
                        .DiskReading(1000, 1001)
        );
    }
}