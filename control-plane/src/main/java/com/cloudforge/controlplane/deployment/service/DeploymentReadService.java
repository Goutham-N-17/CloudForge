package com.cloudforge.controlplane.deployment.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.WorkloadState;
import com.cloudforge.controlplane.deployment.dto.DeploymentActivityResponse;
import com.cloudforge.controlplane.deployment.dto.DeploymentActivityResponse.Entry;
import com.cloudforge.controlplane.deployment.dto.DeploymentPageResponse;
import com.cloudforge.controlplane.deployment.dto.DeploymentResponse;
import com.cloudforge.controlplane.deployment.entity.ResourceName;
import com.cloudforge.controlplane.deployment.exception.DeploymentOperationException;
import com.cloudforge.controlplane.exception.InvalidQueryException;
import com.cloudforge.controlplane.workload.domain.WorkloadEventSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lists deployments and reads what happened to one, for the
 * dashboard. Each listed deployment has the shape of
 * GET /api/v1/deployments/{id}.
 */
@Service
@Transactional(readOnly = true)
public class DeploymentReadService {

    public static final int MAX_PAGE_SIZE = 100;

    public static final int MAX_ACTIVITY = 200;

    private static final Comparator<Entry> NEWEST_FIRST =
            Comparator.comparing(Entry::occurredAt).reversed();

    private final JdbcTemplate jdbc;
    private final DeploymentQueryService queries;

    public DeploymentReadService(
            JdbcTemplate jdbc,
            DeploymentQueryService queries
    ) {
        this.jdbc = jdbc;
        this.queries = queries;
    }

    /**
     * Deployments newest first, of one project or of all, after
     * the deployment named by before.
     */
    public DeploymentPageResponse page(
            String project,
            UUID before,
            int limit
    ) {
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new InvalidQueryException(
                    "limit must be from 1 to " + MAX_PAGE_SIZE
            );
        }
        if (project != null && !ResourceName.isValid(project)) {
            throw new InvalidQueryException(
                    "project must be a valid project name"
            );
        }

        StringBuilder sql = new StringBuilder(
                """
                SELECT d.id
                FROM deployments d
                JOIN releases r ON r.id = d.release_id
                JOIN applications a ON a.id = r.application_id
                JOIN projects p ON p.id = a.project_id
                WHERE TRUE
                """
        );
        List<Object> arguments = new ArrayList<>();

        if (project != null) {
            sql.append(" AND p.name = ?");
            arguments.add(project);
        }
        if (before != null) {
            Map<String, Object> last = jdbc.queryForList(
                    "SELECT created_at, id FROM deployments WHERE id = ?",
                    before
            ).stream().findFirst().orElseThrow(() ->
                    new InvalidQueryException(
                            "before must name a deployment"
                    ));
            sql.append(" AND (d.created_at, d.id) < (?, ?)");
            arguments.add(last.get("created_at"));
            arguments.add(last.get("id"));
        }

        // One more row shows whether another page follows.
        sql.append(" ORDER BY d.created_at DESC, d.id DESC LIMIT ?");
        arguments.add(limit + 1);

        List<UUID> found = jdbc.queryForList(
                sql.toString(),
                UUID.class,
                arguments.toArray()
        );
        List<UUID> page = found.subList(
                0,
                Math.min(limit, found.size())
        );

        List<DeploymentResponse> deployments = new ArrayList<>();
        for (UUID deploymentId : page) {
            deployments.add(queries.get(deploymentId));
        }

        return new DeploymentPageResponse(
                deployments,
                found.size() > limit ? page.getLast() : null
        );
    }

    /**
     * The newest entries of a deployment's activity, at most
     * limit.
     */
    public DeploymentActivityResponse activity(
            UUID deploymentId,
            int limit
    ) {
        if (limit < 1 || limit > MAX_ACTIVITY) {
            throw new InvalidQueryException(
                    "limit must be from 1 to " + MAX_ACTIVITY
            );
        }

        Map<String, Object> deployment = jdbc.queryForList(
                """
                SELECT w.id AS workload_id, r.application_id
                FROM deployments d
                JOIN releases r ON r.id = d.release_id
                JOIN workloads w ON w.deployment_id = d.id
                WHERE d.id = ?
                """,
                deploymentId
        ).stream().findFirst().orElseThrow(() ->
                new DeploymentOperationException(
                        DeploymentOperationException.Reason
                                .DEPLOYMENT_NOT_FOUND
                ));
        UUID workloadId = (UUID) deployment.get("workload_id");
        UUID applicationId = (UUID) deployment.get("application_id");

        List<Entry> entries = new ArrayList<>();

        entries.addAll(jdbc.query(
                """
                SELECT release_number, image, created_at
                FROM releases
                WHERE application_id = ?
                ORDER BY created_at DESC, release_number DESC
                LIMIT ?
                """,
                (rows, number) -> Entry.release(
                        rows.getTimestamp("created_at").toInstant(),
                        rows.getInt("release_number"),
                        rows.getString("image")
                ),
                applicationId,
                limit
        ));

        entries.addAll(jdbc.query(
                """
                SELECT c.id, c.command_type, c.status, c.attempt_count,
                       c.created_at, c.completed_at,
                       (SELECT a.error_code
                        FROM command_attempts a
                        WHERE a.command_id = c.id
                        ORDER BY a.attempt_number DESC
                        LIMIT 1) AS error_code
                FROM commands c
                WHERE c.workload_id = ?
                ORDER BY c.created_at DESC, c.id DESC
                LIMIT ?
                """,
                (rows, number) -> Entry.command(
                        rows.getTimestamp("created_at").toInstant(),
                        rows.getObject("id", UUID.class),
                        CommandType.valueOf(rows.getString("command_type")),
                        CommandStatus.valueOf(rows.getString("status")),
                        rows.getInt("attempt_count"),
                        rows.getString("error_code"),
                        instant(rows.getTimestamp("completed_at"))
                ),
                workloadId,
                limit
        ));

        entries.addAll(jdbc.query(
                """
                SELECT observed_state, source, exit_code, recorded_at
                FROM workload_events
                WHERE workload_id = ?
                ORDER BY id DESC
                LIMIT ?
                """,
                (rows, number) -> Entry.state(
                        rows.getTimestamp("recorded_at").toInstant(),
                        WorkloadState.valueOf(
                                rows.getString("observed_state")
                        ),
                        WorkloadEventSource.valueOf(
                                rows.getString("source")
                        ),
                        rows.getObject("exit_code", Integer.class)
                ),
                workloadId,
                limit
        ));

        entries.sort(NEWEST_FIRST);

        return new DeploymentActivityResponse(
                deploymentId,
                entries.subList(0, Math.min(limit, entries.size()))
        );
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
