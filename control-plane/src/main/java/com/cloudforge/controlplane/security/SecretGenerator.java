
package com.cloudforge.controlplane.security;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Generates cryptographically secure opaque secrets
 * for CloudForge enrollment tokens and node credentials.
 *
 * Each secret contains 32 random bytes encoded using
 * URL-safe Base64 without padding.
 *
 * Raw secrets must never be written to application logs
 * or persisted directly in the database.
 *
 * This component does not perform hashing, persistence,
 * authentication or credential lifecycle management.
 */
@Component
public final class SecretGenerator {

    /**
     * Number of cryptographically random bytes
     * generated for every secret.
     */
    public static final int SECRET_BYTES = 32;

    /**
     * Length of the canonical unpadded Base64URL
     * representation of a 32-byte secret.
     */
    public static final int SECRET_LENGTH = 43;

    /**
     * URL-safe Base64 encoder without padding.
     *
     * Base64.Encoder instances are thread-safe.
     */
    private static final Base64.Encoder ENCODER =
            Base64.getUrlEncoder().withoutPadding();

    /**
     * Reusable cryptographically secure random
     * number generator.
     */
    private final SecureRandom secureRandom;

    /**
     * Initializes the security component.
     *
     * SecureRandom obtains its seed material through
     * the configured Java security provider.
     */
    public SecretGenerator() {

        this.secureRandom = new SecureRandom();
    }

    /**
     * Generates a new cryptographically secure secret.
     *
     * @return a 43-character canonical Base64URL secret
     */
    public String generateSecret() {

        byte[] randomBytes = new byte[SECRET_BYTES];

        try {

            secureRandom.nextBytes(randomBytes);

            return ENCODER.encodeToString(randomBytes);

        } finally {

            // Best-effort cleanup of temporary secret bytes.
            Arrays.fill(randomBytes, (byte) 0);
        }
    }
}
