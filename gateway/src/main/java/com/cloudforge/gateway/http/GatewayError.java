package com.cloudforge.gateway.http;

/**
 * Errors the gateway answers itself. Messages are fixed texts, so
 * that no client input and no backend detail reaches a response.
 */
public enum GatewayError {

    INVALID_REQUEST(400, "The request target is not accepted"),
    AUTHENTICATION_FAILED(401, "Monitoring authentication failed"),
    ROUTE_NOT_FOUND(404, "No route matches the request"),
    METHOD_NOT_ALLOWED(405, "The request method is not supported"),
    PAYLOAD_TOO_LARGE(413, "The request body is too large"),
    RATE_LIMITED(429, "The request rate limit was exceeded"),
    INTERNAL_ERROR(500, "The gateway could not handle the request"),
    BAD_GATEWAY(502, "The backend did not return a valid response"),
    NO_HEALTHY_BACKEND(503, "No healthy backend is available for the route"),
    GATEWAY_BUSY(503, "The gateway is handling too many requests"),
    GATEWAY_TIMEOUT(504, "The backend did not respond in time");

    private final int status;
    private final String message;

    GatewayError(int status, String message) {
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
