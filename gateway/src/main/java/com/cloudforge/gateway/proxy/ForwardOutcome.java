package com.cloudforge.gateway.proxy;

/**
 * How a forwarded request ended.
 */
public enum ForwardOutcome {

    /** The backend answer was passed to the client completely. */
    COMPLETED,

    /** The request was rejected before it reached the backend. */
    REQUEST_REJECTED,

    /** No connection to the backend could be opened. */
    BACKEND_UNAVAILABLE,

    /** The backend did not answer within the request timeout. */
    BACKEND_TIMEOUT,

    /** The backend answer was not a valid HTTP response. */
    BAD_RESPONSE,

    /** The exchange broke after the answer had started. */
    ABORTED
}
