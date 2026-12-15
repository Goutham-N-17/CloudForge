package com.cloudforge.agent.command;

/**
 * Classifies failures observed while acquiring
 * a command execution assignment.
 *
 * Allocation uncertainty indicates whether the
 * Control Plane might have committed an allocation
 * despite the Agent observing a failure.
 *
 * Only isTemporary() permits another claim request.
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

    /**
     * Returns whether a later claim can succeed without a
     * change to the Agent.
     *
     * A conflict means that the node is not eligible at the
     * moment, for example after a late heartbeat. A lost
     * allocation is recovered when its lease expires.
     */
    public boolean isTemporary() {

        return switch (this) {

            case TRANSPORT_FAILURE,
                 REQUEST_TIMEOUT,
                 RATE_LIMITED,
                 SERVER_ERROR,
                 CLAIM_CONFLICT -> true;

            default -> false;
        };
    }
}