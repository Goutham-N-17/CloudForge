package com.cloudforge.controlplane.provisioning.dto;

import com.cloudforge.controlplane.provisioning.server.ManagedObjects;

import java.util.UUID;

/**
 * Exclusive ownership of one attempt.
 *
 * @param operationId fences a result that arrives too late
 * @param attempt     number of this attempt, from 1
 * @param deletion    whether the attempt deletes the objects
 *                    instead of creating them
 */
public record ProvisioningOperation(
        UUID databaseId,
        UUID operationId,
        int attempt,
        ManagedObjects objects,
        boolean deletion
) {
}
