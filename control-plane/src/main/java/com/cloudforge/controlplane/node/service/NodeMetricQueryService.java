package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.exception.InvalidQueryException;
import com.cloudforge.controlplane.node.dto.NodeMetricSeriesResponse;
import com.cloudforge.controlplane.node.exception.NodeQueryException;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Reads the stored resource samples of a node for charts.
 */
@Service
@Transactional(readOnly = true)
public class NodeMetricQueryService {

    /** Longest window: the default metric retention of 7 days. */
    public static final int MAX_MINUTES = 7 * 24 * 60;

    public static final int MAX_SAMPLES = 2000;

    private static final RowMapper<NodeMetricSeriesResponse.Sample> ROW =
            (rows, number) -> new NodeMetricSeriesResponse.Sample(
                    rows.getTimestamp("sampled_at").toInstant(),
                    rows.getDouble("cpu_usage_percent"),
                    rows.getInt("cpu_capacity_millicores"),
                    rows.getLong("memory_used_mib"),
                    rows.getLong("memory_capacity_mib"),
                    rows.getObject("disk_free_mib", Long.class),
                    rows.getObject("disk_capacity_mib", Long.class),
                    rows.getInt("running_workloads")
            );

    private final NodeRepository nodes;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public NodeMetricQueryService(
            NodeRepository nodes,
            JdbcTemplate jdbc,
            Clock clock
    ) {
        this.nodes = nodes;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * The newest samples of the last minutes, at most limit,
     * returned oldest first.
     */
    public NodeMetricSeriesResponse series(
            UUID nodeId,
            int minutes,
            int limit
    ) {
        if (minutes < 1 || minutes > MAX_MINUTES) {
            throw new InvalidQueryException(
                    "minutes must be from 1 to " + MAX_MINUTES
            );
        }
        if (limit < 1 || limit > MAX_SAMPLES) {
            throw new InvalidQueryException(
                    "limit must be from 1 to " + MAX_SAMPLES
            );
        }
        if (!nodes.existsById(nodeId)) {
            throw new NodeQueryException(
                    NodeQueryException.Reason.NODE_NOT_FOUND
            );
        }

        Instant to = clock.instant();
        Instant from = to.minus(Duration.ofMinutes(minutes));

        // The newest samples first, one more to detect a cut.
        List<NodeMetricSeriesResponse.Sample> found = jdbc.query(
                """
                SELECT sampled_at, cpu_usage_percent,
                       cpu_capacity_millicores, memory_used_mib,
                       memory_capacity_mib, disk_free_mib,
                       disk_capacity_mib, running_workloads
                FROM node_metrics
                WHERE node_id = ?
                  AND sampled_at >= ?
                  AND sampled_at <= ?
                ORDER BY sampled_at DESC, id DESC
                LIMIT ?
                """,
                ROW,
                nodeId,
                Timestamp.from(from),
                Timestamp.from(to),
                limit + 1
        );

        boolean truncated = found.size() > limit;
        List<NodeMetricSeriesResponse.Sample> samples =
                new ArrayList<>(found.subList(
                        0,
                        Math.min(limit, found.size())
                ));
        Collections.reverse(samples);

        return new NodeMetricSeriesResponse(
                nodeId,
                from,
                to,
                truncated,
                samples
        );
    }
}
