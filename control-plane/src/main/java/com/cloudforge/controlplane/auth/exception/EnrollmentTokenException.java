
package com.cloudforge.controlplane.auth.exception;

import java.io.Serial;
import java.util.Objects;

/**
 * Represents a rejected enrollment token operation.
 *
 * Internal failure reasons allow business services
 * to distinguish between enrollment lifecycle failures.
 *
 * Public-facing messages must not expose raw tokens,
 * token hashes or sensitive database information.
 */
public final class EnrollmentTokenException
        extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;


    /**
     * Internal enrollment operation failure reasons.
     */
    public enum Reason {

        INVALID_TOKEN(
                "Enrollment token is invalid or unavailable"
        ),

        TOKEN_EXPIRED(
                "Enrollment token is invalid or unavailable"
        ),

        TOKEN_CONSUMED(
                "Enrollment token is invalid or unavailable"
        ),

        TOKEN_REVOKED(
                "Enrollment token is invalid or unavailable"
        ),

        INVALID_LIFETIME(
                "Enrollment token lifetime is outside the allowed range"
        ),

        INVALID_DESCRIPTION(
                "Enrollment token description is invalid"
        ),

        REVOCATION_NOT_ALLOWED(
                "Enrollment token cannot be revoked"
        ),

        TOKEN_NOT_FOUND(
                "Enrollment token was not found"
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


    /**
     * Creates an enrollment exception using a predefined
     * failure reason and its associated safe message.
     *
     * Arbitrary caller-supplied exception messages are
     * intentionally not supported.
     *
     * @param reason internal failure reason
     */
    public EnrollmentTokenException(Reason reason) {

        super(
                Objects.requireNonNull(
                        reason,
                        "Enrollment failure reason is required"
                ).getSafeMessage()
        );

        this.reason = reason;
    }


    /**
     * Returns the internal failure reason.
     *
     * This value must not be exposed directly through
     * unauthenticated enrollment API responses.
     */
    public Reason getReason() {

        return reason;
    }
}
