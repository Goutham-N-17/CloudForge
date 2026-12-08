package com.cloudforge.agent.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LinuxMemoryCollectorTest {

    @Test
    void shouldParseMemoryStatistics()
            throws IOException {

        var reading =
                LinuxMemoryCollector.parseMemoryInfo(
                        List.of(
                                "MemTotal: 8192000 kB",
                                "MemAvailable: 6144000 kB"
                        )
                );

        assertEquals(8000, reading.capacityMib());
        assertEquals(2000, reading.usedMib());
    }

    @Test
    void shouldParseActualLinuxStatistics()
            throws IOException {

        var reading =
                LinuxMemoryCollector.parseMemoryInfo(
                        List.of(
                                "MemTotal: 7972056 kB",
                                "MemFree: 6761132 kB",
                                "MemAvailable: 7175656 kB"
                        )
                );

        assertEquals(7785, reading.capacityMib());
        assertEquals(777, reading.usedMib());
    }

    @Test
    void shouldAllowZeroMemoryUsage()
            throws IOException {

        var reading =
                LinuxMemoryCollector.parseMemoryInfo(
                        List.of(
                                "MemTotal: 1024000 kB",
                                "MemAvailable: 1024000 kB"
                        )
                );

        assertEquals(0, reading.usedMib());
    }

    @Test
    void shouldAllowFullyUsedMemory()
            throws IOException {

        var reading =
                LinuxMemoryCollector.parseMemoryInfo(
                        List.of(
                                "MemTotal: 1024000 kB",
                                "MemAvailable: 0 kB"
                        )
                );

        assertEquals(1000, reading.usedMib());
    }

    @Test
    void shouldRejectMissingTotal() {

        assertThrows(
                IOException.class,
                () -> LinuxMemoryCollector.parseMemoryInfo(
                        List.of("MemAvailable: 1024 kB")
                )
        );
    }

    @Test
    void shouldRejectMissingAvailable() {

        assertThrows(
                IOException.class,
                () -> LinuxMemoryCollector.parseMemoryInfo(
                        List.of("MemTotal: 1024 kB")
                )
        );
    }

    @Test
    void shouldRejectAvailableExceedingTotal() {

        assertThrows(
                IOException.class,
                () -> LinuxMemoryCollector.parseMemoryInfo(
                        List.of(
                                "MemTotal: 1024 kB",
                                "MemAvailable: 2048 kB"
                        )
                )
        );
    }

    @Test
    void shouldRejectDuplicateTotal() {

        assertThrows(
                IOException.class,
                () -> LinuxMemoryCollector.parseMemoryInfo(
                        List.of(
                                "MemTotal: 2048 kB",
                                "MemTotal: 4096 kB",
                                "MemAvailable: 1024 kB"
                        )
                )
        );
    }

    @Test
    void shouldRejectDuplicateAvailable() {

        assertThrows(
                IOException.class,
                () -> LinuxMemoryCollector.parseMemoryInfo(
                        List.of(
                                "MemTotal: 4096 kB",
                                "MemAvailable: 1024 kB",
                                "MemAvailable: 2048 kB"
                        )
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "MemTotal: -1 kB",
            "MemTotal: 0 kB",
            "MemTotal: 1 kB",
            "MemTotal: invalid kB",
            "MemTotal: 2048 MB",
            "MemTotal: 2048",
            "MemTotal: 9223372036854775808 kB"
    })
    void shouldRejectInvalidMemoryStatistics(
            String line
    ) {

        assertThrows(
                IOException.class,
                () -> LinuxMemoryCollector.parseMemoryInfo(
                        List.of(
                                line,
                                "MemAvailable: 0 kB"
                        )
                )
        );
    }

    @Test
    void shouldRejectInvalidReading() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new LinuxMemoryCollector
                        .MemoryReading(1000, 1001)
        );
    }
}