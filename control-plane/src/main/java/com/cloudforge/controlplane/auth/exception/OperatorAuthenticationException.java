package com.cloudforge.controlplane.auth.exception;

/**
 * An operator request without the valid operator token.
 */
public final class OperatorAuthenticationException
        extends RuntimeException {

    public OperatorAuthenticationException() {
        super("Operator authentication failed");
    }
}
