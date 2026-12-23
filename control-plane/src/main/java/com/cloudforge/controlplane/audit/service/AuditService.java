package com.cloudforge.controlplane.audit.service;

import com.cloudforge.controlplane.audit.domain.AuditAction;
import com.cloudforge.controlplane.audit.domain.AuditActorType;
import com.cloudforge.controlplane.audit.domain.AuditEvent;
import com.cloudforge.controlplane.audit.domain.AuditOutcome;
import com.cloudforge.controlplane.audit.dto.AuditEventPageResponse;
import com.cloudforge.controlplane.audit.dto.AuditEventResponse;
import com.cloudforge.controlplane.audit.exception.InvalidAuditQueryException;
import com.cloudforge.controlplane.deployment.entity.ResourceName;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Stores audit events, pages through them and deletes them after
 * their retention.
 *
 * Every event is also written to the log category cloudforge.audit,
 * apart from the debug and error logging of the application. An
 * event is stored in its own transaction after the request was
 * answered: a failure to store it is logged and counted and never
 * changes the answer.
 */
@Service
public class AuditService {

    /** Most events of one page. */
    public static final int MAX_PAGE_SIZE = 200;

    public static final String EVENTS = "cloudforge.audit.events";

    public static final String WRITE_FAILURES =
            "cloudforge.audit.write.failures";

    private static final Logger AUDIT =
            LoggerFactory.getLogger("cloudforge.audit");

    private static final Logger LOGGER =
            LoggerFactory.getLogger(AuditService.class);

    private static final String COLUMNS = """
            id, occurred_at, request_id, actor_type, actor_id,
            project_name, action, resource_id, outcome, reason
            """;

    private static final RowMapper<AuditEventResponse> ROW =
            (rs, row) -> new AuditEventResponse(
                    rs.getObject("id", UUID.class),
                    rs.getTimestamp("occurred_at").toInstant(),
                    rs.getString("request_id"),
                    AuditActorType.valueOf(rs.getString("actor_type")),
                    rs.getObject("actor_id", UUID.class),
                    rs.getString("project_name"),
                    AuditAction.valueOf(rs.getString("action")),
                    rs.getObject("resource_id", UUID.class),
                    AuditOutcome.valueOf(rs.getString("outcome")),
                    rs.getString("reason")
            );

    private final JdbcTemplate jdbc;

    private final TransactionTemplate ownTransaction;

    private final Map<AuditOutcome, Counter> stored =
            new EnumMap<>(AuditOutcome.class);

    private final Counter failures;

    public AuditService(
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            MeterRegistry registry
    ) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.ownTransaction = new TransactionTemplate(transactionManager);
        this.ownTransaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );
        this.ownTransaction.setTimeout(10);

        for (AuditOutcome outcome : AuditOutcome.values()) {
            stored.put(
                    outcome,
                    Counter.builder(EVENTS)
                            .description("Audit events stored")
                            .tag("outcome", outcome.name().toLowerCase())
                            .register(registry)
            );
        }
        failures = Counter.builder(WRITE_FAILURES)
                .description("Audit events that could not be stored")
                .register(registry);
    }

    /**
     * Logs and stores one event. Never throws for a database
     * failure.
     *
     * @return whether the event was stored
     */
    public boolean record(AuditEvent event) {

        AUDIT.info(
                "action={} outcome={} reason={} project={} actorType={}"
                        + " actorId={} resourceId={} eventId={}",
                event.action(),
                event.outcome(),
                event.reason(),
                event.project(),
                event.actorType(),
                event.actorId(),
                event.resourceId(),
                event.id()
        );

        try {
            ownTransaction.executeWithoutResult(status -> jdbc.update(
                    "INSERT INTO audit_events (" + COLUMNS + ")"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    event.id(),
                    Timestamp.from(event.occurredAt()),
                    event.requestId(),
                    event.actorType().name(),
                    event.actorId(),
                    event.project(),
                    event.action().name(),
                    event.resourceId(),
                    event.outcome().name(),
                    event.reason()
            ));
        } catch (DataAccessException | TransactionException exception) {
            failures.increment();
            LOGGER.error(
                    "Audit event {} was not stored: {}",
                    event.id(),
                    exception.getClass().getSimpleName()
            );
            return false;
        }

        stored.get(event.outcome()).increment();
        return true;
    }

    /**
     * Returns events from the newest, optionally of one project.
     *
     * @param before ID of the last event of the previous page, or
     *               null for the first page
     */
    public AuditEventPageResponse page(
            String project,
            UUID before,
            int limit
    ) {
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new InvalidAuditQueryException(
                    "limit must be from 1 to " + MAX_PAGE_SIZE
            );
        }
        if (project != null && !ResourceName.isValid(project)) {
            throw new InvalidAuditQueryException(
                    "project must be a valid project name"
            );
        }

        StringBuilder sql = new StringBuilder(
                "SELECT " + COLUMNS + " FROM audit_events WHERE TRUE"
        );
        List<Object> arguments = new ArrayList<>();

        if (project != null) {
            sql.append(" AND project_name = ?");
            arguments.add(project);
        }
        if (before != null) {
            Map<String, Object> last = ownTransaction.execute(status ->
                    jdbc.queryForList(
                            "SELECT occurred_at, id FROM audit_events"
                                    + " WHERE id = ?",
                            before
                    ).stream().findFirst().orElse(null)
            );
            if (last == null) {
                throw new InvalidAuditQueryException(
                        "before must name an audit event"
                );
            }
            sql.append(" AND (occurred_at, id) < (?, ?)");
            arguments.add(last.get("occurred_at"));
            arguments.add(last.get("id"));
        }

        // One more row shows whether another page follows.
        sql.append(" ORDER BY occurred_at DESC, id DESC LIMIT ?");
        arguments.add(limit + 1);

        List<AuditEventResponse> found = jdbc.query(
                sql.toString(),
                ROW,
                arguments.toArray()
        );
        List<AuditEventResponse> page = found.subList(
                0,
                Math.min(limit, found.size())
        );

        return new AuditEventPageResponse(
                page,
                found.size() > limit ? page.getLast().id() : null
        );
    }

    /**
     * Deletes up to batchSize of the oldest events that occurred
     * before the cutoff.
     *
     * @return the number of deleted events
     */
    public int deleteBefore(Instant cutoff, int batchSize) {

        Objects.requireNonNull(cutoff, "cutoff");

        Integer deleted = ownTransaction.execute(status -> jdbc.update(
                """
                DELETE FROM audit_events
                WHERE id IN (
                    SELECT id FROM audit_events
                    WHERE occurred_at < ?
                    ORDER BY occurred_at, id
                    LIMIT ?
                )
                """,
                Timestamp.from(cutoff),
                batchSize
        ));

        return deleted == null ? 0 : deleted;
    }
}
