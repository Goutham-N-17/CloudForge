package com.cloudforge.controlplane.command.security;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Temporary in-memory representation of an execution
 * lease token and its corresponding SHA-256 hash.
 *
 * This object must never be persisted directly,
 * serialized as an HTTP response or logged with
 * its sensitive field values.
 */
public final class CommandLeaseToken {

    // ========================================================
    // A. Token format
    // ========================================================

    private static final Pattern RAW_TOKEN_PATTERN =
            Pattern.compile(
                    "[A-Za-z0-9_-]{"
                            + SecretGenerator.SECRET_LENGTH
                            + "}"
            );

    private static final Pattern TOKEN_HASH_PATTERN =
            Pattern.compile(
                    "[a-f0-9]{"
                            + CommandLimits.LEASE_TOKEN_HASH_LENGTH
                            + "}"
            );

    // ========================================================
    // B. Immutable state
    // ========================================================

    private final String rawToken;

    private final String tokenHash;

    // ========================================================
    // C. Restricted construction
    // ========================================================

    CommandLeaseToken(
            String rawToken,
            SecretHasher secretHasher
    ) {

        Objects.requireNonNull(
                secretHasher,
                "Secret hasher is required"
        );

        if (rawToken == null
                || !RAW_TOKEN_PATTERN
                        .matcher(rawToken)
                        .matches()
                || !secretHasher.isValidSecretFormat(rawToken)) {

            throw new IllegalArgumentException(
                    "Invalid execution lease token format"
            );
        }

        String calculatedHash =
                secretHasher.hash(rawToken);

        if (calculatedHash == null
                || !TOKEN_HASH_PATTERN
                        .matcher(calculatedHash)
                        .matches()) {

            throw new IllegalStateException(
                    "Invalid generated execution lease token hash"
            );
        }

        this.rawToken = rawToken;

        this.tokenHash = calculatedHash;
    }

    // ========================================================
    // D. Explicit sensitive value access
    // ========================================================

    /**
     * Returns the raw token for authenticated delivery
     * to the assigned Node Agent.
     */
    public String rawToken() {

        return rawToken;
    }

    /**
     * Returns the hash used for durable attempt
     * persistence and subsequent token verification.
     */
    public String tokenHash() {

        return tokenHash;
    }

    // ========================================================
    // E. Secure diagnostic representation
    // ========================================================

    @Override
    public String toString() {

        return "CommandLeaseToken["

                + "rawToken=[REDACTED]"

                + ", tokenHash=[REDACTED]"

                + "]";
    }
}