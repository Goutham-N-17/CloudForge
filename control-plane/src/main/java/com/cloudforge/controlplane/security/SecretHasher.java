
package com.cloudforge.controlplane.security;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Validates and hashes CloudForge opaque security secrets.
 *
 * Supported secrets are canonical, unpadded Base64URL
 * representations of 32 cryptographically random bytes.
 *
 * SHA-256 is calculated over the UTF-8 representation
 * of the encoded secret, not the decoded random bytes.
 *
 * The resulting digest is represented using exactly
 * 64 lowercase hexadecimal characters.
 *
 * This component never logs raw secrets or their hashes.
 */
@Component
public final class SecretHasher {

    public static final int HASH_BYTES = 32;

    public static final int HASH_LENGTH = 64;

    private static final String HASH_ALGORITHM =
            "SHA-256";

    private static final Pattern SECRET_PATTERN =
            Pattern.compile(
                    "[A-Za-z0-9_-]{"
                            + SecretGenerator.SECRET_LENGTH
                            + "}"
            );

    private static final Base64.Encoder ENCODER =
            Base64.getUrlEncoder().withoutPadding();

    private static final Base64.Decoder DECODER =
            Base64.getUrlDecoder();

    private static final HexFormat HEX_FORMAT =
            HexFormat.of();

    /**
     * Validates the canonical representation of a
     * CloudForge security secret.
     *
     * Format validation does not establish whether
     * a secret was issued or is currently authorized.
     *
     * @param rawSecret submitted secret
     * @return true if the secret has the required format
     */
    public boolean isValidSecretFormat(
            String rawSecret
    ) {

        if (rawSecret == null
                || rawSecret.length()
                    != SecretGenerator.SECRET_LENGTH
                || !SECRET_PATTERN
                    .matcher(rawSecret)
                    .matches()) {

            return false;
        }

        byte[] decodedBytes;

        try {

            decodedBytes = DECODER.decode(rawSecret);

        } catch (IllegalArgumentException exception) {

            return false;
        }

        byte[] canonicalBytes = null;

        byte[] submittedBytes = null;

        try {

            if (decodedBytes.length
                    != SecretGenerator.SECRET_BYTES) {

                return false;
            }

            canonicalBytes =
                    ENCODER.encode(decodedBytes);

            submittedBytes =
                    rawSecret.getBytes(
                            StandardCharsets.UTF_8
                    );

            return MessageDigest.isEqual(
                    canonicalBytes,
                    submittedBytes
            );

        } finally {

            Arrays.fill(decodedBytes, (byte) 0);

            if (canonicalBytes != null) {

                Arrays.fill(
                        canonicalBytes,
                        (byte) 0
                );
            }

            if (submittedBytes != null) {

                Arrays.fill(
                        submittedBytes,
                        (byte) 0
                );
            }
        }
    }

    /**
     * Generates the SHA-256 hexadecimal hash of a
     * validated CloudForge secret.
     *
     * @param rawSecret canonical Base64URL secret
     * @return 64-character lowercase hexadecimal hash
     * @throws IllegalArgumentException if the format is invalid
     * @throws IllegalStateException if SHA-256 is unavailable
     */
    public String hash(String rawSecret) {

        if (!isValidSecretFormat(rawSecret)) {

            throw new IllegalArgumentException(
                    "Invalid secret format"
            );
        }

        MessageDigest digest;

        try {

            digest = MessageDigest.getInstance(
                    HASH_ALGORITHM
            );

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "Required hashing algorithm is unavailable",
                    exception
            );
        }

        byte[] secretBytes =
                rawSecret.getBytes(
                        StandardCharsets.UTF_8
                );

        byte[] hashBytes = null;

        try {

            hashBytes = digest.digest(secretBytes);

            return HEX_FORMAT.formatHex(hashBytes);

        } finally {

            Arrays.fill(secretBytes, (byte) 0);

            if (hashBytes != null) {

                Arrays.fill(hashBytes, (byte) 0);
            }
        }
    }
}
