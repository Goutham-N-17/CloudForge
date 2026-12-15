package com.cloudforge.controlplane.workload.domain;

import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.config.WorkloadProperties;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.workload.dto.ReservedCapacity;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AvailableCapacityTest {

    private static final WorkloadProperties HEADROOM =
            new WorkloadProperties(500, 512);

    private static final ReservedCapacity NONE =
            new ReservedCapacity(0, 0);

    @Test
    void shouldSubtractHeadroomAndReservations() {
        assertEquals(
                new AvailableCapacity(3250, 7616),
                AvailableCapacity.of(
                        node(4000, 8192),
                        HEADROOM,
                        new ReservedCapacity(250, 64)
                )
        );
    }

    @Test
    void shouldCheckCpuAndMemoryIndependently() {

        AvailableCapacity available =
                new AvailableCapacity(1000, 256);

        ResourceLimits exact = new ResourceLimits(1000, 256);
        ResourceLimits tooMuchCpu = new ResourceLimits(1001, 6);
        ResourceLimits tooMuchMemory = new ResourceLimits(10, 257);

        assertTrue(available.hasCpuFor(exact));
        assertTrue(available.hasMemoryFor(exact));

        assertFalse(available.hasCpuFor(tooMuchCpu));
        assertTrue(available.hasMemoryFor(tooMuchCpu));

        assertTrue(available.hasCpuFor(tooMuchMemory));
        assertFalse(available.hasMemoryFor(tooMuchMemory));
    }

    @Test
    void shouldStayNegativeWhenNodeIsTooSmall() {

        AvailableCapacity available = AvailableCapacity.of(
                node(400, 256),
                HEADROOM,
                NONE
        );

        assertEquals(
                new AvailableCapacity(-100, -256),
                available
        );
        assertFalse(available.hasCpuFor(
                new ResourceLimits(10, 6)
        ));
    }

    @Test
    void shouldNotOverflowForLargestValues() {

        AvailableCapacity available = AvailableCapacity.of(
                node(Integer.MAX_VALUE, Long.MAX_VALUE),
                new WorkloadProperties(0, 0),
                new ReservedCapacity(10L * Integer.MAX_VALUE, 0)
        );

        assertEquals(
                -9L * Integer.MAX_VALUE,
                available.cpuMillicores()
        );
        assertEquals(Long.MAX_VALUE, available.memoryMib());
    }

    @Test
    void shouldUseScarcerResourceForFreeShare() {

        AvailableCapacity total = new AvailableCapacity(2000, 1024);
        AvailableCapacity available =
                new AvailableCapacity(1500, 512);

        // CPU: 1000 of 2000 left, memory: 256 of 1024 left.
        assertEquals(0.25, available.freeShareAfter(
                new ResourceLimits(500, 256),
                total
        ));
        assertEquals(0.0, available.freeShareAfter(
                new ResourceLimits(1500, 256),
                total
        ));
    }

    private static Node node(int cpuMillicores, long memoryMib) {
        return new Node(
                "node",
                "host",
                "Linux",
                "x86_64",
                null,
                "0.1.0",
                cpuMillicores,
                memoryMib,
                null,
                Instant.parse("2026-12-14T10:00:00Z")
        );
    }
}
