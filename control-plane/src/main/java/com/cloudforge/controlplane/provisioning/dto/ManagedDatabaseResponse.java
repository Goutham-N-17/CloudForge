package com.cloudforge.controlplane.provisioning.dto;

import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.provisioning.entity.ManagedDatabase;

import java.time.Instant;
import java.util.UUID;

/**
 * State of a managed database.
 *
 * Never contains a password, a key or anything about the
 * administrator of the managed server.
 *
 * @param errorCode reason of the last failed attempt, or null
 * @param credentialsIssuedAt time of the last password, or null if
 *        none was issued
 */
public record ManagedDatabaseResponse(
        UUID databaseId,
        String project,
        String name,
        ManagedDatabaseStatus status,
        long storageBytes,
        String errorCode,
        Instant createdAt,
        Instant updatedAt,
        Instant readyAt,
        Instant deletedAt,
        Instant credentialsIssuedAt
) {

    public static ManagedDatabaseResponse of(
            ManagedDatabase database
    ) {
        return new ManagedDatabaseResponse(
                database.getId(),
                database.getProject().getName(),
                database.getName(),
                database.getStatus(),
                database.getStorageBytes(),
                database.getErrorCode(),
                database.getCreatedAt(),
                database.getUpdatedAt(),
                database.getReadyAt(),
                database.getDeletedAt(),
                database.getCredentialsIssuedAt()
        );
    }
}
