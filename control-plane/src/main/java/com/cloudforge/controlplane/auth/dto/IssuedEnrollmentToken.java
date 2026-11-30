
package com.cloudforge.controlplane.auth.dto;

import com.cloudforge.controlplane.security.SecretHasher;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Represents a newly issued CloudForge enrollment token.
 *
 * The raw token is intended only for the authorized
 * recipient of a successful issuance operation.
 *
 * Raw tokens must never be persisted directly or
 * included in ordinary application logs.
 *
 * Redacting toString() does not prevent exposure
 * through accessors, serialization or memory inspection.
 */
public record IssuedEnrollmentToken(

        UUID tokenId,

        String rawToken,

        Instant createdAt,

        Instant expiresAt

) {

    /**
     * Stateless format validator shared by DTO instances.
     *
     * This validator performs no database access and
     * does not establish whether a token is authorized.
     */
    private static final SecretHasher FORMAT_VALIDATOR =
            new SecretHasher();


    /**
     * Compact canonical constructor.
     *
     * Ensures that an issuance response cannot be
     * constructed with invalid mandatory values.
     */
    public IssuedEnrollmentToken {

        Objects.requireNonNull(
                tokenId,
                "Token ID is required"
        );

        Objects.requireNonNull(
                rawToken,
                "Enrollment token is required"
        );

        Objects.requireNonNull(
                createdAt,
                "Creation time is required"
        );

        Objects.requireNonNull(
                expiresAt,
                "Expiration time is required"
        );

        if (!FORMAT_VALIDATOR.isValidSecretFormat(rawToken)) {

            throw new IllegalArgumentException(
                    "Invalid enrollment token format"
            );
        }

        if (!expiresAt.isAfter(createdAt)) {

            throw new IllegalArgumentException(
                    "Expiration must be after creation"
            );
        }
    }


    /**
     * Returns a diagnostic representation that excludes
     * the raw enrollment token.
     */
    @Override
    public String toString() {

        return "IssuedEnrollmentToken["

                + "tokenId=" + tokenId

                + ", rawToken=[REDACTED]"

                + ", createdAt=" + createdAt

                + ", expiresAt=" + expiresAt

                + "]";
    }
}
