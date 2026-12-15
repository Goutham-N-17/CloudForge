package com.cloudforge.agent.workload.report;

/**
 * Why a workload status report was not acknowledged.
 *
 * A report is never repeated. The next one carries a new
 * sequence and a new reading of the runtime.
 */
public enum WorkloadReportFailureReason {

    REQUEST_PREPARATION_FAILED(false),

    TRANSPORT_FAILURE(true),

    REQUEST_TIMEOUT(true),

    AUTHENTICATION_FAILED(false),

    ACCESS_DENIED(false),

    /** Stale sequence or other registration epoch. */
    REPORT_CONFLICT(true),

    REQUEST_REJECTED(false),

    RATE_LIMITED(true),

    SERVER_ERROR(true),

    UNEXPECTED_HTTP_STATUS(false),

    INVALID_CONTENT_TYPE(false),

    INVALID_RESPONSE(false),

    RESPONSE_IDENTITY_MISMATCH(false);

    private final boolean temporary;

    WorkloadReportFailureReason(boolean temporary) {
        this.temporary = temporary;
    }

    public boolean isTemporary() {
        return temporary;
    }
}
