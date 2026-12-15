package com.cloudforge.agent.command;

/**
 * Classifies failures encountered while submitting
 * command execution results to the Control Plane.
 *
 * Submission uncertainty indicates whether the current
 * result submission may have been accepted despite
 * the observed failure.
 *
 * This classification does not establish the outcome
 * of any earlier result submission.
 *
 * It does not authorize command reexecution. Only
 * isTemporary() permits a resubmission of the same result.
 */
public enum CommandResultFailureReason {

    // ========================================================
    // A. Definitive rejection of the current submission
    // ========================================================

    REQUEST_PREPARATION_FAILED(false),

    REQUEST_REJECTED(false),

    AUTHENTICATION_FAILED(false),

    ACCESS_DENIED(false),

    RESULT_CONFLICT(false),

    REQUEST_TOO_LARGE(false),

    UNSUPPORTED_MEDIA_TYPE(false),

    // ========================================================
    // B. Uncertain submission outcomes
    // ========================================================

    TRANSPORT_FAILURE(true),

    REQUEST_TIMEOUT(true),

    RATE_LIMITED(true),

    SERVER_ERROR(true),

    UNEXPECTED_HTTP_STATUS(true),

    INVALID_CONTENT_TYPE(true),

    INVALID_RESPONSE(true),

    ACKNOWLEDGEMENT_MISMATCH(true);

    // ========================================================
    // C. Failure classification metadata
    // ========================================================

    private final boolean submissionOutcomeUncertain;

    CommandResultFailureReason(
            boolean submissionOutcomeUncertain
    ) {
        this.submissionOutcomeUncertain =
                submissionOutcomeUncertain;
    }

    /**
     * Returns whether the current result submission
     * may have been accepted despite the observed
     * failure.
     *
     * A false result does not establish that an earlier
     * submission of the same execution result failed.
     *
     * A true result does not establish that the result
     * was accepted or that retrying is safe.
     */
    public boolean isSubmissionOutcomeUncertain() {
        return submissionOutcomeUncertain;
    }

    /**
     * Returns whether the same result may be submitted again.
     *
     * The Control Plane answers a result that it already stored
     * with the original acknowledgement.
     */
    public boolean isTemporary() {

        return switch (this) {

            case TRANSPORT_FAILURE,
                 REQUEST_TIMEOUT,
                 RATE_LIMITED,
                 SERVER_ERROR -> true;

            default -> false;
        };
    }
}