package com.cloudforge.broker.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * SHA-256 hash of a bearer token.
 *
 * <p>The broker is configured with hashes only and never stores a
 * token. The hash is computed over the UTF-8 bytes of the token, the
 * same rule the Control Plane uses for its operator and gateway
 * tokens, and is written as 64 hexadecimal characters.
 */
public final class TokenHash {

    public static final int HEX_LENGTH = 64;

    private static final Pattern HEX = Pattern.compile("[0-9a-fA-F]{64}");

    private static final HexFormat HEX_FORMAT = HexFormat.of();

    private final byte[] digest;

    private TokenHash(byte[] digest) {
        this.digest = digest;
    }

    /** Reads a hash written as 64 hexadecimal characters. */
    public static TokenHash parse(String hex) {

        if (hex == null || !HEX.matcher(hex).matches()) {
            throw new IllegalArgumentException("A token hash must have 64 hexadecimal characters");
        }

        return new TokenHash(HEX_FORMAT.parseHex(hex.toLowerCase(Locale.ROOT)));
    }

    /** The hash of a token. */
    public static TokenHash of(String token) {

        Objects.requireNonNull(token, "Token is required");

        return new TokenHash(sha256(token.getBytes(StandardCharsets.UTF_8)));
    }

    /** Compares in constant time. */
    public boolean matches(TokenHash other) {
        return MessageDigest.isEqual(digest, other.digest);
    }

    /** The hash as 64 lowercase hexadecimal characters. */
    public String hex() {
        return HEX_FORMAT.formatHex(digest);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TokenHash hash && MessageDigest.isEqual(digest, hash.digest);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(digest);
    }

    /** Never prints the hash. */
    @Override
    public String toString() {
        return "TokenHash[<set>]";
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
