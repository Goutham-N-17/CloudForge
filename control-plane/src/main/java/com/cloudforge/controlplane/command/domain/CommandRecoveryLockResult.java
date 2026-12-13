package com.cloudforge.controlplane.command.domain;

import java.util.Objects;
import java.util.Optional;

/**
 * Represents the result of acquiring and validating
 * the entities required for lease recovery.
 */
public record CommandRecoveryLockResult(

        Status status,

        CommandRecoveryContext context

) {

    public enum Status {

        READY,

        NOT_FOUND,

        UNCHANGED
    }

    public CommandRecoveryLockResult {

        Objects.requireNonNull(
                status,
                "Recovery lock status is required"
        );

        if (status == Status.READY && context == null) {

            throw new IllegalArgumentException(
                    "Ready recovery requires a context"
            );
        }

        if (status != Status.READY && context != null) {

            throw new IllegalArgumentException(
                    "Inactive recovery must not contain a context"
            );
        }
    }

    public static CommandRecoveryLockResult ready(
            CommandRecoveryContext context
    ) {

        return new CommandRecoveryLockResult(
                Status.READY,
                context
        );
    }

    public static CommandRecoveryLockResult notFound() {

        return new CommandRecoveryLockResult(
                Status.NOT_FOUND,
                null
        );
    }

    public static CommandRecoveryLockResult unchanged() {

        return new CommandRecoveryLockResult(
                Status.UNCHANGED,
                null
        );
    }

    public boolean isReady() {

        return status == Status.READY;
    }

    public Optional<CommandRecoveryContext> optionalContext() {

        return Optional.ofNullable(context);
    }

    public CommandRecoveryContext requireContext() {

        if (!isReady()) {

            throw new IllegalStateException(
                    "Recovery context is unavailable"
            );
        }

        return context;
    }
}