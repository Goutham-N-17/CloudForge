package com.cloudforge.controlplane.command.exception;

import java.util.Objects;

/**
 * Represents business-rule failures encountered
 * during authenticated command claiming.
 *
 * Authentication and infrastructure failures
 * are handled by their existing exception types.
 */
public final class CommandClaimException
        extends RuntimeException {

    // ========================================================
    // A. Failure reasons
    // ========================================================

    public enum Reason {

        REGISTRATION_EPOCH_MISMATCH(
                "Node registration epoch does not match"
        ),

        NODE_NOT_ELIGIBLE(
                "Target node is not eligible to claim commands"
        ),

        NODE_HEARTBEAT_MISSING(
                "Target node has no accepted heartbeat"
        ),

        NODE_HEARTBEAT_STALE(
                "Target node heartbeat is stale"
        ),

        INVALID_SERVER_TIMESTAMP(
                "Server timestamp is inconsistent with node state"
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

    public CommandClaimException(Reason reason) {

        super(
                Objects.requireNonNull(
                        reason,
                        "Command claim failure reason is required"
                ).getMessage()
        );

        this.reason = reason;
    }

    // ========================================================
    // D. Reason accessor
    // ========================================================

    public Reason getReason() {

        return reason;
    }
}