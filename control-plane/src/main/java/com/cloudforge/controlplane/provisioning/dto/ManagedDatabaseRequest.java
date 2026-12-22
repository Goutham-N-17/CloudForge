package com.cloudforge.controlplane.provisioning.dto;

import com.cloudforge.controlplane.deployment.entity.ResourceName;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/**
 * Validated request for one managed database.
 *
 * @param storageBytes capacity to reserve, not a disk quota
 */
public record ManagedDatabaseRequest(
        UUID idempotencyKey,
        String projectName,
        String name,
        long storageBytes
) {

    public static final long MEBIBYTE = 1024L * 1024L;

    /** An empty PostgreSQL database already needs about 8 MiB. */
    public static final long MIN_STORAGE_BYTES = 32 * MEBIBYTE;

    public static final long MAX_STORAGE_BYTES = 10_240 * MEBIBYTE;

    public ManagedDatabaseRequest {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        ResourceName.require(projectName);
        ResourceName.require(name);

        if (storageBytes < MIN_STORAGE_BYTES
                || storageBytes > MAX_STORAGE_BYTES
                || storageBytes % MEBIBYTE != 0) {
            throw new IllegalArgumentException(
                    "storageBytes must be a multiple of 1 MiB from "
                            + MIN_STORAGE_BYTES + " to "
                            + MAX_STORAGE_BYTES
            );
        }
    }

    /**
     * Returns a digest of everything except the key, so that a
     * key used for different content can be recognized.
     */
    public String fingerprint() {

        String canonical = String.join(
                "\n",
                "v1",
                projectName,
                name,
                Long.toString(storageBytes)
        );

        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            canonical.getBytes(
                                    StandardCharsets.UTF_8
                            )
                    )
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 is required",
                    exception
            );
        }
    }
}
