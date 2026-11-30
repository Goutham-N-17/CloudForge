
package com.cloudforge.controlplane.auth.exception;

import java.io.Serial;
import java.util.Objects;

/**
 * Represents a rejected node credential lifecycle operation.
 *
 * Exception messages must not contain raw credentials,
 * credential hashes or sensitive database information.
 */
public final class CredentialConflictException
        extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;


    public enum Reason {

        NODE_NOT_FOUND(
                "Node was not found"
        ),

        NODE_NOT_ELIGIBLE(
                "Node is not eligible for credential issuance"
        ),

        ACTIVE_CREDENTIAL_EXISTS(
                "Node already has an active credential"
        ),

        ACTIVE_CREDENTIAL_NOT_FOUND(
                "Node has no active credential"
        ),

        INVALID_REVOCATION_REASON(
                "Credential revocation reason is invalid"
        ),

        INVALID_CREDENTIAL_TIMESTAMP(
                "Credential operation timestamp is invalid"
        );


        private final String safeMessage;


        Reason(String safeMessage) {

            this.safeMessage = safeMessage;
        }


        public String getSafeMessage() {

            return safeMessage;
        }
    }


    private final Reason reason;


    public CredentialConflictException(Reason reason) {

        super(
                Objects.requireNonNull(
                        reason,
                        "Credential failure reason is required"
                ).getSafeMessage()
        );

        this.reason = reason;
    }


    public Reason getReason() {

        return reason;
    }
}
