package com.cloudforge.controlplane.audit.service;

import com.cloudforge.controlplane.config.AuditProperties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Deletes only events older than the retention, in batches. The
 * events lie far in the past, so no other test's events are old
 * enough to be deleted.
 */
@SpringBootTest
@ActiveProfiles("test")
class AuditRetentionSchedulerTest {

    private static final Instant NOW = Instant.parse("2000-06-01T00:00:00Z");

    private final String project = "audit-retention-" + UUID.randomUUID()
            .toString().substring(0, 8);

    @Autowired
    private AuditService audit;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void removeEvents() {
        jdbc.update("DELETE FROM audit_events WHERE project_name = ?", project);
    }

    @Test
    void shouldDeleteOnlyEventsOlderThanTheRetentionInBatches() {

        for (int i = 0; i < 5; i++) {
            insert(NOW.minus(Duration.ofDays(31 + i)));
        }
        insert(NOW.minus(Duration.ofDays(29)));
        insert(NOW.minus(Duration.ofDays(1)));

        AuditRetentionScheduler retention = new AuditRetentionScheduler(
                audit,
                new AuditProperties(true, 30, 60_000, 2),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        assertThat(retention.runOnce()).isEqualTo(5);
        assertThat(remaining()).isEqualTo(2);
        assertThat(retention.runOnce()).isZero();
        assertThat(remaining()).isEqualTo(2);
    }

    private long remaining() {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_events WHERE project_name = ?",
                Long.class,
                project
        );
    }

    private void insert(Instant occurredAt) {
        jdbc.update(
                """
                INSERT INTO audit_events (
                    id, occurred_at, request_id, actor_type, actor_id,
                    project_name, action, resource_id, outcome, reason
                ) VALUES (?, ?, 'retention-test', 'OPERATOR', NULL, ?,
                          'DATABASE_CREATE', NULL, 'SUCCEEDED', NULL)
                """,
                UUID.randomUUID(),
                Timestamp.from(occurredAt),
                project
        );
    }
}
