
package com.cloudforge.controlplane.auth.exception;

import java.io.Serial;
import java.util.Objects;

/**
 * Represents a failed Node Agent authentication attempt.
 *
 * All failure reasons share a generic external message
 * to avoid disclosing credential lifecycle information.
 */
public final class AuthenticationException
        extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String SAFE_MESSAGE =
            "Node authentication failed";


    public enum Reason {

        MISSING_CREDENTIAL,

        MALFORMED_CREDENTIAL,

        INVALID_CREDENTIAL
    }


    private final Reason reason;


    public AuthenticationException(Reason reason) {

        super(SAFE_MESSAGE);

        this.reason = Objects.requireNonNull(
                reason,
                "Authentication failure reason is required"
        );
    }


    public Reason getReason() {

        return reason;
    }
}
