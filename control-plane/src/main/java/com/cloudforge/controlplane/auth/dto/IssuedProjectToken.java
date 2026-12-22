package com.cloudforge.controlplane.auth.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * A new project token. The raw value is returned only once.
 */
public record IssuedProjectToken(
        UUID tokenId,
        String project,
        String token,
        Instant createdAt,
        Instant expiresAt
) {

    /** Keeps the token out of logs and exception messages. */
    @Override
    public String toString() {
        return "IssuedProjectToken[tokenId=" + tokenId
                + ", project=" + project
                + ", token=<redacted>"
                + ", createdAt=" + createdAt
                + ", expiresAt=" + expiresAt + "]";
    }
}
