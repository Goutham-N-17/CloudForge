package com.cloudforge.controlplane.provisioning.entity;

import com.cloudforge.controlplane.deployment.entity.Project;
import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseRequest;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One database that a project requested on the managed server.
 *
 * This row belongs to the platform database. The managed server
 * is a different PostgreSQL instance.
 *
 * The database and role names are generated from the identifier.
 * The name chosen by the project never reaches the server.
 */
@Entity
@Table(name = "managed_databases")
public class ManagedDatabase {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false, updatable = false)
    private Project project;

    @Column(name = "name", nullable = false, updatable = false, length = 63)
    private String name;

    @Column(name = "storage_bytes", nullable = false, updatable = false)
    private long storageBytes;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private UUID idempotencyKey;

    @Column(name = "request_fingerprint", nullable = false, updatable = false, length = 64)
    private String requestFingerprint;

    @Column(name = "database_name", nullable = false, updatable = false, length = 63)
    private String databaseName;

    @Column(name = "role_name", nullable = false, updatable = false, length = 63)
    private String roleName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ManagedDatabaseStatus status;

    @Column(name = "error_code", length = 50)
    private String errorCode;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "operation_id")
    private UUID operationId;

    @Column(name = "operation_expires_at")
    private Instant operationExpiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "ready_at")
    private Instant readyAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Time of the last password; the password is never stored. */
    @Column(name = "credentials_issued_at")
    private Instant credentialsIssuedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected ManagedDatabase() {
        // Required by JPA.
    }

    public ManagedDatabase(
            Project project,
            ManagedDatabaseRequest request,
            Instant createdAt
    ) {
        this.id = UUID.randomUUID();
        this.project = Objects.requireNonNull(project, "project");

        if (!project.getName().equals(request.projectName())) {
            throw new IllegalArgumentException(
                    "The request names a different project"
            );
        }

        this.name = request.name();
        this.storageBytes = request.storageBytes();
        this.idempotencyKey = request.idempotencyKey();
        this.requestFingerprint = request.fingerprint();

        String suffix = id.toString().replace("-", "");
        this.databaseName = "cfdb_" + suffix;
        this.roleName = "cfrole_" + suffix;

        this.status = ManagedDatabaseStatus.REQUESTED;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = createdAt;
        this.nextAttemptAt = createdAt;
    }

    /**
     * Starts an attempt of a provisioning, from REQUESTED, or of a
     * deletion, or after an attempt whose time ran out. The reason
     * of the last failure is kept.
     */
    public void beginAttempt(
            UUID newOperationId,
            Instant now,
            Duration timeout
    ) {
        if (status == ManagedDatabaseStatus.REQUESTED) {
            moveTo(ManagedDatabaseStatus.PROVISIONING);
        } else if (status != ManagedDatabaseStatus.PROVISIONING
                && status != ManagedDatabaseStatus.DELETING) {
            throw invalidTransition(status);
        }

        operationId = Objects.requireNonNull(newOperationId);
        operationExpiresAt = now.plus(timeout);
        nextAttemptAt = operationExpiresAt;
        attemptCount++;
        touch(now);
    }

    /**
     * Records a confirmed deletion as an intent for the worker.
     * The attempts of the deletion are counted from zero.
     */
    public void requestDeletion(Instant now) {
        moveTo(ManagedDatabaseStatus.DELETING);
        endOperation();
        errorCode = null;
        attemptCount = 0;
        nextAttemptAt = now;
        touch(now);
    }

    /** Ends the attempt of a deletion that removed everything. */
    public void completeDeletion(Instant now) {
        moveTo(ManagedDatabaseStatus.DELETED);
        endOperation();
        errorCode = null;
        nextAttemptAt = null;
        deletedAt = now;
        touch(now);
    }

    /** Ends the attempt of a database that now exists. */
    public void completeProvisioning(Instant now) {
        moveTo(ManagedDatabaseStatus.READY);
        endOperation();
        errorCode = null;
        nextAttemptAt = null;
        readyAt = now;
        touch(now);
    }

    /**
     * Ends a failed attempt.
     *
     * @param retryAt time of the next attempt, or null to give up
     */
    public void failAttempt(
            String reason,
            Instant now,
            Instant retryAt
    ) {
        if (status != ManagedDatabaseStatus.PROVISIONING
                && status != ManagedDatabaseStatus.DELETING) {
            throw invalidTransition(status);
        }

        endOperation();
        errorCode = Objects.requireNonNull(reason, "reason");
        touch(now);

        if (retryAt == null) {
            moveTo(ManagedDatabaseStatus.FAILED);
            nextAttemptAt = null;
        } else {
            nextAttemptAt = retryAt;
        }
    }

    /**
     * Gives up a request whose attempts are used up and whose last
     * attempt never reported a result.
     */
    public void giveUp(Instant now) {
        moveTo(ManagedDatabaseStatus.FAILED);
        endOperation();
        if (errorCode == null) {
            errorCode = "OPERATION_INTERRUPTED";
        }
        nextAttemptAt = null;
        touch(now);
    }

    /**
     * Records that a new password of the role was set on the
     * managed server. Only a ready database has credentials.
     */
    public void recordCredentials(Instant now) {
        if (status != ManagedDatabaseStatus.READY) {
            throw new IllegalStateException(
                    "A managed database that is " + status
                            + " has no credentials"
            );
        }

        touch(now);
        credentialsIssuedAt = now;
    }

    private void moveTo(ManagedDatabaseStatus next) {
        if (!status.canBecome(next)) {
            throw invalidTransition(next);
        }
        status = next;
    }

    private IllegalStateException invalidTransition(
            ManagedDatabaseStatus next
    ) {
        return new IllegalStateException(
                "A managed database cannot change from " + status
                        + " to " + next
        );
    }

    private void endOperation() {
        operationId = null;
        operationExpiresAt = null;
    }

    private void touch(Instant now) {
        if (now.isBefore(updatedAt)) {
            throw new IllegalArgumentException(
                    "A change cannot precede the previous one"
            );
        }
        updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public Project getProject() {
        return project;
    }

    public String getName() {
        return name;
    }

    public long getStorageBytes() {
        return storageBytes;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public String getDatabaseName() {
        return databaseName;
    }

    public String getRoleName() {
        return roleName;
    }

    public ManagedDatabaseStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public UUID getOperationId() {
        return operationId;
    }

    public Instant getOperationExpiresAt() {
        return operationExpiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getReadyAt() {
        return readyAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public Instant getCredentialsIssuedAt() {
        return credentialsIssuedAt;
    }
}
