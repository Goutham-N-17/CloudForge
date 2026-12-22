package com.cloudforge.controlplane.provisioning.exception;

/**
 * A provisioning request with an unacceptable value.
 *
 * The message is returned to the caller and must not repeat any
 * requested value.
 */
public final class InvalidProvisioningRequestException
        extends RuntimeException {

    public InvalidProvisioningRequestException(String message) {
        super(message);
    }
}
