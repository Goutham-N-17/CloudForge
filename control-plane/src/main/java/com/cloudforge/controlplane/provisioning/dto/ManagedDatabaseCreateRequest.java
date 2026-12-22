package com.cloudforge.controlplane.provisioning.dto;

import com.cloudforge.controlplane.provisioning.exception.InvalidProvisioningRequestException;

import java.util.UUID;

/**
 * HTTP body of a request for a managed database.
 *
 * Contains every setting a caller can choose. The names on the
 * managed server, its address and its options are not among them.
 */
public record ManagedDatabaseCreateRequest(
        String name,
        Long storageBytes
) {

    /**
     * @throws InvalidProvisioningRequestException if a value is
     *         missing or not acceptable
     */
    public ManagedDatabaseRequest toRequest(
            UUID idempotencyKey,
            String projectName
    ) {
        if (storageBytes == null) {
            throw new InvalidProvisioningRequestException(
                    "storageBytes is required"
            );
        }

        try {
            return new ManagedDatabaseRequest(
                    idempotencyKey,
                    projectName,
                    name,
                    storageBytes
            );
        } catch (IllegalArgumentException exception) {
            throw new InvalidProvisioningRequestException(
                    exception.getMessage()
            );
        }
    }
}
