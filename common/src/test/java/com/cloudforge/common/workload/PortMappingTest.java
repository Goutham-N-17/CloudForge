package com.cloudforge.common.workload;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PortMappingTest {

    @ParameterizedTest
    @ValueSource(ints = {1, 65_535})
    void shouldAcceptPortBoundaries(int port) {
        PortMapping mapping = new PortMapping(port, port);
        assertEquals(port, mapping.hostPort());
        assertEquals(port, mapping.containerPort());
    }

    @ParameterizedTest
    @CsvSource({
            "0, 80",
            "-1, 80",
            "65536, 80",
            "8080, 0",
            "8080, -1",
            "8080, 65536"
    })
    void shouldRejectPortsOutOfRange(int host, int container) {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PortMapping(host, container)
        );
    }
}
