package com.cloudforge.controlplane.auth.exception;

/**
 * A gateway request without the valid gateway token.
 */
public final class GatewayAuthenticationException
        extends RuntimeException {

    public GatewayAuthenticationException() {
        super("Gateway authentication failed");
    }
}
