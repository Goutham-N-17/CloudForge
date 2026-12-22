package com.cloudforge.controlplane.provisioning.server;

import java.util.Objects;

/**
 * A failed operation on the managed server.
 *
 * The message contains no text of the server, because that can
 * quote statements. The SQL state is enough to find the cause.
 */
public final class ManagedServerException
        extends RuntimeException {

    public enum Reason {

        /** No connection, or it was lost. */
        SERVER_UNAVAILABLE(true),

        /** The server refused a statement. */
        SERVER_ERROR(true),

        /** Another process works on the same database. */
        OPERATION_BUSY(true),

        /** The settings name the server of the platform database. */
        PLATFORM_SERVER(true),

        /** The provisioning role is a superuser. */
        ROLE_NOT_RESTRICTED(true),

        /**
         * An object with the generated name exists that was not
         * created for this managed database. It is never changed.
         */
        UNEXPECTED_OBJECT(false),

        /**
         * The role or the database of a ready managed database no
         * longer exists on the server.
         */
        OBJECT_MISSING(false);

        private final boolean retryable;

        Reason(boolean retryable) {
            this.retryable = retryable;
        }

        /** Whether another attempt can succeed without a change. */
        public boolean isRetryable() {
            return retryable;
        }
    }

    private final Reason reason;

    public ManagedServerException(Reason reason) {
        this(reason, null);
    }

    public ManagedServerException(Reason reason, String sqlState) {
        super(Objects.requireNonNull(reason, "reason")
                + (sqlState == null ? "" : ", SQL state " + sqlState));
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
