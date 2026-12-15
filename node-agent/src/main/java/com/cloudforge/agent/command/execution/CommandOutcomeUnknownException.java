package com.cloudforge.agent.command.execution;

/**
 * A command that may or may not have taken effect.
 *
 * No result is reported, because both success and failure could
 * be wrong. The lease expires and the Control Plane decides
 * whether the command is repeated.
 */
public final class CommandOutcomeUnknownException
        extends RuntimeException {

    /**
     * @param reason stable name without runtime output
     */
    public CommandOutcomeUnknownException(String reason) {
        super(reason);
    }
}
