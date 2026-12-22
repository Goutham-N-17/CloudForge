package com.cloudforge.controlplane.auth.exception;

/**
 * A metrics request without the valid monitoring token.
 */
public final class MonitoringAuthenticationException
        extends RuntimeException {

    public MonitoringAuthenticationException() {
        super("Monitoring authentication failed");
    }
}
