package com.cloudforge.agent.heartbeat;

public enum HeartbeatFailureReason {

    REQUEST_PREPARATION_FAILED(false),

    TRANSPORT_FAILURE(true),

    REQUEST_TIMEOUT(true),

    AUTHENTICATION_FAILED(false),

    ACCESS_DENIED(false),

    HEARTBEAT_CONFLICT(false),

    REQUEST_REJECTED(false),

    RATE_LIMITED(true),

    SERVER_ERROR(true),

    UNEXPECTED_HTTP_STATUS(false),

    INVALID_CONTENT_TYPE(false),

    INVALID_RESPONSE(false),

    RESPONSE_IDENTITY_MISMATCH(false);

    private final boolean retryable;

    HeartbeatFailureReason(boolean retryable) {

        this.retryable = retryable;
    }

    public boolean isRetryable() {

        return retryable;
    }
}