package com.cloudforge.agent.security;

import java.util.regex.Pattern;

/**
 * Validates the canonical format of CloudForge
 * enrollment tokens and node credentials.
 *
 * Format validation does not establish authenticity,
 * authorization or credential lifecycle state.
 */
public final class SecretFormatValidator {

    public static final int SECRET_BYTES = 32;

    public static final int SECRET_LENGTH = 43;

    private static final Pattern SECRET_PATTERN =
            Pattern.compile(
                    "[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]"
            );

    private SecretFormatValidator() {
    }

    /**
     * Checks whether a secret is a canonical,
     * unpadded Base64URL representation of 32 bytes.
     */
    public static boolean isValid(String secret) {

        return secret != null

                && secret.length() == SECRET_LENGTH

                && SECRET_PATTERN.matcher(secret).matches();
    }

    /**
     * Rejects malformed secrets without exposing
     * their original values in exception messages.
     */
    public static void requireValid(String secret) {

        if (!isValid(secret)) {

            throw new IllegalArgumentException(
                    "Invalid CloudForge secret format"
            );
        }
    }
}