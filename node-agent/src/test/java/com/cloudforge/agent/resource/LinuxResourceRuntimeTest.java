package com.cloudforge.agent.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class LinuxResourceRuntimeTest {

    @Test
    void shouldCollectRealNodeResources()
            throws Exception {

        ResourceCollector collector =
                new LinuxResourceCollector(
                        Path.of(System.getProperty("user.home"))
                );

        ResourceSnapshot snapshot =
                collector.collectSnapshot();

        ResourceCapacity capacity =
                snapshot.capacity();

        System.out.println("===== REAL RESOURCE SNAPSHOT =====");

        System.out.println(
                "CPU capacity (millicores): "
                        + capacity.cpuCapacityMillicores()
        );

        System.out.printf(
                "CPU utilization: %.2f%%%n",
                snapshot.cpuUsagePercent()
        );

        System.out.println(
                "Memory capacity (MiB): "
                        + capacity.memoryCapacityMib()
        );

        System.out.println(
                "Memory used (MiB): "
                        + snapshot.memoryUsedMib()
        );

        System.out.println(
                "Disk capacity (MiB): "
                        + capacity.diskCapacityMib()
        );

        System.out.println(
                "Disk available (MiB): "
                        + snapshot.diskFreeMib()
        );

        System.out.println(
                "Sample timestamp: "
                        + snapshot.sampledAt()
        );

        assertTrue(capacity.cpuCapacityMillicores() > 0);

        assertTrue(capacity.memoryCapacityMib() > 0);

        assertTrue(Double.isFinite(snapshot.cpuUsagePercent()));

        assertTrue(snapshot.cpuUsagePercent() >= 0);

        assertTrue(snapshot.cpuUsagePercent() <= 100);

        assertTrue(snapshot.memoryUsedMib() >= 0);

        assertTrue(
                snapshot.memoryUsedMib()
                        <= capacity.memoryCapacityMib()
        );

        assertNotNull(capacity.diskCapacityMib());

        assertNotNull(snapshot.diskFreeMib());

        assertTrue(snapshot.diskFreeMib() >= 0);

        assertTrue(
                snapshot.diskFreeMib()
                        <= capacity.diskCapacityMib()
        );
    }
}