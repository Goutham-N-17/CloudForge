package com.cloudforge.controlplane.command.security;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Generates and verifies opaque execution lease tokens.
 *
 * Delegates secure randomness and SHA-256 hashing to
 * CloudForge's existing security infrastructure.
 *
 * Token verification does not independently establish
 * command ownership, registration epoch validity,
 * attempt status or execution lease validity.
 */
@Component
public final class CommandLeaseTokenService {

    // ========================================================
    // A. Hash format
    // ========================================================

    private static final Pattern HASH_PATTERN =
            Pattern.compile(
                    "[a-f0-9]{"
                            + CommandLimits.LEASE_TOKEN_HASH_LENGTH
                            + "}"
            );

    private static final HexFormat HEX_FORMAT =
            HexFormat.of();

    // ========================================================
    // B. Dependencies
    // ========================================================

    private final SecretGenerator secretGenerator;

    private final SecretHasher secretHasher;

    // ========================================================
    // C. Constructor injection
    // ========================================================

    public CommandLeaseTokenService(
            SecretGenerator secretGenerator,
            SecretHasher secretHasher
    ) {

        this.secretGenerator =
                Objects.requireNonNull(secretGenerator);

        this.secretHasher =
                Objects.requireNonNull(secretHasher);
    }

    // ========================================================
    // D. Secure token generation
    // ========================================================

    /**
     * Generates a new execution lease token and its
     * corresponding SHA-256 hash.
     *
     * The raw token must only be delivered to the
     * authenticated Agent after successful commit.
     */
    public CommandLeaseToken generate() {

        String rawToken =
                secretGenerator.generateSecret();

        return new CommandLeaseToken(
                rawToken,
                secretHasher
        );
    }

    // ========================================================
    // E. Raw token format validation
    // ========================================================

    public boolean isValidTokenFormat(
            String rawToken
    ) {

        return secretHasher.isValidSecretFormat(
                rawToken
        );
    }

    // ========================================================
    // F. Persisted hash validation
    // ========================================================

    public boolean isValidHashFormat(
            String tokenHash
    ) {

        return tokenHash != null

                && HASH_PATTERN
                        .matcher(tokenHash)
                        .matches();
    }

    // ========================================================
    // G. Constant-time digest comparison
    // ========================================================

    /**
     * Verifies that a submitted raw token corresponds
     * to an expected persisted SHA-256 hash.
     *
     * Missing or malformed values are rejected.
     *
     * Unexpected cryptographic infrastructure failures
     * are propagated rather than silently treated as
     * invalid credentials.
     */
    public boolean matches(
            String rawToken,
            String expectedHash
    ) {

        if (!isValidHashFormat(expectedHash)
                || !isValidTokenFormat(rawToken)) {

            return false;
        }

        String calculatedHash =
                secretHasher.hash(rawToken);

        if (!isValidHashFormat(calculatedHash)) {

            throw new IllegalStateException(
                    "Invalid calculated execution lease token hash"
            );
        }

        byte[] expectedBytes = null;

        byte[] calculatedBytes = null;

        try {

            expectedBytes =
                    HEX_FORMAT.parseHex(expectedHash);

            calculatedBytes =
                    HEX_FORMAT.parseHex(calculatedHash);

            return MessageDigest.isEqual(
                    expectedBytes,
                    calculatedBytes
            );

        } finally {

            if (expectedBytes != null) {

                Arrays.fill(
                        expectedBytes,
                        (byte) 0
                );
            }

            if (calculatedBytes != null) {

                Arrays.fill(
                        calculatedBytes,
                        (byte) 0
                );
            }
        }
    }
}