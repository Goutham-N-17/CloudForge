package com.cloudforge.controlplane.command.domain;

import java.io.Serial;
import java.util.Objects;

/**
 * Indicates that a command result submission was rejected
 * by the Control Plane's domain validation policy.
 *
 * <p>The exception preserves a structured rejection reason
 * without retaining raw credentials, lease tokens, request
 * bodies or other sensitive execution information.</p>
 *
 * <p>As an unchecked exception, it triggers Spring's default
 * transaction rollback behavior when propagated from a
 * transactional service.</p>
 *
 * <p>The rejection reason is intended for internal handling.
 * External HTTP responses must use an appropriate sanitized
 * error mapping.</p>
 *
 * <p>Rejection does not authorize automatic command
 * re-execution.</p>
 */
public final class CommandResultRejectedException
        extends RuntimeException {

    // ========================================================
    // A. Serialization metadata
    // ========================================================

    @Serial
    private static final long serialVersionUID = 1L;

    // ========================================================
    // B. Diagnostic contract
    // ========================================================

    private static final String MESSAGE_PREFIX =
            "Command result submission rejected: ";

    // ========================================================
    // C. Immutable rejection metadata
    // ========================================================

    private final CommandResultRejectionReason reason;

    // ========================================================
    // D. Constructor
    // ========================================================

    public CommandResultRejectedException(
            CommandResultRejectionReason reason
    ) {

        super(buildMessage(reason), null);

        this.reason = reason;
    }

    // ========================================================
    // E. Public accessors
    // ========================================================

    public CommandResultRejectionReason reason() {

        return reason;
    }

    // ========================================================
    // F. Sanitized message construction
    // ========================================================

    private static String buildMessage(
            CommandResultRejectionReason reason
    ) {

        Objects.requireNonNull(
                reason,
                "Command result rejection reason is required"
        );

        return MESSAGE_PREFIX + reason.name();
    }
}