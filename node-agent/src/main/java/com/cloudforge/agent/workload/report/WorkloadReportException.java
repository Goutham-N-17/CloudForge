package com.cloudforge.agent.workload.report;

import java.io.IOException;
import java.io.Serial;
import java.util.Objects;

/**
 * Failure to deliver a workload status report.
 */
public final class WorkloadReportException extends IOException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final WorkloadReportFailureReason reason;

    public WorkloadReportException(WorkloadReportFailureReason reason) {
        super("Workload report failed: "
                + Objects.requireNonNull(reason).name());
        this.reason = reason;
    }

    public WorkloadReportFailureReason reason() {
        return reason;
    }

    public boolean isTemporary() {
        return reason.isTemporary();
    }
}
