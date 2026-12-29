package com.cloudforge.controlplane.deployment.service;

import com.cloudforge.controlplane.deployment.dto.ProjectPageResponse;
import com.cloudforge.controlplane.deployment.dto.ProjectPageResponse.ProjectSummary;
import com.cloudforge.controlplane.deployment.entity.ResourceName;
import com.cloudforge.controlplane.exception.InvalidQueryException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Lists projects with their applications, deployments and
 * managed databases, for the dashboard.
 */
@Service
@Transactional(readOnly = true)
public class ProjectReadService {

    public static final int MAX_PAGE_SIZE = 200;

    private final JdbcTemplate jdbc;

    public ProjectReadService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Projects in name order after the project named by after.
     */
    public ProjectPageResponse page(String after, int limit) {
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new InvalidQueryException(
                    "limit must be from 1 to " + MAX_PAGE_SIZE
            );
        }
        if (after != null && !ResourceName.isValid(after)) {
            throw new InvalidQueryException(
                    "after must be a valid project name"
            );
        }

        StringBuilder sql = new StringBuilder(
                """
                SELECT p.name, p.created_at,
                       (SELECT COUNT(*)
                        FROM applications a
                        WHERE a.project_id = p.id) AS applications,
                       (SELECT COUNT(*)
                        FROM deployments d
                        JOIN releases r ON r.id = d.release_id
                        JOIN applications a ON a.id = r.application_id
                        WHERE a.project_id = p.id) AS deployments,
                       (SELECT COUNT(*)
                        FROM workloads w
                        JOIN deployments d ON d.id = w.deployment_id
                        JOIN releases r ON r.id = d.release_id
                        JOIN applications a ON a.id = r.application_id
                        WHERE a.project_id = p.id
                          AND w.desired_state = 'RUNNING'
                          AND w.observed_state = 'RUNNING')
                           AS running_deployments,
                       (SELECT COUNT(*)
                        FROM managed_databases m
                        WHERE m.project_id = p.id
                          AND m.status <> 'DELETED') AS managed_databases
                FROM projects p
                WHERE TRUE
                """
        );
        List<Object> arguments = new ArrayList<>();

        if (after != null) {
            sql.append(" AND p.name > ?");
            arguments.add(after);
        }

        // One more row shows whether another page follows.
        sql.append(" ORDER BY p.name LIMIT ?");
        arguments.add(limit + 1);

        List<ProjectSummary> found = jdbc.query(
                sql.toString(),
                (rows, number) -> new ProjectSummary(
                        rows.getString("name"),
                        rows.getTimestamp("created_at").toInstant(),
                        rows.getLong("applications"),
                        rows.getLong("deployments"),
                        rows.getLong("running_deployments"),
                        rows.getLong("managed_databases")
                ),
                arguments.toArray()
        );
        List<ProjectSummary> page = found.subList(
                0,
                Math.min(limit, found.size())
        );

        return new ProjectPageResponse(
                page,
                found.size() > limit ? page.getLast().name() : null
        );
    }
}
