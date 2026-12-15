package com.cloudforge.controlplane.deployment.exception;

/**
 * A deployment request with an unacceptable specification.
 *
 * The message is returned to the operator and must not repeat
 * any requested value.
 */
public final class InvalidDeploymentException
        extends RuntimeException {

    public InvalidDeploymentException(String message) {
        super(message);
    }
}
