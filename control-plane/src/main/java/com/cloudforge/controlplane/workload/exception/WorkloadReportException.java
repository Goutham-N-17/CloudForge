package com.cloudforge.controlplane.workload.exception;

import java.io.Serial;
import java.util.Objects;

/**
 * Rejection of a complete workload status report.
 */
public final class WorkloadReportException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public enum Reason {

        INVALID_REQUEST,

        REGISTRATION_EPOCH_MISMATCH,

        /** Sequence not above the last accepted report. */
        STALE_REPORT,

        /** Node is disabled or removed. */
        NODE_NOT_ELIGIBLE
    }

    private final Reason reason;

    public WorkloadReportException(Reason reason) {
        super("Workload report rejected: "
                + Objects.requireNonNull(reason, "reason"));
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
