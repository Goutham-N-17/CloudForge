package com.cloudforge.controlplane.auth.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Active tokens of a project, without their values.
 */
public record ProjectTokenListResponse(
        String project,
        List<Token> tokens
) {

    public record Token(
            UUID tokenId,
            Instant createdAt,
            Instant expiresAt
    ) {
    }

    public ProjectTokenListResponse {
        tokens = List.copyOf(tokens);
    }
}
