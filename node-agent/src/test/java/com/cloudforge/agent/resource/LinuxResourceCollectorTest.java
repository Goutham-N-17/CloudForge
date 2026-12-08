package com.cloudforge.agent.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class LinuxResourceCollectorTest {

    private static final Instant NOW =
            Instant.parse("2026-12-07T10:00:00Z");

    private static final Clock CLOCK =
            Clock.fixed(NOW, ZoneOffset.UTC);

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldCollectResourceCapacity()
            throws IOException {

        ResourceCollector collector =
                new LinuxResourceCollector(
                        temporaryDirectory
                );

        ResourceCapacity capacity =
                collector.collectCapacity();

        assertTrue(
                capacity.cpuCapacityMillicores() > 0
        );

        assertTrue(
                capacity.memoryCapacityMib() > 0
        );

        assertNotNull(
                capacity.diskCapacityMib()
        );

        assertTrue(
                capacity.diskCapacityMib() > 0
        );
    }

    @Test
    void shouldCollectValidResourceSnapshot()
            throws Exception {

        ResourceCollector collector =
                new LinuxResourceCollector(
                        temporaryDirectory,
                        CLOCK
                );

        ResourceSnapshot snapshot =
                collector.collectSnapshot();

        assertTrue(
                Double.isFinite(
                        snapshot.cpuUsagePercent()
                )
        );

        assertTrue(
                snapshot.cpuUsagePercent() >= 0
        );

        assertTrue(
                snapshot.cpuUsagePercent() <= 100
        );

        assertTrue(
                snapshot.memoryUsedMib() >= 0
        );

        assertTrue(
                snapshot.memoryUsedMib()
                        <= snapshot.capacity()
                                   .memoryCapacityMib()
        );

        assertNotNull(snapshot.diskFreeMib());

        assertTrue(snapshot.diskFreeMib() >= 0);

        assertTrue(
                snapshot.diskFreeMib()
                        <= snapshot.capacity()
                                   .diskCapacityMib()
        );

        assertEquals(NOW, snapshot.sampledAt());
    }

    @Test
    void shouldAllowUnavailableDiskCapacity()
            throws IOException {

        ResourceCollector collector =
                new LinuxResourceCollector(
                        temporaryDirectory.resolve("missing")
                );

        var capacity =
                collector.collectCapacity();

        assertTrue(
                capacity.cpuCapacityMillicores() > 0
        );

        assertTrue(
                capacity.memoryCapacityMib() > 0
        );

        assertNull(capacity.diskCapacityMib());
    }

    @Test
    void shouldAllowSnapshotWithoutDiskInformation()
            throws Exception {

        ResourceCollector collector =
                new LinuxResourceCollector(
                        temporaryDirectory.resolve("missing"),
                        CLOCK
                );

        var snapshot =
                collector.collectSnapshot();

        assertNull(
                snapshot.capacity().diskCapacityMib()
        );

        assertNull(snapshot.diskFreeMib());

        assertEquals(NOW, snapshot.sampledAt());
    }

    @Test
    void shouldPropagateSamplingInterruption() {

        ResourceCollector collector =
                new LinuxResourceCollector(
                        temporaryDirectory
                );

        Thread.currentThread().interrupt();

        try {

            assertThrows(
                    InterruptedException.class,
                    collector::collectSnapshot
            );

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldRejectRelativeStoragePath() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new LinuxResourceCollector(
                        Path.of("relative")
                )
        );
    }

    @Test
    void shouldRejectNullStoragePath() {

        assertThrows(
                NullPointerException.class,
                () -> new LinuxResourceCollector(null)
        );
    }

    @Test
    void shouldRejectNullClock() {

        assertThrows(
                NullPointerException.class,
                () -> new LinuxResourceCollector(
                        temporaryDirectory,
                        null
                )
        );
    }
}