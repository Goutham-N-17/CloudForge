package com.cloudforge.broker.http;

/**
 * Errors of the broker API. The codes and their statuses are part of
 * the contract. Messages are fixed texts, so that no client input, no
 * path and no internal detail reaches a response.
 */
public enum BrokerError {

    INVALID_REQUEST(400, "The request is not valid"),
    OFFSET_OUT_OF_RANGE(400, "The offset is beyond the end of the partition log"),
    UNAUTHORIZED(401, "A valid bearer token is required"),
    FORBIDDEN(403, "The caller may not perform this action"),
    NOT_FOUND(404, "No broker resource matches the request"),
    TOPIC_NOT_FOUND(404, "The topic does not exist"),
    PARTITION_NOT_FOUND(404, "The partition does not exist"),
    METHOD_NOT_ALLOWED(405, "The request method is not supported"),
    TOPIC_EXISTS(409, "A topic with this name exists with different settings"),
    OFFSET_REGRESSION(409, "A committed offset cannot move backwards"),
    QUOTA_EXCEEDED(409, "The topic or partition quota of the broker is reached"),
    PAYLOAD_TOO_LARGE(413, "The request or a record is too large"),
    UNSUPPORTED_MEDIA_TYPE(415, "The request body must be application/json"),
    INTERNAL_ERROR(500, "The broker could not handle the request"),
    BROKER_BUSY(503, "The broker is handling too many requests"),
    PARTITION_UNAVAILABLE(503, "The partition is not available"),
    STORAGE_FULL(507, "The storage limit of the broker is reached");

    private final int status;
    private final String message;

    BrokerError(int status, String message) {
        this.status = status;
        this.message = message;
    }

    public int status() {
        return status;
    }

    public String message() {
        return message;
    }
}
