package com.cloudforge.agent.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class LinuxCpuCollectorTest {

    @Test
    void shouldParseAggregateCpuCounters()
            throws IOException {

        var times = LinuxCpuCollector.parseCpuLine(
                "cpu 100 20 30 400 50 5 10 15 0 0"
        );

        assertEquals(630, times.total());
        assertEquals(450, times.idle());
    }

    @Test
    void shouldExcludeGuestCounters()
            throws IOException {

        var times = LinuxCpuCollector.parseCpuLine(
                "cpu 100 20 30 400 50 5 10 15 70 10"
        );

        assertEquals(630, times.total());
    }

    @Test
    void shouldAcceptMultipleSpaces()
            throws IOException {

        var times = LinuxCpuCollector.parseCpuLine(
                "cpu    100  20  30  400  50  5  10  15"
        );

        assertEquals(630, times.total());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "cpu",
            "cpu0 100 20 30 400 50 5 10 15",
            "cpu 1 2 3",
            "cpu invalid 20 30 400 50 5 10 15",
            "cpu -1 20 30 400 50 5 10 15",
            "cpu 9223372036854775807 1 0 0 0 0 0 0"
    })
    void shouldRejectInvalidCpuStatistics(String line) {

        assertThrows(
                IOException.class,
                () -> LinuxCpuCollector.parseCpuLine(line)
        );
    }

    @Test
    void shouldCalculateCpuUsage()
            throws IOException {

        var first =
                new LinuxCpuCollector.CpuTimes(1000, 800);

        var second =
                new LinuxCpuCollector.CpuTimes(2000, 1550);

        assertEquals(
                25.0,
                LinuxCpuCollector.calculateUsage(first, second),
                0.0001
        );
    }

    @Test
    void shouldCalculateCompletelyIdleCpu()
            throws IOException {

        var first =
                new LinuxCpuCollector.CpuTimes(1000, 800);

        var second =
                new LinuxCpuCollector.CpuTimes(2000, 1800);

        assertEquals(
                0.0,
                LinuxCpuCollector.calculateUsage(first, second)
        );
    }

    @Test
    void shouldCalculateFullyUtilizedCpu()
            throws IOException {

        var first =
                new LinuxCpuCollector.CpuTimes(1000, 800);

        var second =
                new LinuxCpuCollector.CpuTimes(2000, 800);

        assertEquals(
                100.0,
                LinuxCpuCollector.calculateUsage(first, second)
        );
    }

    @Test
    void shouldRejectUnchangedTotalCounter() {

        var first =
                new LinuxCpuCollector.CpuTimes(1000, 800);

        assertThrows(
                IOException.class,
                () -> LinuxCpuCollector.calculateUsage(first, first)
        );
    }

    @Test
    void shouldRejectDecreasingTotalCounter() {

        var first =
                new LinuxCpuCollector.CpuTimes(1000, 800);

        var second =
                new LinuxCpuCollector.CpuTimes(900, 850);

        assertThrows(
                IOException.class,
                () -> LinuxCpuCollector.calculateUsage(first, second)
        );
    }

    @Test
    void shouldRejectDecreasingIdleCounter() {

        var first =
                new LinuxCpuCollector.CpuTimes(1000, 800);

        var second =
                new LinuxCpuCollector.CpuTimes(2000, 700);

        assertThrows(
                IOException.class,
                () -> LinuxCpuCollector.calculateUsage(first, second)
        );
    }

    @Test
    void shouldRejectIdleDeltaExceedingTotalDelta() {

        var first =
                new LinuxCpuCollector.CpuTimes(1000, 500);

        var second =
                new LinuxCpuCollector.CpuTimes(1100, 700);

        assertThrows(
                IOException.class,
                () -> LinuxCpuCollector.calculateUsage(first, second)
        );
    }

    @Test
    void shouldCollectPositiveCpuCapacity() {

        var collector = new LinuxCpuCollector();

        int capacity = collector.collectCapacityMillicores();

        assertTrue(capacity > 0);
        assertEquals(0, capacity % 1000);
    }
}