package com.cloudforge.agent.command.execution;

import java.io.Serial;
import java.util.Objects;

/**
 * Indicates that a command assignment cannot safely
 * begin local execution.
 *
 * This exception represents a pre-execution rejection,
 * not a completed command execution failure.
 *
 * It does not establish that the Control Plane has
 * cancelled, expired or otherwise transitioned the
 * associated command or execution attempt.
 *
 * Diagnostic information is limited to a stable,
 * explicitly defined rejection reason.
 */
public final class CommandExecutionIneligibilityException
        extends Exception {

    // ========================================================
    // A. Serialization compatibility
    // ========================================================

    @Serial
    private static final long serialVersionUID = 1L;

    // ========================================================
    // B. Execution rejection reason
    // ========================================================

    private final CommandExecutionIneligibilityReason reason;

    // ========================================================
    // C. Constructor
    // ========================================================

    public CommandExecutionIneligibilityException(
            CommandExecutionIneligibilityReason reason
    ) {

        super(buildMessage(reason), null);

        this.reason = reason;
    }

    // ========================================================
    // D. Rejection reason access
    // ========================================================

    /**
     * Returns the stable reason why execution
     * eligibility validation failed.
     */
    public CommandExecutionIneligibilityReason reason() {

        return reason;
    }

    // ========================================================
    // E. Sanitized diagnostic message
    // ========================================================

    private static String buildMessage(
            CommandExecutionIneligibilityReason reason
    ) {

        Objects.requireNonNull(

                reason,

                "Execution ineligibility reason is required"
        );

        return "Command execution rejected: "
                + reason.name();
    }
}