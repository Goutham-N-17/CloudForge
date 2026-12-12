package com.cloudforge.agent.command;

/**
 * Classifies failures observed while acquiring
 * a command execution assignment.
 *
 * Allocation uncertainty indicates whether the
 * Control Plane might have committed an allocation
 * despite the Agent observing a failure.
 *
 * This classification does not authorize automatic
 * request retries.
 */
public enum CommandClaimFailureReason {

    REQUEST_PREPARATION_FAILED(false),

    TRANSPORT_FAILURE(true),

    REQUEST_TIMEOUT(true),

    REQUEST_REJECTED(false),

    AUTHENTICATION_FAILED(false),

    ACCESS_DENIED(false),

    CLAIM_CONFLICT(false),

    RATE_LIMITED(true),

    SERVER_ERROR(true),

    UNEXPECTED_HTTP_STATUS(true),

    INVALID_CONTENT_TYPE(true),

    INVALID_RESPONSE(true),

    RESPONSE_IDENTITY_MISMATCH(true);

    private final boolean allocationOutcomeUncertain;

    CommandClaimFailureReason(
            boolean allocationOutcomeUncertain
    ) {

        this.allocationOutcomeUncertain =
                allocationOutcomeUncertain;
    }

    /**
     * Indicates whether an allocation might have
     * been committed without the Agent receiving
     * a usable execution assignment.
     */
    public boolean isAllocationOutcomeUncertain() {

        return allocationOutcomeUncertain;
    }
}