package com.cloudforge.controlplane.overview.service;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.exception.InvalidQueryException;
import com.cloudforge.controlplane.overview.dto.OverviewResponse;
import com.cloudforge.controlplane.overview.dto.OverviewResponse.Alert;
import com.cloudforge.controlplane.overview.dto.OverviewResponse.AlertKind;
import com.cloudforge.controlplane.overview.dto.OverviewResponse.DailyCommands;
import com.cloudforge.controlplane.overview.dto.OverviewResponse.DatabaseCounts;
import com.cloudforge.controlplane.overview.dto.OverviewResponse.DeploymentCounts;
import com.cloudforge.controlplane.overview.dto.OverviewResponse.NodeCapacity;
import com.cloudforge.controlplane.overview.dto.OverviewResponse.NodeCounts;
import com.cloudforge.controlplane.overview.dto.OverviewResponse.Severity;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Counts, capacity, daily commands and alerts of the platform,
 * read in one transaction.
 */
@Service
@Transactional(readOnly = true)
public class OverviewService {

    public static final int MAX_DAYS = 90;

    /** Alerts returned; alertsTotal counts the rest too. */
    public static final int MAX_ALERTS = 50;

    /** Nodes in the capacity list, in name order. */
    public static final int MAX_CAPACITY_NODES = 100;

    /** Alerts read from each source. */
    private static final int ALERTS_PER_SOURCE = 200;

    private static final Duration FAILED_COMMAND_WINDOW =
            Duration.ofHours(24);

    /**
     * Time the Agent has to report a workload it started; it
     * reports every 15 seconds by default.
     */
    public static final Duration REPORT_GRACE = Duration.ofMinutes(2);

    private static final Comparator<Alert> ERRORS_THEN_NEWEST =
            Comparator.comparing(Alert::severity)
                    .thenComparing(
                            Alert::since,
                            Comparator.reverseOrder()
                    );

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public OverviewService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * The overview with the commands of the last days, today
     * included.
     */
    public OverviewResponse overview(int days) {
        if (days < 1 || days > MAX_DAYS) {
            throw new InvalidQueryException(
                    "days must be from 1 to " + MAX_DAYS
            );
        }

        Instant now = clock.instant();
        LocalDate from = LocalDate.ofInstant(now, ZoneOffset.UTC)
                .minusDays(days - 1L);

        List<Alert> alerts = alerts(now);
        alerts.sort(ERRORS_THEN_NEWEST);

        return new OverviewResponse(
                now,
                from,
                nodeCounts(),
                deploymentCounts(),
                count("SELECT COUNT(*) FROM projects"),
                databaseCounts(),
                capacity(),
                commandsPerDay(from),
                alerts.subList(0, Math.min(MAX_ALERTS, alerts.size())),
                alerts.size()
        );
    }

    private NodeCounts nodeCounts() {
        return jdbc.queryForObject(
                """
                SELECT COUNT(*) AS total,
                       COUNT(*) FILTER (WHERE status = 'READY') AS ready,
                       COUNT(*) FILTER (WHERE status = 'SUSPECT') AS suspect,
                       COUNT(*) FILTER (WHERE status = 'UNREACHABLE')
                           AS unreachable
                FROM nodes
                WHERE status <> 'REMOVED'
                """,
                (rows, number) -> {
                    long total = rows.getLong("total");
                    long ready = rows.getLong("ready");
                    long suspect = rows.getLong("suspect");
                    long unreachable = rows.getLong("unreachable");
                    return new NodeCounts(
                            total,
                            ready,
                            suspect,
                            unreachable,
                            total - ready - suspect - unreachable
                    );
                }
        );
    }

    private DeploymentCounts deploymentCounts() {
        return jdbc.queryForObject(
                """
                SELECT COUNT(*) AS total,
                       COUNT(*) FILTER (
                           WHERE desired_state = 'RUNNING'
                             AND observed_state = 'RUNNING') AS running,
                       COUNT(*) FILTER (
                           WHERE desired_state = 'RUNNING'
                             AND observed_state IS DISTINCT FROM 'RUNNING')
                           AS not_running,
                       COUNT(*) FILTER (WHERE desired_state = 'STOPPED')
                           AS stopped
                FROM workloads
                """,
                (rows, number) -> new DeploymentCounts(
                        rows.getLong("total"),
                        rows.getLong("running"),
                        rows.getLong("not_running"),
                        rows.getLong("stopped")
                )
        );
    }

    private DatabaseCounts databaseCounts() {
        return jdbc.queryForObject(
                """
                SELECT COUNT(*) AS total,
                       COUNT(*) FILTER (WHERE status = 'READY') AS ready,
                       COUNT(*) FILTER (WHERE status = 'FAILED') AS failed
                FROM managed_databases
                WHERE status <> 'DELETED'
                """,
                (rows, number) -> new DatabaseCounts(
                        rows.getLong("total"),
                        rows.getLong("ready"),
                        rows.getLong("failed")
                )
        );
    }

    private List<NodeCapacity> capacity() {
        return jdbc.query(
                """
                SELECT n.id, n.node_name, n.status,
                       n.cpu_capacity_millicores, n.memory_capacity_mib,
                       COALESCE(SUM(r.cpu_millicores), 0) AS cpu_reserved,
                       COALESCE(SUM(r.memory_mib), 0) AS memory_reserved
                FROM nodes n
                LEFT JOIN resource_reservations r
                       ON r.node_id = n.id AND r.status = 'ACTIVE'
                WHERE n.status <> 'REMOVED'
                GROUP BY n.id
                ORDER BY n.node_name
                LIMIT ?
                """,
                (rows, number) -> new NodeCapacity(
                        rows.getObject("id", UUID.class),
                        rows.getString("node_name"),
                        NodeStatus.valueOf(rows.getString("status")),
                        rows.getInt("cpu_capacity_millicores"),
                        rows.getLong("cpu_reserved"),
                        rows.getLong("memory_capacity_mib"),
                        rows.getLong("memory_reserved")
                ),
                MAX_CAPACITY_NODES
        );
    }

    private List<DailyCommands> commandsPerDay(LocalDate from) {
        return jdbc.query(
                """
                SELECT (created_at AT TIME ZONE 'UTC')::date AS day,
                       command_type,
                       COUNT(*) AS commands
                FROM commands
                WHERE created_at >= ?
                GROUP BY 1, 2
                ORDER BY 1, 2
                """,
                (rows, number) -> new DailyCommands(
                        rows.getObject("day", LocalDate.class),
                        CommandType.valueOf(rows.getString("command_type")),
                        rows.getLong("commands")
                ),
                Timestamp.from(from.atStartOfDay(ZoneOffset.UTC).toInstant())
        );
    }

    private List<Alert> alerts(Instant now) {
        List<Alert> alerts = new ArrayList<>();

        alerts.addAll(jdbc.query(
                """
                SELECT id, node_name, status, reconciliation_required,
                       COALESCE(status_changed_at, updated_at) AS since
                FROM nodes
                WHERE status IN ('UNREACHABLE', 'SUSPECT')
                   OR (status = 'READY' AND reconciliation_required)
                ORDER BY since DESC
                LIMIT ?
                """,
                (rows, number) -> {
                    String status = rows.getString("status");
                    AlertKind kind = switch (status) {
                        case "UNREACHABLE" -> AlertKind.NODE_UNREACHABLE;
                        case "SUSPECT" -> AlertKind.NODE_SUSPECT;
                        default -> AlertKind.NODE_RECONCILIATION_REQUIRED;
                    };
                    return new Alert(
                            kind == AlertKind.NODE_UNREACHABLE
                                    ? Severity.ERROR
                                    : Severity.WARNING,
                            kind,
                            rows.getObject("id", UUID.class),
                            rows.getString("node_name"),
                            rows.getTimestamp("since").toInstant()
                    );
                },
                ALERTS_PER_SOURCE
        ));

        // A workload whose start or restart is still active, or
        // succeeded within the grace and was not reported since, is
        // not an alert yet: only a status report or an inventory of
        // the Agent sets the observed state.
        alerts.addAll(jdbc.query(
                """
                SELECT d.id, p.name || '/' || a.name AS subject,
                       COALESCE(w.observed_at, w.updated_at) AS since
                FROM workloads w
                JOIN deployments d ON d.id = w.deployment_id
                JOIN releases r ON r.id = d.release_id
                JOIN applications a ON a.id = r.application_id
                JOIN projects p ON p.id = a.project_id
                WHERE w.desired_state = 'RUNNING'
                  AND w.observed_state IS DISTINCT FROM 'RUNNING'
                  AND NOT EXISTS (
                      SELECT 1 FROM commands c
                      WHERE c.workload_id = w.id
                        AND c.status IN ('PENDING', 'CLAIMED', 'RECONCILING'))
                  AND NOT EXISTS (
                      SELECT 1 FROM commands c
                      WHERE c.workload_id = w.id
                        AND c.status = 'SUCCEEDED'
                        AND c.command_type IN (
                            'WORKLOAD_START', 'WORKLOAD_RESTART')
                        AND c.completed_at >= ?
                        AND (w.observed_at IS NULL
                             OR c.completed_at > w.observed_at))
                ORDER BY since DESC
                LIMIT ?
                """,
                (rows, number) -> new Alert(
                        Severity.ERROR,
                        AlertKind.WORKLOAD_NOT_RUNNING,
                        rows.getObject("id", UUID.class),
                        rows.getString("subject"),
                        rows.getTimestamp("since").toInstant()
                ),
                Timestamp.from(now.minus(REPORT_GRACE)),
                ALERTS_PER_SOURCE
        ));

        alerts.addAll(jdbc.query(
                """
                SELECT c.id,
                       COALESCE(p.name || '/' || a.name, n.node_name)
                           AS subject,
                       COALESCE(c.completed_at, c.updated_at) AS since
                FROM commands c
                JOIN nodes n ON n.id = c.node_id
                LEFT JOIN workloads w ON w.id = c.workload_id
                LEFT JOIN deployments d ON d.id = w.deployment_id
                LEFT JOIN releases r ON r.id = d.release_id
                LEFT JOIN applications a ON a.id = r.application_id
                LEFT JOIN projects p ON p.id = a.project_id
                WHERE c.status IN ('FAILED', 'EXPIRED')
                  AND COALESCE(c.completed_at, c.updated_at) >= ?
                ORDER BY since DESC
                LIMIT ?
                """,
                (rows, number) -> new Alert(
                        Severity.WARNING,
                        AlertKind.COMMAND_FAILED,
                        rows.getObject("id", UUID.class),
                        rows.getString("subject"),
                        rows.getTimestamp("since").toInstant()
                ),
                Timestamp.from(now.minus(FAILED_COMMAND_WINDOW)),
                ALERTS_PER_SOURCE
        ));

        alerts.addAll(jdbc.query(
                """
                SELECT m.id, p.name || '/' || m.name AS subject,
                       m.updated_at AS since
                FROM managed_databases m
                JOIN projects p ON p.id = m.project_id
                WHERE m.status = 'FAILED'
                ORDER BY since DESC
                LIMIT ?
                """,
                (rows, number) -> new Alert(
                        Severity.ERROR,
                        AlertKind.DATABASE_FAILED,
                        rows.getObject("id", UUID.class),
                        rows.getString("subject"),
                        rows.getTimestamp("since").toInstant()
                ),
                ALERTS_PER_SOURCE
        ));

        return alerts;
    }

    private long count(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }
}
