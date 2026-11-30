
package com.cloudforge.controlplane.auth.dto;

import com.cloudforge.controlplane.security.SecretHasher;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Result of a successful node credential issuance
 * or rotation operation.
 *
 * The raw credential must only be delivered to the
 * authorized recipient after the surrounding
 * transaction successfully commits.
 */
public record IssuedNodeCredential(

        UUID credentialId,

        UUID nodeId,

        String rawCredential,

        Instant createdAt

) {

    private static final SecretHasher FORMAT_VALIDATOR =
            new SecretHasher();


    /**
     * Validates the credential issuance result.
     */
    public IssuedNodeCredential {

        Objects.requireNonNull(
                credentialId,
                "Credential ID is required"
        );

        Objects.requireNonNull(
                nodeId,
                "Node ID is required"
        );

        Objects.requireNonNull(
                rawCredential,
                "Raw credential is required"
        );

        Objects.requireNonNull(
                createdAt,
                "Creation timestamp is required"
        );

        if (!FORMAT_VALIDATOR.isValidSecretFormat(
                rawCredential
        )) {

            throw new IllegalArgumentException(
                    "Invalid credential format"
            );
        }
    }


    /**
     * Prevents accidental credential disclosure
     * through ordinary string representations.
     */
    @Override
    public String toString() {

        return "IssuedNodeCredential["

                + "credentialId=" + credentialId

                + ", nodeId=" + nodeId

                + ", rawCredential=[REDACTED]"

                + ", createdAt=" + createdAt

                + "]";
    }
}
