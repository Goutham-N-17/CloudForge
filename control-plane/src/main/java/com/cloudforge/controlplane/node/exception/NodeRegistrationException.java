
package com.cloudforge.controlplane.node.exception;

import java.io.Serial;
import java.util.Objects;

public final class NodeRegistrationException
        extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;


    public enum Reason {

        INVALID_REQUEST(
                "Node registration request is invalid"
        ),

        NODE_NAME_CONFLICT(
                "A node with this name already exists"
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


    public NodeRegistrationException(Reason reason) {

        super(
                Objects.requireNonNull(
                        reason,
                        "Registration failure reason is required"
                ).getSafeMessage()
        );

        this.reason = reason;
    }


    public Reason getReason() {

        return reason;
    }
}
