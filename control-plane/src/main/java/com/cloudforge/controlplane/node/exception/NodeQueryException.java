
package com.cloudforge.controlplane.node.exception;

import java.io.Serial;
import java.util.Objects;

public final class NodeQueryException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public enum Reason {

        INVALID_NODE_ID(
                "Node identifier is invalid"
        ),

        INVALID_PAGINATION(
                "Node pagination parameters are invalid"
        ),

        NODE_NOT_FOUND(
                "Node was not found"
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

    public NodeQueryException(Reason reason) {

        super(
                Objects.requireNonNull(reason)
                        .getSafeMessage()
        );

        this.reason = reason;
    }

    public Reason getReason() {

        return reason;
    }
}
