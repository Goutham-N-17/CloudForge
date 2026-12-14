package com.cloudforge.controlplane.deployment.entity;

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
 * One accepted request to run a release.
 *
 * The idempotency key identifies the request. The fingerprint
 * detects a key that is reused with different content.
 */
@Entity
@Table(name = "deployments")
public class Deployment {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "release_id", nullable = false, updatable = false)
    private Release release;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private UUID idempotencyKey;

    @Column(name = "request_fingerprint", nullable = false, updatable = false, length = 64)
    private String requestFingerprint;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Deployment() {
        // Required by JPA.
    }

    public Deployment(
            Release release,
            UUID idempotencyKey,
            String requestFingerprint,
            Instant createdAt
    ) {
        this.id = UUID.randomUUID();
        this.release = Objects.requireNonNull(release, "release");
        this.idempotencyKey = Objects.requireNonNull(
                idempotencyKey,
                "idempotencyKey"
        );
        this.requestFingerprint = Objects.requireNonNull(
                requestFingerprint,
                "requestFingerprint"
        );
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public UUID getId() {
        return id;
    }

    public Release getRelease() {
        return release;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
