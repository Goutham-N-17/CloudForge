package com.cloudforge.common.workload;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkloadPayloadTest {

    private static final UUID WORKLOAD_ID = UUID.randomUUID();

    private static final ResourceLimits LIMITS =
            new ResourceLimits(250, 64);

    @Test
    void shouldKeepValidStartPayload() {

        PortMapping port = new PortMapping(18080, 80);

        WorkloadStartPayload payload = new WorkloadStartPayload(
                WORKLOAD_ID,
                1,
                "nginx:alpine",
                LIMITS,
                port
        );

        assertEquals(WORKLOAD_ID, payload.workloadId());
        assertEquals("nginx:alpine", payload.image());
        assertEquals(port, payload.port());
        assertNull(start(WORKLOAD_ID, 1, "nginx:alpine").port());
    }

    @Test
    void shouldRequireStartFields() {
        assertThrows(
                NullPointerException.class,
                () -> start(null, 1, "nginx:alpine")
        );
        assertThrows(
                NullPointerException.class,
                () -> start(WORKLOAD_ID, 1, null)
        );
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadStartPayload(
                        WORKLOAD_ID,
                        1,
                        "nginx:alpine",
                        null,
                        null
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "nginx", "--privileged", "a b:1"})
    void shouldRejectInvalidImage(String image) {
        assertThrows(
                IllegalArgumentException.class,
                () -> start(WORKLOAD_ID, 1, image)
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void shouldRejectNonPositiveGeneration(long generation) {
        assertThrows(
                IllegalArgumentException.class,
                () -> start(WORKLOAD_ID, generation, "nginx:alpine")
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> new WorkloadTargetPayload(
                        WORKLOAD_ID,
                        generation
                )
        );
    }

    private static WorkloadStartPayload start(
            UUID workloadId,
            long generation,
            String image
    ) {
        return new WorkloadStartPayload(
                workloadId,
                generation,
                image,
                LIMITS,
                null
        );
    }
}
