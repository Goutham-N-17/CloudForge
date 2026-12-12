package com.cloudforge.controlplane.command.validation;

import java.io.Serial;

/**
 * Indicates that submitted command execution result
 * content violates the supported result contract.
 *
 * This exception represents invalid client-submitted
 * content rather than an unexpected application failure.
 */
public final class CommandResultValidationException
        extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    public CommandResultValidationException(
            String message
    ) {

        super(message, null);
    }
}