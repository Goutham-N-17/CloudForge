package com.cloudforge.broker.topic;

import java.util.Objects;

/**
 * A topic request that the registry refuses. The message is a fixed
 * text without the request values.
 */
public final class TopicException extends Exception {

    /** Why the registry refused the request. */
    public enum Reason {

        /** The partition count is outside the configured range. */
        INVALID_PARTITION_COUNT("The partition count is outside the allowed range"),

        /** The owner is not a configured client. */
        UNKNOWN_OWNER("The owner is not a configured client"),

        /** A topic of the same name exists with other settings. */
        TOPIC_EXISTS("A topic with this name exists with different settings"),

        /** The topic or partition quota of the broker is reached. */
        QUOTA_EXCEEDED("The topic or partition quota of the broker is reached"),

        /** The topic does not exist or is not visible to the caller. */
        TOPIC_NOT_FOUND("The topic does not exist"),

        /** The partition is not a whole number written without signs or leading zeros. */
        INVALID_PARTITION("The partition must be a whole number"),

        /** The partition does not exist in the topic. */
        PARTITION_NOT_FOUND("The partition does not exist"),

        /** The topic could not be stored; the topic was not created. */
        STORAGE_FAILED("The topic could not be stored"),

        /** An earlier metadata write failed; topics cannot be created until restart. */
        CREATION_DISABLED("Topics cannot be created until the broker restarts");

        private final String message;

        Reason(String message) {
            this.message = message;
        }

        public String message() {
            return message;
        }
    }

    private final Reason reason;

    public TopicException(Reason reason) {
        super(Objects.requireNonNull(reason, "Reason is required").message());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
