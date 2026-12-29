package com.cloudforge.controlplane.exception;

import java.io.Serial;

/**
 * A query parameter of a read endpoint is outside its rule.
 *
 * <p>The message names the rule, never the value, and is
 * returned as 400 VALIDATION_FAILED.</p>
 */
public final class InvalidQueryException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public InvalidQueryException(String rule) {
        super(rule);
    }
}
