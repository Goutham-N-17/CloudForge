package com.cloudforge.agent.workload;

import com.cloudforge.common.enums.WorkloadState;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Validation rules of the workload input and output types.
 */
class WorkloadModelTest {

    private static final WorkloadIdentity IDENTITY =
            new WorkloadIdentity(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    1
            );

    private static final ImageReference IMAGE =
            new ImageReference("nginx:alpine");

    private static final ResourceLimits LIMITS =
            new ResourceLimits(250, 64);

    // ========================================================
    // A. Identity, limits and ports
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void shouldRejectNonPositiveGeneration(long generation) {
        assertThrows(
                IllegalArgumentException.class,
                () -> new WorkloadIdentity(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        generation
                )
        );
    }

    @Test
    void shouldRequireNodeAndWorkloadIds() {
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadIdentity(
                        null,
                        UUID.randomUUID(),
                        1
                )
        );
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadIdentity(
                        UUID.randomUUID(),
                        null,
                        1
                )
        );
    }

    @ParameterizedTest
    @CsvSource({"0, 64", "-1, 64", "250, 0", "250, -1"})
    void shouldRejectNonPositiveLimits(int cpu, long memory) {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ResourceLimits(cpu, memory)
        );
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

    @ParameterizedTest
    @ValueSource(ints = {1, 65_535})
    void shouldAcceptPortBoundaries(int port) {
        PortMapping mapping = new PortMapping(port, port);
        assertEquals(port, mapping.hostPort());
        assertEquals(port, mapping.containerPort());
    }

    // ========================================================
    // B. Specification
    // ========================================================

    @Test
    void shouldCopyPortsDefensively() {

        List<PortMapping> ports = new ArrayList<>(
                List.of(new PortMapping(8080, 80))
        );

        WorkloadSpec spec =
                new WorkloadSpec(IDENTITY, IMAGE, LIMITS, ports);

        ports.add(new PortMapping(8081, 81));

        assertEquals(1, spec.ports().size());

        assertThrows(
                UnsupportedOperationException.class,
                () -> spec.ports().clear()
        );
    }

    @Test
    void shouldRejectDuplicateHostPortsOnly() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new WorkloadSpec(
                        IDENTITY,
                        IMAGE,
                        LIMITS,
                        List.of(
                                new PortMapping(8080, 80),
                                new PortMapping(8080, 81)
                        )
                )
        );

        WorkloadSpec sharedContainerPort = new WorkloadSpec(
                IDENTITY,
                IMAGE,
                LIMITS,
                List.of(
                        new PortMapping(8080, 80),
                        new PortMapping(8081, 80)
                )
        );

        assertEquals(2, sharedContainerPort.ports().size());
    }

    @Test
    void shouldRequireEverySpecificationField() {

        List<PortMapping> none = List.of();

        assertThrows(
                NullPointerException.class,
                () -> new WorkloadSpec(null, IMAGE, LIMITS, none)
        );
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadSpec(IDENTITY, null, LIMITS, none)
        );
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadSpec(IDENTITY, IMAGE, null, none)
        );
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadSpec(IDENTITY, IMAGE, LIMITS, null)
        );
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadSpec(
                        IDENTITY,
                        IMAGE,
                        LIMITS,
                        Arrays.asList((PortMapping) null)
                )
        );
    }

    // ========================================================
    // C. Observations and outcomes
    // ========================================================

    @Test
    void shouldDescribeAbsentWorkload() {

        WorkloadObservation absent =
                WorkloadObservation.absent(IDENTITY);

        assertEquals(WorkloadState.ABSENT, absent.state());
        assertNull(absent.runtimeId());
        assertNull(absent.exitCode());
    }

    @ParameterizedTest
    @CsvSource({
            "ABSENT, container-1, ",
            "ABSENT, , 0",
            "CREATED, , ",
            "CREATED, container-1, 0",
            "RUNNING, , ",
            "RUNNING, ' ', ",
            "RUNNING, container-1, 0",
            "EXITED, container-1, ",
            "EXITED, , 0"
    })
    void shouldRejectContradictoryObservation(
            WorkloadState state,
            String runtimeId,
            Integer exitCode
    ) {
        assertThrows(
                IllegalArgumentException.class,
                () -> new WorkloadObservation(
                        IDENTITY,
                        state,
                        runtimeId,
                        exitCode
                )
        );
    }

    @Test
    void shouldRequireOutcomeDetails() {
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadOutcome.Succeeded(null)
        );
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadOutcome.Failed(null)
        );
        assertThrows(
                NullPointerException.class,
                () -> new WorkloadOutcome.Uncertain(null)
        );
    }
}
