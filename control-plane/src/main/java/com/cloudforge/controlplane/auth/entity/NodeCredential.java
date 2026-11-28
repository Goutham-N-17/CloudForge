package com.cloudforge.controlplane.auth.entity;

import com.cloudforge.controlplane.node.entity.Node;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "node_credentials")
public class NodeCredential {

    // ========================================================
    // A. Identity and ownership
    // ========================================================

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "node_id",
            nullable = false,
            updatable = false
    )
    private Node node;

    @Column(
            name = "credential_hash",
            nullable = false,
            length = 64,
            updatable = false
    )
    private String credentialHash;

    // ========================================================
    // B. Credential lifecycle
    // ========================================================

    @Column(
            name = "created_at",
            nullable = false,
            updatable = false
    )
    private Instant createdAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "revocation_reason", length = 255)
    private String revocationReason;

    // ========================================================
    // C. Usage auditing
    // ========================================================

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    // ========================================================
    // D. Validation constants
    // ========================================================

    private static final Pattern SHA256_HASH_PATTERN =
            Pattern.compile("^[0-9a-f]{64}$");

    // ========================================================
    // E. Constructors
    // ========================================================

    protected NodeCredential() {
        // Required by JPA.
    }

    public NodeCredential(
            Node node,
            String credentialHash,
            Instant createdAt
    ) {

        this.node = Objects.requireNonNull(node, "node");

        if (credentialHash == null
                || !SHA256_HASH_PATTERN
                        .matcher(credentialHash)
                        .matches()) {

            throw new IllegalArgumentException(
                    "Credential hash must contain exactly "
                            + "64 lowercase hexadecimal characters"
            );
        }

        this.credentialHash = credentialHash;

        this.createdAt = Objects.requireNonNull(
                createdAt, "createdAt"
        );
    }

    // ========================================================
    // F. Credential lifecycle queries
    // ========================================================

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isActive() {
        return !isRevoked();
    }

    public boolean belongsToNode(UUID nodeId) {

        return nodeId != null
                && nodeId.equals(node.getId());
    }

    // ========================================================
    // G. Credential revocation
    // ========================================================

    public void revoke(String reason, Instant now) {

        Objects.requireNonNull(now, "now");

        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException(
                    "Revocation reason must not be blank"
            );
        }

        String normalizedReason = reason.strip();

        if (normalizedReason.length() > 255) {
            throw new IllegalArgumentException(
                    "Revocation reason cannot exceed 255 characters"
            );
        }

        if (isRevoked()) {
            return;
        }

        if (now.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Revocation cannot precede credential creation"
            );
        }

        if (lastUsedAt != null && now.isBefore(lastUsedAt)) {
            throw new IllegalArgumentException(
                    "Revocation cannot precede last credential usage"
            );
        }

        this.revokedAt = now;
        this.revocationReason = normalizedReason;
    }

    // ========================================================
    // H. Usage auditing
    // ========================================================

    public boolean shouldUpdateLastUsed(
            Instant now,
            Duration minimumInterval
    ) {

        Objects.requireNonNull(now, "now");

        Objects.requireNonNull(
                minimumInterval, "minimumInterval"
        );

        if (minimumInterval.isNegative()
                || minimumInterval.isZero()) {

            throw new IllegalArgumentException(
                    "Minimum update interval must be positive"
            );
        }

        if (!isActive() || now.isBefore(createdAt)) {
            return false;
        }

        if (lastUsedAt == null) {
            return true;
        }

        if (now.isBefore(lastUsedAt)) {
            return false;
        }

        return Duration.between(lastUsedAt, now)
                .compareTo(minimumInterval) >= 0;
    }

    // ========================================================
    // I. Getters
    // ========================================================

    public UUID getId() {
        return id;
    }

    public Node getNode() {
        return node;
    }

    public String getCredentialHash() {
        return credentialHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public String getRevocationReason() {
        return revocationReason;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }
}