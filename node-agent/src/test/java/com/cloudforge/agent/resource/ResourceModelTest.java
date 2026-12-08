package com.cloudforge.agent.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class ResourceModelTest {

    private static final Instant NOW =
            Instant.parse("2026-12-07T10:00:00Z");

    private static final ResourceCapacity CAPACITY =
            new ResourceCapacity(
                    12000,
                    7785,
                    100000L
            );

    @Test
    void shouldCreateValidCapacity() {

        assertEquals(12000, CAPACITY.cpuCapacityMillicores());

        assertEquals(7785, CAPACITY.memoryCapacityMib());

        assertEquals(100000L, CAPACITY.diskCapacityMib());
    }

    @Test
    void shouldAllowUnknownDiskCapacity() {

        var capacity = new ResourceCapacity(
                1000,
                1024,
                null
        );

        assertNull(capacity.diskCapacityMib());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void shouldRejectInvalidCpuCapacity(int cpu) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ResourceCapacity(cpu, 1024, null)
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void shouldRejectInvalidMemoryCapacity(long memory) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ResourceCapacity(1000, memory, null)
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void shouldRejectInvalidDiskCapacity(long disk) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ResourceCapacity(1000, 1024, disk)
        );
    }

    @Test
    void shouldCreateValidSnapshot() {

        var snapshot = new ResourceSnapshot(
                CAPACITY,
                25.5,
                777,
                50000L,
                NOW
        );

        assertEquals(CAPACITY, snapshot.capacity());

        assertEquals(25.5, snapshot.cpuUsagePercent());

        assertEquals(777, snapshot.memoryUsedMib());

        assertEquals(50000L, snapshot.diskFreeMib());

        assertEquals(NOW, snapshot.sampledAt());
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, 100.0})
    void shouldAllowCpuUsageBoundaries(double usage) {

        assertDoesNotThrow(
                () -> new ResourceSnapshot(
                        CAPACITY,
                        usage,
                        777,
                        50000L,
                        NOW
                )
        );
    }

    @ParameterizedTest
    @ValueSource(doubles = {
            -0.01,
            100.01,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY
    })
    void shouldRejectInvalidCpuUsage(double usage) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ResourceSnapshot(
                        CAPACITY,
                        usage,
                        777,
                        50000L,
                        NOW
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 7785})
    void shouldAllowMemoryBoundaries(long memory) {

        assertDoesNotThrow(
                () -> new ResourceSnapshot(
                        CAPACITY,
                        50,
                        memory,
                        50000L,
                        NOW
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 7786, Long.MAX_VALUE})
    void shouldRejectInvalidMemoryUsage(long memory) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ResourceSnapshot(
                        CAPACITY,
                        50,
                        memory,
                        50000L,
                        NOW
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 100000})
    void shouldAllowDiskBoundaries(long disk) {

        assertDoesNotThrow(
                () -> new ResourceSnapshot(
                        CAPACITY,
                        50,
                        777,
                        disk,
                        NOW
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 100001, Long.MAX_VALUE})
    void shouldRejectInvalidDiskAvailability(long disk) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ResourceSnapshot(
                        CAPACITY,
                        50,
                        777,
                        disk,
                        NOW
                )
        );
    }

    @Test
    void shouldAllowUnknownDiskAvailability() {

        var snapshot = new ResourceSnapshot(
                CAPACITY,
                50,
                777,
                null,
                NOW
        );

        assertNull(snapshot.diskFreeMib());
    }

    @Test
    void shouldAllowEntirelyUnknownDiskInformation() {

        var capacity = new ResourceCapacity(
                1000,
                1024,
                null
        );

        var snapshot = new ResourceSnapshot(
                capacity,
                50,
                512,
                null,
                NOW
        );

        assertNull(snapshot.capacity().diskCapacityMib());

        assertNull(snapshot.diskFreeMib());
    }

    @Test
    void shouldRejectDiskAvailabilityWithoutCapacity() {

        var capacity = new ResourceCapacity(
                1000,
                1024,
                null
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ResourceSnapshot(
                        capacity,
                        50,
                        512,
                        100L,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectMissingCapacity() {

        assertThrows(
                NullPointerException.class,
                () -> new ResourceSnapshot(
                        null,
                        50,
                        512,
                        null,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectMissingTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new ResourceSnapshot(
                        CAPACITY,
                        50,
                        777,
                        50000L,
                        null
                )
        );
    }
}