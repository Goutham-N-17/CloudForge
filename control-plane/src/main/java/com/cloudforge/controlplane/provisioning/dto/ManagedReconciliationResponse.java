package com.cloudforge.controlplane.provisioning.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Comparison of the managed databases with the managed server.
 * Nothing is changed to produce it.
 *
 * @param pending  databases whose provisioning or deletion is still
 *                 work of the worker
 * @param failed   databases that were given up
 * @param missing  ready databases whose role or database is gone
 * @param orphaned objects with the marker of a managed database
 *                 that was deleted or never stored
 * @param unmarked objects with a generated name but without their
 *                 marker; CloudForge never changes them
 */
public record ManagedReconciliationResponse(
        Instant checkedAt,
        long pending,
        List<Failed> failed,
        List<Missing> missing,
        List<String> orphaned,
        List<String> unmarked
) {

    public record Failed(
            UUID databaseId,
            String project,
            String name,
            String errorCode
    ) {
    }

    /** @param objects "database", "role" or both */
    public record Missing(
            UUID databaseId,
            String project,
            String name,
            List<String> objects
    ) {
    }
}
