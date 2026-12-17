package com.cloudforge.broker.log;

import java.util.Objects;

/** An append or read that a partition log refuses; nothing was appended. */
public final class LogException extends Exception {

    /** Why the log refused the request. */
    public enum Reason {

        /** The batch is empty, has too many records or an invalid record. */
        INVALID_BATCH("The record batch is not valid"),

        /** A record or the batch exceeds the size limits. */
        TOO_LARGE("The request or a record is too large"),

        /** The partition or the storage device has no room for the batch. */
        STORAGE_FULL("The storage limit of the broker is reached"),

        /** The partition is fenced after a failed write or quarantined after damage. */
        UNAVAILABLE("The partition is not available");

        private final String message;

        Reason(String message) {
            this.message = message;
        }

        public String message() {
            return message;
        }
    }

    private final Reason reason;

    public LogException(Reason reason) {
        super(Objects.requireNonNull(reason, "Reason is required").message());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
