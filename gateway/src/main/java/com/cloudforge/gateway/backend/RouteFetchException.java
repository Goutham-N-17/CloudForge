package com.cloudforge.gateway.backend;

/**
 * The routes could not be read from the Control Plane. The message
 * names the kind of failure, never a token or a response body.
 */
public final class RouteFetchException extends Exception {

    public RouteFetchException(String message) {
        super(message, null, false, false);
    }
}
