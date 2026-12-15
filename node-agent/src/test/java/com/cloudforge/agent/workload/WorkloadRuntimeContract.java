package com.cloudforge.agent.workload;

import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.common.workload.ResourceLimits;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behavior every WorkloadRuntime implementation must satisfy.
 *
 * Implement this interface in a test class to run the whole
 * contract against that implementation.
 */
public interface WorkloadRuntimeContract {

    Duration TIMEOUT = Duration.ofSeconds(60);

    WorkloadRuntime runtime();

    /** Returns a valid specification for a new workload. */
    WorkloadSpec newSpec();

    // ========================================================
    // A. Lifecycle
    // ========================================================

    @Test
    default void shouldObserveUnknownWorkloadAsAbsent()
            throws InterruptedException {

        WorkloadIdentity identity = newSpec().identity();

        assertEquals(
                WorkloadObservation.absent(identity),
                observed(runtime().inspect(identity, TIMEOUT))
        );
    }

    @Test
    default void shouldStartStopAndRestartTheSameContainer()
            throws InterruptedException {

        WorkloadSpec spec = newSpec();
        WorkloadIdentity identity = spec.identity();

        WorkloadObservation started =
                observed(runtime().start(spec, TIMEOUT));

        assertEquals(identity, started.identity());
        assertEquals(WorkloadState.RUNNING, started.state());

        assertEquals(
                started,
                observed(runtime().inspect(identity, TIMEOUT))
        );

        WorkloadObservation stopped =
                observed(runtime().stop(identity, TIMEOUT));

        assertEquals(WorkloadState.EXITED, stopped.state());
        assertNotNull(stopped.exitCode());
        assertEquals(started.runtimeId(), stopped.runtimeId());

        assertEquals(
                started,
                observed(runtime().restart(identity, TIMEOUT))
        );
    }

    @Test
    default void shouldRestartRunningWorkload()
            throws InterruptedException {

        WorkloadSpec spec = newSpec();

        WorkloadObservation started =
                observed(runtime().start(spec, TIMEOUT));

        assertEquals(
                started,
                observed(runtime().restart(
                        spec.identity(),
                        TIMEOUT
                ))
        );
    }

    // ========================================================
    // B. Safe repetition
    // ========================================================

    @Test
    default void shouldReuseRunningContainerOnRepeatedStart()
            throws InterruptedException {

        WorkloadSpec spec = newSpec();

        assertEquals(
                observed(runtime().start(spec, TIMEOUT)),
                observed(runtime().start(spec, TIMEOUT))
        );
    }

    @Test
    default void shouldReuseStoppedContainerOnStart()
            throws InterruptedException {

        WorkloadSpec spec = newSpec();

        WorkloadObservation started =
                observed(runtime().start(spec, TIMEOUT));

        runtime().stop(spec.identity(), TIMEOUT);

        assertEquals(
                started,
                observed(runtime().start(spec, TIMEOUT))
        );
    }

    @Test
    default void shouldTreatRepeatedStopAsSuccess()
            throws InterruptedException {

        WorkloadSpec spec = newSpec();

        runtime().start(spec, TIMEOUT);

        assertEquals(
                observed(runtime().stop(spec.identity(), TIMEOUT)),
                observed(runtime().stop(spec.identity(), TIMEOUT))
        );
    }

    @Test
    default void shouldTreatStopOfAbsentWorkloadAsSuccess()
            throws InterruptedException {

        WorkloadIdentity identity = newSpec().identity();

        assertEquals(
                WorkloadObservation.absent(identity),
                observed(runtime().stop(identity, TIMEOUT))
        );
    }

    // ========================================================
    // C. Definitive failures
    // ========================================================

    @Test
    default void shouldNotRestartAbsentWorkload()
            throws InterruptedException {

        WorkloadIdentity identity = newSpec().identity();

        assertFailed(
                WorkloadFailureReason.WORKLOAD_ABSENT,
                runtime().restart(identity, TIMEOUT)
        );

        assertEquals(
                WorkloadState.ABSENT,
                observed(runtime().inspect(identity, TIMEOUT))
                        .state()
        );
    }

    @Test
    default void shouldNotReplaceWorkloadWithDifferentSpecification()
            throws InterruptedException {

        WorkloadSpec original = newSpec();

        WorkloadObservation started =
                observed(runtime().start(original, TIMEOUT));

        WorkloadSpec changed = new WorkloadSpec(
                original.identity(),
                original.image(),
                new ResourceLimits(
                        original.limits().cpuMillicores() + 100,
                        original.limits().memoryMib()
                ),
                original.ports()
        );

        assertFailed(
                WorkloadFailureReason.WORKLOAD_CONFLICT,
                runtime().start(changed, TIMEOUT)
        );

        assertEquals(
                started,
                observed(runtime().inspect(
                        original.identity(),
                        TIMEOUT
                ))
        );
    }

    @Test
    default void shouldNotTouchWorkloadOwnedByAnotherIdentity()
            throws InterruptedException {

        WorkloadSpec spec = newSpec();
        WorkloadIdentity owner = spec.identity();

        WorkloadObservation started =
                observed(runtime().start(spec, TIMEOUT));

        List<WorkloadIdentity> foreignIdentities = List.of(
                new WorkloadIdentity(
                        UUID.randomUUID(),
                        owner.workloadId(),
                        owner.generation()
                ),
                new WorkloadIdentity(
                        owner.nodeId(),
                        owner.workloadId(),
                        owner.generation() + 1
                )
        );

        for (WorkloadIdentity foreign : foreignIdentities) {

            WorkloadSpec foreignSpec = new WorkloadSpec(
                    foreign,
                    spec.image(),
                    spec.limits(),
                    spec.ports()
            );

            List<WorkloadOutcome> outcomes = List.of(
                    runtime().start(foreignSpec, TIMEOUT),
                    runtime().stop(foreign, TIMEOUT),
                    runtime().restart(foreign, TIMEOUT),
                    runtime().inspect(foreign, TIMEOUT)
            );

            for (WorkloadOutcome outcome : outcomes) {
                assertFailed(
                        WorkloadFailureReason.WORKLOAD_CONFLICT,
                        outcome
                );
            }
        }

        assertEquals(
                started,
                observed(runtime().inspect(owner, TIMEOUT))
        );
    }

    // ========================================================
    // D. Invalid arguments and interruption
    // ========================================================

    @Test
    default void shouldRejectInvalidArgumentsWithoutSideEffects()
            throws InterruptedException {

        WorkloadSpec spec = newSpec();
        WorkloadIdentity identity = spec.identity();

        assertThrows(
                NullPointerException.class,
                () -> runtime().start(null, TIMEOUT)
        );

        assertThrows(
                NullPointerException.class,
                () -> runtime().start(spec, null)
        );

        for (Duration invalid : List.of(
                Duration.ZERO,
                Duration.ofSeconds(-1)
        )) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> runtime().start(spec, invalid)
            );
            assertThrows(
                    IllegalArgumentException.class,
                    () -> runtime().stop(identity, invalid)
            );
            assertThrows(
                    IllegalArgumentException.class,
                    () -> runtime().restart(identity, invalid)
            );
            assertThrows(
                    IllegalArgumentException.class,
                    () -> runtime().inspect(identity, invalid)
            );
        }

        assertEquals(
                WorkloadState.ABSENT,
                observed(runtime().inspect(identity, TIMEOUT))
                        .state()
        );
    }

    @Test
    default void shouldPropagateInterruptionWithoutStarting()
            throws InterruptedException {

        WorkloadSpec spec = newSpec();

        Thread.currentThread().interrupt();

        try {
            assertThrows(
                    InterruptedException.class,
                    () -> runtime().start(spec, TIMEOUT)
            );
        } finally {
            // Never leak the interrupt flag into other tests.
            Thread.interrupted();
        }

        assertEquals(
                WorkloadState.ABSENT,
                observed(runtime().inspect(
                        spec.identity(),
                        TIMEOUT
                )).state()
        );
    }

    // ========================================================
    // E. Listing
    // ========================================================

    @Test
    default void shouldListOnlyWorkloadsOfTheNode()
            throws InterruptedException {

        WorkloadSpec spec = newSpec();
        UUID nodeId = spec.identity().nodeId();

        WorkloadObservation started =
                observed(runtime().start(spec, TIMEOUT));

        WorkloadListing.Listed listed = assertInstanceOf(
                WorkloadListing.Listed.class,
                runtime().list(nodeId, TIMEOUT)
        );

        assertTrue(listed.observations().contains(started));
        assertTrue(listed.observations()
                .stream()
                .allMatch(observation -> observation.identity()
                        .nodeId()
                        .equals(nodeId)));
        assertEquals(
                new WorkloadListing.Listed(List.of()),
                runtime().list(UUID.randomUUID(), TIMEOUT)
        );
    }

    // ========================================================
    // F. Assertions
    // ========================================================

    static WorkloadObservation observed(
            WorkloadOutcome outcome
    ) {
        return assertInstanceOf(
                WorkloadOutcome.Succeeded.class,
                outcome
        ).observation();
    }

    static void assertFailed(
            WorkloadFailureReason expected,
            WorkloadOutcome outcome
    ) {
        assertEquals(
                new WorkloadOutcome.Failed(expected),
                outcome
        );
    }
}
