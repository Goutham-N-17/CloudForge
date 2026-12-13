package com.cloudforge.controlplane.command.dto;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable ownership information for an execution
 * attempt discovered during command recovery.
 *
 * Ownership information obtained before acquiring
 * database locks is advisory and must be revalidated
 * inside the recovery transaction.
 */
public record CommandRecoveryOwnership(

        UUID nodeId,

        UUID commandId,

        UUID attemptId

) {

    public CommandRecoveryOwnership {

        Objects.requireNonNull(
                nodeId,
                "Recovery node ID is required"
        );

        Objects.requireNonNull(
                commandId,
                "Recovery command ID is required"
        );

        Objects.requireNonNull(
                attemptId,
                "Recovery attempt ID is required"
        );
    }
}