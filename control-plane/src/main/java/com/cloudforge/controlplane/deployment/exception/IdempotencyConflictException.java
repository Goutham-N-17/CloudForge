package com.cloudforge.controlplane.deployment.exception;

/**
 * An idempotency key was already used for a different request.
 */
public final class IdempotencyConflictException
        extends RuntimeException {

    public IdempotencyConflictException() {
        super("Idempotency key belongs to a different request");
    }
}
