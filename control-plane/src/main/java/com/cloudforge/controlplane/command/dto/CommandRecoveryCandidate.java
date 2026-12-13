package com.cloudforge.controlplane.command.dto;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable recovery candidate and pagination cursor.
 *
 * Candidates are ordered by deadline and UUID.
 */
public record CommandRecoveryCandidate(
        UUID id,
        Instant deadline
) {

    public CommandRecoveryCandidate {

        Objects.requireNonNull(
                id,
                "Recovery candidate ID is required"
        );

        deadline = Objects.requireNonNull(
                deadline,
                "Recovery deadline is required"
        ).truncatedTo(ChronoUnit.MICROS);
    }
}