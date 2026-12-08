package com.cloudforge.controlplane.command.entity;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "commands")
public class Command {

    @Id
    @Column(
            name = "id",
            nullable = false,
            updatable = false
    )
    private UUID id;

    @Column(
            name = "node_id",
            nullable = false,
            updatable = false
    )
    private UUID nodeId;

    @Enumerated(EnumType.STRING)
    @Column(
            name = "command_type",
            nullable = false,
            updatable = false,
            length = 50
    )
    private CommandType commandType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(
            name = "payload",
            nullable = false,
            updatable = false,
            columnDefinition = "jsonb"
    )
    private JsonNode payload;

    @Column(
            name = "payload_version",
            nullable = false,
            updatable = false
    )
    private int payloadVersion;

    @Column(
            name = "idempotency_key",
            nullable = false,
            updatable = false
    )
    private UUID idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(
            name = "status",
            nullable = false,
            length = 20
    )
    private CommandStatus status;

    @Column(
            name = "priority",
            nullable = false,
            updatable = false
    )
    private int priority;

    @Column(
            name = "attempt_count",
            nullable = false
    )
    private int attemptCount;

    @Column(
            name = "max_attempts",
            nullable = false,
            updatable = false
    )
    private int maxAttempts;

    @Column(
            name = "available_at",
            nullable = false
    )
    private Instant availableAt;

    @Column(
            name = "expires_at",
            nullable = false,
            updatable = false
    )
    private Instant expiresAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(
            name = "created_at",
            nullable = false,
            updatable = false
    )
    private Instant createdAt;

    @Column(
            name = "updated_at",
            nullable = false
    )
    private Instant updatedAt;

    @Version
    @Column(
            name = "version",
            nullable = false
    )
    private long version;

    // Required by JPA.

    protected Command() {
    }

    private Command(
            UUID id,
            UUID nodeId,
            CommandType commandType,
            JsonNode payload,
            int payloadVersion,
            UUID idempotencyKey,
            int priority,
            int maxAttempts,
            Instant availableAt,
            Instant expiresAt,
            Instant createdAt
    ) {

        this.id = Objects.requireNonNull(id);

        this.nodeId =
                Objects.requireNonNull(nodeId);

        this.commandType =
                Objects.requireNonNull(commandType);

        this.idempotencyKey =
                Objects.requireNonNull(idempotencyKey);

        if (payload == null || !payload.isObject()) {

            throw new IllegalArgumentException(
                    "Command payload must be a JSON object"
            );
        }

        if (!CommandLimits.isSupportedPayloadVersion(
                payloadVersion
        )) {

            throw new IllegalArgumentException(
                    "Unsupported command payload version"
            );
        }

        if (!CommandLimits.isValidPriority(priority)) {

            throw new IllegalArgumentException(
                    "Invalid command priority"
            );
        }

        if (!CommandLimits.isValidMaxAttempts(
                maxAttempts
        )) {

            throw new IllegalArgumentException(
                    "Invalid maximum attempts"
            );
        }

        this.createdAt = normalizeTime(createdAt);

        this.availableAt = normalizeTime(availableAt);

        this.expiresAt = normalizeTime(expiresAt);

        validateSchedulingWindow();

        this.payload = payload.deepCopy();

        this.payloadVersion = payloadVersion;

        this.priority = priority;

        this.maxAttempts = maxAttempts;

        this.status = CommandStatus.PENDING;

        this.attemptCount = 0;

        this.completedAt = null;

        this.updatedAt = this.createdAt;

        this.version = 0;
    }

    public static Command createPending(
            UUID id,
            UUID nodeId,
            CommandType commandType,
            JsonNode payload,
            int payloadVersion,
            UUID idempotencyKey,
            int priority,
            int maxAttempts,
            Instant availableAt,
            Instant expiresAt,
            Instant createdAt
    ) {

        return new Command(
                id,
                nodeId,
                commandType,
                payload,
                payloadVersion,
                idempotencyKey,
                priority,
                maxAttempts,
                availableAt,
                expiresAt,
                createdAt
        );
    }

    private void validateSchedulingWindow() {

        if (!expiresAt.isAfter(createdAt)) {

            throw new IllegalArgumentException(
                    "Command expiration must follow creation"
            );
        }

        if (availableAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Command availability cannot precede creation"
            );
        }

        if (!availableAt.isBefore(expiresAt)) {

            throw new IllegalArgumentException(
                    "Command availability must precede expiration"
            );
        }
    }

    private static Instant normalizeTime(
            Instant value
    ) {

        return Objects.requireNonNull(value)
                .truncatedTo(ChronoUnit.MICROS);
    }

    public boolean isTerminal() {

        return status.isTerminal();
    }

    public boolean hasRemainingAttempts() {

        return attemptCount < maxAttempts;
    }

    public boolean isExpiredAt(Instant now) {

        return !normalizeTime(now)
                .isBefore(expiresAt);
    }

    public boolean isClaimableAt(Instant now) {

        Instant currentTime = normalizeTime(now);

        return status == CommandStatus.PENDING
                && hasRemainingAttempts()
                && !currentTime.isBefore(availableAt)
                && currentTime.isBefore(expiresAt);
    }

    public UUID getId() {

        return id;
    }

    public UUID getNodeId() {

        return nodeId;
    }

    public CommandType getCommandType() {

        return commandType;
    }

    public JsonNode getPayload() {

        return payload.deepCopy();
    }

    public int getPayloadVersion() {

        return payloadVersion;
    }

    public UUID getIdempotencyKey() {

        return idempotencyKey;
    }

    public CommandStatus getStatus() {

        return status;
    }

    public int getPriority() {

        return priority;
    }

    public int getAttemptCount() {

        return attemptCount;
    }

    public int getMaxAttempts() {

        return maxAttempts;
    }

    public Instant getAvailableAt() {

        return availableAt;
    }

    public Instant getExpiresAt() {

        return expiresAt;
    }

    public Instant getCompletedAt() {

        return completedAt;
    }

    public Instant getCreatedAt() {

        return createdAt;
    }

    public Instant getUpdatedAt() {

        return updatedAt;
    }

    public long getVersion() {

        return version;
    }
}