package com.cloudforge.agent.workload.report;

import com.cloudforge.agent.workload.WorkloadIdentity;
import com.cloudforge.agent.workload.WorkloadListing;
import com.cloudforge.agent.workload.WorkloadOutcome;
import com.cloudforge.agent.workload.WorkloadRuntime;
import com.cloudforge.agent.workload.WorkloadSpec;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

/**
 * Requests a status report after every operation that may
 * have changed a container, whatever its outcome.
 */
public final class ReportingWorkloadRuntime implements WorkloadRuntime {

    private final WorkloadRuntime delegate;

    private final Runnable reportRequest;

    /**
     * @param reportRequest asks for a report soon; must not block
     */
    public ReportingWorkloadRuntime(
            WorkloadRuntime delegate,
            Runnable reportRequest
    ) {
        this.delegate = Objects.requireNonNull(delegate);
        this.reportRequest = Objects.requireNonNull(reportRequest);
    }

    @Override
    public WorkloadOutcome start(WorkloadSpec spec, Duration timeout)
            throws InterruptedException {
        try {
            return delegate.start(spec, timeout);
        } finally {
            reportRequest.run();
        }
    }

    @Override
    public WorkloadOutcome stop(WorkloadIdentity identity, Duration timeout)
            throws InterruptedException {
        try {
            return delegate.stop(identity, timeout);
        } finally {
            reportRequest.run();
        }
    }

    @Override
    public WorkloadOutcome restart(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException {
        try {
            return delegate.restart(identity, timeout);
        } finally {
            reportRequest.run();
        }
    }

    @Override
    public WorkloadOutcome inspect(
            WorkloadIdentity identity,
            Duration timeout
    ) throws InterruptedException {
        return delegate.inspect(identity, timeout);
    }

    @Override
    public WorkloadListing list(UUID nodeId, Duration timeout)
            throws InterruptedException {
        return delegate.list(nodeId, timeout);
    }
}
