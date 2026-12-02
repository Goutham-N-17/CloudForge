
package com.cloudforge.controlplane.node.exception;

import java.io.Serial;
import java.util.Objects;


public final class NodeLifecycleException
        extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;


    public enum Reason {

        INVALID_TRANSITION(
                "Node lifecycle transition is not permitted"
        ),

        INVALID_TIMESTAMP(
                "Node lifecycle timestamp is invalid"
        ),

        HEARTBEAT_REQUIRED(
                "An accepted heartbeat is required"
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


    public NodeLifecycleException(Reason reason) {

        super(
                Objects.requireNonNull(
                        reason,
                        "Lifecycle exception reason is required"
                ).getSafeMessage()
        );

        this.reason = reason;
    }


    public Reason getReason() {

        return reason;
    }


    public String getSafeMessage() {

        return reason.getSafeMessage();
    }
}
