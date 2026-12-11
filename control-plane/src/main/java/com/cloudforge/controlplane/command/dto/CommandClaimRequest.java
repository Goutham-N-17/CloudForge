package com.cloudforge.controlplane.command.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Request submitted by a Node Agent when polling
 * for an eligible command.
 *
 * Node identity and credentials are supplied
 * separately through the authenticated HTTP boundary.
 */
public record CommandClaimRequest(

        @NotNull(
                message = "Registration epoch is required"
        )
        @Positive(
                message = "Registration epoch must be positive"
        )
        Long registrationEpoch

) {

    /**
     * Enforces invariants for direct Java callers
     * as well as HTTP request deserialization.
     */
    public CommandClaimRequest {

        if (registrationEpoch == null
                || registrationEpoch <= 0) {

            throw new IllegalArgumentException(
                    "Registration epoch must be positive"
            );
        }
    }
}