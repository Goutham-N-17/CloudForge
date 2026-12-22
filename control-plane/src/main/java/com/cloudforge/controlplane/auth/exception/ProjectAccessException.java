package com.cloudforge.controlplane.auth.exception;

import java.util.Objects;

/**
 * A request that a project token does not permit, or a rejected
 * change of project tokens.
 */
public final class ProjectAccessException
        extends RuntimeException {

    public enum Reason {

        /** No valid, active token was presented. */
        AUTHENTICATION_FAILED,

        /** The token belongs to a different project. */
        ACCESS_DENIED,

        INVALID_PROJECT_NAME,

        INVALID_TOKEN_LIFETIME,

        RESOURCE_NOT_FOUND,

        TOKEN_LIMIT_REACHED
    }

    private final Reason reason;

    public ProjectAccessException(Reason reason) {
        super("Project access rejected: "
                + Objects.requireNonNull(reason, "reason"));
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
