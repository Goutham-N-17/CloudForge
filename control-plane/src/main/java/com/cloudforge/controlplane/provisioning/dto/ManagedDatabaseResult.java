package com.cloudforge.controlplane.provisioning.dto;

/**
 * Outcome of a request for a managed database.
 *
 * @param created false if the same request was stored before
 */
public record ManagedDatabaseResult(
        ManagedDatabaseResponse database,
        boolean created
) {
}
