package com.cloudforge.controlplane.command.exception;

import java.util.Objects;

/**
 * Represents a business-level rejection of
 * a command creation request.
 */
public final class CommandCreationException
        extends RuntimeException {

    // ========================================================
    // A. Failure classification
    // ========================================================

    public enum Reason {

        NODE_NOT_FOUND(
                "Target node does not exist"
        ),

        NODE_NOT_ELIGIBLE(
                "Target node is not eligible for commands"
        ),

        NODE_HEARTBEAT_MISSING(
                "Target node has no accepted heartbeat"
        ),

        NODE_HEARTBEAT_STALE(
                "Target node heartbeat is stale"
        ),

        INVALID_SERVER_TIMESTAMP(
                "Server timestamp is inconsistent with node state"
        ),

        IDEMPOTENCY_CONFLICT(
                "Idempotency key belongs to a different request"
        );

        private final String message;

        Reason(String message) {

            this.message = message;
        }

        public String getMessage() {

            return message;
        }
    }

    // ========================================================
    // B. Exception state
    // ========================================================

    private final Reason reason;

    // ========================================================
    // C. Constructor
    // ========================================================

    public CommandCreationException(Reason reason) {

        super(
                Objects.requireNonNull(
                        reason,
                        "Failure reason is required"
                ).getMessage()
        );

        this.reason = reason;
    }

    // ========================================================
    // D. Accessor
    // ========================================================

    public Reason getReason() {

        return reason;
    }
}