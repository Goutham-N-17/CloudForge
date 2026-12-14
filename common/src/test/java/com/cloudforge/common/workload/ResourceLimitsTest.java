package com.cloudforge.common.workload;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ResourceLimitsTest {

    @ParameterizedTest
    @CsvSource({
            "10, 6",
            "250, 64",
            "1024000, 16777216"
    })
    void shouldAcceptLimitsWithinRange(int cpu, long memory) {

        ResourceLimits limits = new ResourceLimits(cpu, memory);

        assertEquals(cpu, limits.cpuMillicores());
        assertEquals(memory, limits.memoryMib());
    }

    @ParameterizedTest
    @CsvSource({
            "9, 64",
            "0, 64",
            "-1, 64",
            "1024001, 64",
            "2147483647, 64",
            "250, 5",
            "250, 0",
            "250, -1",
            "250, 16777217",
            "250, 9223372036854775807"
    })
    void shouldRejectLimitsOutOfRange(int cpu, long memory) {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ResourceLimits(cpu, memory)
        );
    }
}
