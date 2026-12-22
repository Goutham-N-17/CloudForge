package com.cloudforge.controlplane.provisioning.dto;

import com.cloudforge.controlplane.provisioning.exception.InvalidProvisioningRequestException;

/**
 * HTTP body of a deletion: the name of the database, repeated so
 * that a wrong identifier deletes nothing.
 */
public record ManagedDatabaseDeleteRequest(
        String name
) {

    /**
     * @throws InvalidProvisioningRequestException if the name is
     *         missing
     */
    public String confirmName() {
        if (name == null || name.isBlank()) {
            throw new InvalidProvisioningRequestException(
                    "name is required to confirm the deletion"
            );
        }
        return name;
    }
}
