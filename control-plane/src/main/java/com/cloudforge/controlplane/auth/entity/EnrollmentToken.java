package com.cloudforge.controlplane.auth.entity;

import com.cloudforge.controlplane.node.entity.Node;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "enrollment_tokens")
public class EnrollmentToken {

    // ========================================================
    // A. Identity and security
    // ========================================================

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(
            name = "token_hash",
            nullable = false,
            length = 64,
            updatable = false
    )
    private String tokenHash;

    @Column(name = "description", length = 255)
    private String description;

    // ========================================================
    // B. Token validity
    // ========================================================

    @Column(
            name = "created_at",
            nullable = false,
            updatable = false
    )
    private Instant createdAt;

    @Column(
            name = "expires_at",
            nullable = false,
            updatable = false
    )
    private Instant expiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    // ========================================================
    // C. Registration auditing
    // ========================================================

    @OneToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(
            name = "consumed_by_node_id",
            unique = true
    )
    private Node consumedByNode;

    // ========================================================
    // D. Validation constants
    // ========================================================

    private static final Pattern SHA256_HASH_PATTERN =
            Pattern.compile("^[0-9a-f]{64}$");

    // ========================================================
    // E. Constructors
    // ========================================================

    protected EnrollmentToken() {
        // Required by JPA.
    }

    public EnrollmentToken(
            String tokenHash,
            String description,
            Instant createdAt,
            Instant expiresAt
    ) {

        if (tokenHash == null
                || !SHA256_HASH_PATTERN
                        .matcher(tokenHash)
                        .matches()) {

            throw new IllegalArgumentException(
                    "Token hash must contain exactly "
                            + "64 lowercase hexadecimal characters"
            );
        }

        if (description != null
                && description.length() > 255) {

            throw new IllegalArgumentException(
                    "Description cannot exceed 255 characters"
            );
        }

        this.createdAt = Objects.requireNonNull(
                createdAt, "createdAt"
        );

        this.expiresAt = Objects.requireNonNull(
                expiresAt, "expiresAt"
        );

        if (!this.expiresAt.isAfter(this.createdAt)) {
            throw new IllegalArgumentException(
                    "Expiration must be after creation"
            );
        }

        this.tokenHash = tokenHash;
        this.description = description;
    }

    // ========================================================
    // F. Token lifecycle queries
    // ========================================================

    public boolean isConsumed() {
        return consumedAt != null;
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpired(Instant now) {

        Objects.requireNonNull(now, "now");

        return !now.isBefore(expiresAt);
    }

    public boolean isUsable(Instant now) {

        Objects.requireNonNull(now, "now");

        return !isConsumed()
                && !isRevoked()
                && !isExpired(now)
                && !now.isBefore(createdAt);
    }

    // ========================================================
    // G. Token consumption
    // ========================================================

    public void consume(Node node, Instant now) {

        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(now, "now");

        if (!isUsable(now)) {
            throw new IllegalStateException(
                    "Enrollment token is not usable"
            );
        }

        this.consumedByNode = node;
        this.consumedAt = now;
    }

    // ========================================================
    // H. Token revocation
    // ========================================================

    public void revoke(Instant now) {

        Objects.requireNonNull(now, "now");

        if (isConsumed()) {
            throw new IllegalStateException(
                    "Consumed enrollment token cannot be revoked"
            );
        }

        if (now.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Revocation cannot precede token creation"
            );
        }

        if (isRevoked()) {
            return;
        }

        this.revokedAt = now;
    }

    // ========================================================
    // I. Getters
    // ========================================================

    public UUID getId() {
        return id;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public String getDescription() {
        return description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getConsumedAt() {
        return consumedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public Node getConsumedByNode() {
        return consumedByNode;
    }
}