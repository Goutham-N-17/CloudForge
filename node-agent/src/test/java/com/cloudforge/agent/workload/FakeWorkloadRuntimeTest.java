package com.cloudforge.agent.workload;

import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Runs the runtime contract against the in-memory fake and
 * verifies the fault injection that other tests rely on.
 */
class FakeWorkloadRuntimeTest implements WorkloadRuntimeContract {

    private final FakeWorkloadRuntime runtime =
            new FakeWorkloadRuntime();

    @Override
    public WorkloadRuntime runtime() {
        return runtime;
    }

    @Override
    public WorkloadSpec newSpec() {
        return new WorkloadSpec(
                new WorkloadIdentity(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        1
                ),
                new ImageReference("nginx:alpine"),
                new ResourceLimits(250, 64),
                List.of(new PortMapping(18_080, 80))
        );
    }

    // ========================================================
    // A. Failure propagation
    // ========================================================

    @ParameterizedTest
    @EnumSource(WorkloadFailureReason.class)
    void shouldPropagateDefinitiveFailureWithoutSideEffects(
            WorkloadFailureReason reason
    ) throws InterruptedException {

        WorkloadSpec spec = newSpec();

        runtime.failNext(reason);

        WorkloadRuntimeContract.assertFailed(
                reason,
                runtime.start(spec, TIMEOUT)
        );

        assertEquals(0, runtime.createdContainers());

        assertEquals(
                WorkloadState.ABSENT,
                WorkloadRuntimeContract.observed(
                        runtime.inspect(spec.identity(), TIMEOUT)
                ).state()
        );
    }

    @ParameterizedTest
    @EnumSource(WorkloadUncertaintyReason.class)
    void shouldResolveUncertainStartByInspection(
            WorkloadUncertaintyReason reason
    ) throws InterruptedException {

        WorkloadSpec spec = newSpec();

        runtime.loseNextResponse(reason);

        assertEquals(
                new WorkloadOutcome.Uncertain(reason),
                runtime.start(spec, TIMEOUT)
        );

        // The container exists although the caller was not told.
        WorkloadObservation inspected =
                WorkloadRuntimeContract.observed(
                        runtime.inspect(spec.identity(), TIMEOUT)
                );

        assertEquals(WorkloadState.RUNNING, inspected.state());

        assertEquals(
                inspected,
                WorkloadRuntimeContract.observed(
                        runtime.start(spec, TIMEOUT)
                )
        );

        assertEquals(1, runtime.createdContainers());
    }

    // ========================================================
    // B. Concurrency
    // ========================================================

    @Test
    @Timeout(10)
    void shouldCreateOneContainerForConcurrentStarts()
            throws Exception {

        int callers = 16;
        WorkloadSpec spec = newSpec();
        CountDownLatch startSignal = new CountDownLatch(1);
        Set<WorkloadOutcome> outcomes = new HashSet<>();

        try (ExecutorService executor =
                Executors.newFixedThreadPool(callers)) {

            List<Future<WorkloadOutcome>> futures =
                    new ArrayList<>();

            for (int index = 0; index < callers; index++) {
                futures.add(executor.submit(() -> {
                    startSignal.await();
                    return runtime.start(spec, TIMEOUT);
                }));
            }

            startSignal.countDown();

            for (Future<WorkloadOutcome> future : futures) {
                outcomes.add(future.get());
            }
        }

        assertEquals(1, outcomes.size());
        assertEquals(1, runtime.createdContainers());
    }
}
