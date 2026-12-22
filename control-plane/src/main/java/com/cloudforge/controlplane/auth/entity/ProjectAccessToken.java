package com.cloudforge.controlplane.auth.entity;

import com.cloudforge.controlplane.deployment.entity.Project;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Hash of a token that acts for one project.
 */
@Entity
@Table(name = "project_access_tokens")
public class ProjectAccessToken {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @Column(name = "token_hash", nullable = false, updatable = false, length = 64)
    private String tokenHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected ProjectAccessToken() {
        // Required by JPA.
    }

    public ProjectAccessToken(
            Project project,
            String tokenHash,
            Instant createdAt,
            Instant expiresAt
    ) {
        this.id = UUID.randomUUID();
        this.project = Objects.requireNonNull(project, "project");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");

        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException(
                    "A token must expire after its creation"
            );
        }
    }

    public boolean isActive(Instant now) {
        return revokedAt == null && now.isBefore(expiresAt);
    }

    /**
     * Revokes the token. The time of the first revocation is kept.
     */
    public void revoke(Instant now) {
        if (revokedAt == null) {
            revokedAt = now.isBefore(createdAt) ? createdAt : now;
        }
    }

    public UUID getId() {
        return id;
    }

    public Project getProject() {
        return project;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }
}
