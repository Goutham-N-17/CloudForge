
package com.cloudforge.controlplane.node.exception;

import java.io.Serial;
import java.util.Objects;

public final class NodeHeartbeatException
        extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public enum Reason {

        INVALID_REQUEST(
                "Node heartbeat request is invalid"
        ),

        REGISTRATION_EPOCH_MISMATCH(
                "Node registration epoch does not match"
        ),

        STALE_HEARTBEAT(
                "Heartbeat sequence is stale or duplicated"
        ),

        INVALID_RESOURCE_USAGE(
                "Heartbeat resource utilization is invalid"
        ),

        NODE_NOT_ELIGIBLE(
                "Node cannot accept heartbeats"
        ),

        INVALID_TIMESTAMP(
                "Heartbeat timestamp is invalid"
        );

        private final String safeMessage;

        Reason(String safeMessage) {

            this.safeMessage = safeMessage;
        }

        public String getSafeMessage() {

            return safeMessage;
        }
    }

    private final Reason reason;

    public NodeHeartbeatException(Reason reason) {

        super(
                Objects.requireNonNull(
                        reason,
                        "Heartbeat failure reason is required"
                ).getSafeMessage()
        );

        this.reason = reason;
    }

    public Reason getReason() {

        return reason;
    }
}
