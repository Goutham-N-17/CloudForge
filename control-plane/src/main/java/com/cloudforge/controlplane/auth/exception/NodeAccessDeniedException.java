
package com.cloudforge.controlplane.auth.exception;

import java.io.Serial;
import java.util.Objects;

/**
 * Represents an authenticated Node Agent that is
 * not authorized to access the requested node.
 */
public final class NodeAccessDeniedException
        extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String SAFE_MESSAGE =
            "Node access denied";


    public enum Reason {

        NODE_MISMATCH,

        NODE_DISABLED,

        NODE_REMOVED
    }


    private final Reason reason;


    public NodeAccessDeniedException(Reason reason) {

        super(SAFE_MESSAGE);

        this.reason = Objects.requireNonNull(
                reason,
                "Access denial reason is required"
        );
    }


    public Reason getReason() {

        return reason;
    }
}
