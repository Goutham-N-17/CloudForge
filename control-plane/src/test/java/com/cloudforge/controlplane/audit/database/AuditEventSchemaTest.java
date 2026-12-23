package com.cloudforge.controlplane.audit.database;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The rules of V8 hold even for a writer that skips the service.
 */
@SpringBootTest
@ActiveProfiles("test")
class AuditEventSchemaTest {

    private final String project = "audit-schema-" + UUID.randomUUID()
            .toString().substring(0, 8);

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void removeEvents() {
        jdbc.update("DELETE FROM audit_events WHERE project_name = ?", project);
    }

    @Test
    void shouldAcceptTheEventsTheServiceWrites() {

        assertThatCode(() -> insert("request-0001", "OPERATOR", null,
                project, "DATABASE_CREATE", "SUCCEEDED", null))
                .doesNotThrowAnyException();
        assertThatCode(() -> insert("request-0002", "PROJECT_TOKEN",
                UUID.randomUUID(), project, "DATABASE_DELETE", "DENIED",
                "ACCESS_DENIED"))
                .doesNotThrowAnyException();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_events WHERE project_name = ?",
                Long.class,
                project
        )).isEqualTo(2);
    }

    @Test
    void shouldRefuseAnActorThatDoesNotMatchItsType() {
        refused("request-0003", "OPERATOR", UUID.randomUUID(), project,
                "DATABASE_CREATE", "SUCCEEDED", null);
        refused("request-0004", "PROJECT_TOKEN", null, project,
                "DATABASE_CREATE", "SUCCEEDED", null);
        refused("request-0005", "NODE", null, project,
                "DATABASE_CREATE", "SUCCEEDED", null);
    }

    @Test
    void shouldRefuseAReasonThatDoesNotMatchTheOutcome() {
        refused("request-0006", "OPERATOR", null, project,
                "DATABASE_CREATE", "SUCCEEDED", "ACCESS_DENIED");
        refused("request-0007", "OPERATOR", null, project,
                "DATABASE_CREATE", "FAILED", null);
        refused("request-0008", "OPERATOR", null, project,
                "DATABASE_CREATE", "FAILED", "free text reason");
        refused("request-0009", "OPERATOR", null, project,
                "DATABASE_CREATE", "UNKNOWN", "ACCESS_DENIED");
    }

    @Test
    void shouldRefuseUnknownActionsMalformedProjectsAndRequestIds() {
        refused("request-0010", "OPERATOR", null, project,
                "DATABASE_READ", "SUCCEEDED", null);
        refused("request-0011", "OPERATOR", null, "Not_A_Project",
                "DATABASE_CREATE", "SUCCEEDED", null);
        refused("bad id\nline", "OPERATOR", null, project,
                "DATABASE_CREATE", "SUCCEEDED", null);
        refused("short", "OPERATOR", null, project,
                "DATABASE_CREATE", "SUCCEEDED", null);
    }

    private void refused(
            String requestId, String actorType, UUID actorId,
            String projectName, String action, String outcome, String reason
    ) {
        assertThatThrownBy(() -> insert(requestId, actorType, actorId,
                projectName, action, outcome, reason))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void insert(
            String requestId, String actorType, UUID actorId,
            String projectName, String action, String outcome, String reason
    ) {
        jdbc.update(
                """
                INSERT INTO audit_events (
                    id, occurred_at, request_id, actor_type, actor_id,
                    project_name, action, resource_id, outcome, reason
                ) VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?)
                """,
                UUID.randomUUID(),
                Timestamp.from(Instant.now()),
                requestId,
                actorType,
                actorId,
                projectName,
                action,
                outcome,
                reason
        );
    }
}
