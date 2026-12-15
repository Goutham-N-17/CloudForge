package com.cloudforge.agent.workload.report;

import com.cloudforge.agent.workload.WorkloadFailureReason;
import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadListing;
import com.cloudforge.agent.workload.WorkloadOutcome;
import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.agent.workload.WorkloadSpec;
import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.ResourceLimits;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReportingWorkloadRuntimeTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private static final WorkloadIdentity IDENTITY =
            new WorkloadIdentity(UUID.randomUUID(), UUID.randomUUID(), 1);

    private static final WorkloadSpec SPEC = new WorkloadSpec(
            IDENTITY,
            new ImageReference("nginx:alpine"),
            new ResourceLimits(250, 64),
            List.of()
    );

    private static final WorkloadOutcome OUTCOME =
            new WorkloadOutcome.Failed(
                    WorkloadFailureReason.RUNTIME_UNAVAILABLE);

    private final Counter trigger = new Counter();

    @Test
    void shouldRequestReportAfterEveryChange() throws Exception {

        ReportingWorkloadRuntime runtime =
                new ReportingWorkloadRuntime(new Answering(), trigger::request);

        assertSame(OUTCOME, runtime.start(SPEC, TIMEOUT));
        assertEquals(1, trigger.requests);

        assertSame(OUTCOME, runtime.stop(IDENTITY, TIMEOUT));
        assertSame(OUTCOME, runtime.restart(IDENTITY, TIMEOUT));
        assertEquals(3, trigger.requests);
    }

    @Test
    void shouldNotRequestReportForReading() throws Exception {

        ReportingWorkloadRuntime runtime =
                new ReportingWorkloadRuntime(new Answering(), trigger::request);

        assertSame(OUTCOME, runtime.inspect(IDENTITY, TIMEOUT));
        assertEquals(
                new WorkloadListing.Listed(List.of()),
                runtime.list(IDENTITY.nodeId(), TIMEOUT)
        );
        assertEquals(0, trigger.requests);
    }

    /**
     * An interrupted change may still have changed the container.
     */
    @Test
    void shouldRequestReportWhenChangeIsInterrupted() {

        ReportingWorkloadRuntime runtime =
                new ReportingWorkloadRuntime(
                        new Interrupted(), trigger::request);

        assertThrows(
                InterruptedException.class,
                () -> runtime.start(SPEC, TIMEOUT)
        );
        assertThrows(
                InterruptedException.class,
                () -> runtime.stop(IDENTITY, TIMEOUT)
        );
        assertThrows(
                InterruptedException.class,
                () -> runtime.restart(IDENTITY, TIMEOUT)
        );
        assertEquals(3, trigger.requests);
    }

    private static final class Counter {

        private int requests;

        void request() {
            requests++;
        }
    }

    private static class Answering implements WorkloadRuntime {

        @Override
        public WorkloadOutcome start(WorkloadSpec spec, Duration timeout)
                throws InterruptedException {
            return OUTCOME;
        }

        @Override
        public WorkloadOutcome stop(
                WorkloadIdentity identity,
                Duration timeout
        ) throws InterruptedException {
            return OUTCOME;
        }

        @Override
        public WorkloadOutcome restart(
                WorkloadIdentity identity,
                Duration timeout
        ) throws InterruptedException {
            return OUTCOME;
        }

        @Override
        public WorkloadOutcome inspect(
                WorkloadIdentity identity,
                Duration timeout
        ) {
            return OUTCOME;
        }

        @Override
        public WorkloadListing list(UUID nodeId, Duration timeout) {
            return new WorkloadListing.Listed(List.of());
        }
    }

    private static final class Interrupted extends Answering {

        @Override
        public WorkloadOutcome start(WorkloadSpec spec, Duration timeout)
                throws InterruptedException {
            throw new InterruptedException();
        }

        @Override
        public WorkloadOutcome stop(
                WorkloadIdentity identity,
                Duration timeout
        ) throws InterruptedException {
            throw new InterruptedException();
        }

        @Override
        public WorkloadOutcome restart(
                WorkloadIdentity identity,
                Duration timeout
        ) throws InterruptedException {
            throw new InterruptedException();
        }
    }
}
