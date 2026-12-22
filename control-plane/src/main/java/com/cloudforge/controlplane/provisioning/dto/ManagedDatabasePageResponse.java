package com.cloudforge.controlplane.provisioning.dto;

import java.util.List;
import java.util.UUID;

/**
 * Databases of one project in the order they were requested.
 *
 * @param nextAfter value of the after parameter for the next
 *                  page, or null on the last page
 */
public record ManagedDatabasePageResponse(
        List<ManagedDatabaseResponse> databases,
        UUID nextAfter
) {

    public ManagedDatabasePageResponse {
        databases = List.copyOf(databases);
    }
}
