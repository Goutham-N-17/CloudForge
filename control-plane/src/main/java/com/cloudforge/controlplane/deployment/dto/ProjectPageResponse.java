package com.cloudforge.controlplane.deployment.dto;

import java.time.Instant;
import java.util.List;

/**
 * Projects in name order.
 *
 * @param nextAfter the project to pass as after for the next
 *                  page, or null on the last page
 */
public record ProjectPageResponse(
        List<ProjectSummary> projects,
        String nextAfter
) {

    public ProjectPageResponse {
        projects = List.copyOf(projects);
    }

    /**
     * One project and what it holds.
     *
     * @param runningDeployments deployments that should run and
     *                           were last reported running
     * @param managedDatabases   databases that are not deleted
     */
    public record ProjectSummary(
            String name,
            Instant createdAt,
            long applications,
            long deployments,
            long runningDeployments,
            long managedDatabases
    ) {
    }
}
