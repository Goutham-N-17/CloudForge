package com.cloudforge.controlplane.audit.service;

import com.cloudforge.controlplane.audit.domain.AuditAction;
import com.cloudforge.controlplane.audit.domain.AuditActorType;
import com.cloudforge.controlplane.audit.domain.AuditEvent;
import com.cloudforge.controlplane.audit.domain.AuditOutcome;
import com.cloudforge.controlplane.audit.exception.InvalidAuditQueryException;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuditServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    private final PlatformTransactionManager transactions =
            mock(PlatformTransactionManager.class);

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private final AuditService audit;

    AuditServiceTest() {
        when(transactions.getTransaction(any()))
                .thenReturn(new SimpleTransactionStatus());
        audit = new AuditService(jdbc, transactions, registry);
    }

    @Test
    void shouldCountStoredEventsByOutcome() {

        assertThat(audit.record(event(AuditOutcome.DENIED, "ACCESS_DENIED")))
                .isTrue();

        assertThat(count("denied")).isEqualTo(1.0);
        assertThat(count("succeeded")).isZero();
        assertThat(count("failed")).isZero();
        assertThat(registry.get(AuditService.WRITE_FAILURES).counter().count())
                .isZero();
    }

    @Test
    void shouldCountButNotThrowWhenTheEventCannotBeStored() {

        when(jdbc.update(anyString(), any(Object[].class)))
                .thenThrow(new DataAccessResourceFailureException("down"));

        assertThat(audit.record(event(AuditOutcome.SUCCEEDED, null)))
                .isFalse();

        assertThat(registry.get(AuditService.WRITE_FAILURES).counter().count())
                .isEqualTo(1.0);
        assertThat(count("succeeded")).isZero();
    }

    @Test
    void shouldRefuseQueriesOutsideTheRules() {

        assertThatThrownBy(() -> audit.page(null, null, 0))
                .isInstanceOf(InvalidAuditQueryException.class)
                .hasMessage("limit must be from 1 to 200");
        assertThatThrownBy(() -> audit.page(null, null, 201))
                .isInstanceOf(InvalidAuditQueryException.class);
        assertThatThrownBy(() -> audit.page("Bad Name", null, 10))
                .isInstanceOf(InvalidAuditQueryException.class)
                .hasMessage("project must be a valid project name");
    }

    @Test
    void shouldRefuseInconsistentEvents() {

        assertThatThrownBy(() -> new AuditEvent(
                UUID.randomUUID(), Instant.EPOCH, "request-0001",
                AuditActorType.OPERATOR, UUID.randomUUID(), "shop",
                AuditAction.DATABASE_CREATE, null,
                AuditOutcome.SUCCEEDED, null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditEvent(
                UUID.randomUUID(), Instant.EPOCH, "request-0001",
                AuditActorType.PROJECT_TOKEN, null, "shop",
                AuditAction.DATABASE_CREATE, null,
                AuditOutcome.SUCCEEDED, null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditEvent(
                UUID.randomUUID(), Instant.EPOCH, "request-0001",
                AuditActorType.OPERATOR, null, "shop",
                AuditAction.DATABASE_CREATE, null,
                AuditOutcome.FAILED, null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditEvent(
                UUID.randomUUID(), Instant.EPOCH, "request-0001",
                AuditActorType.OPERATOR, null, "shop",
                AuditAction.DATABASE_CREATE, null,
                AuditOutcome.SUCCEEDED, "ACCESS_DENIED"
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private double count(String outcome) {
        return registry.get(AuditService.EVENTS)
                .tag("outcome", outcome)
                .counter()
                .count();
    }

    private static AuditEvent event(AuditOutcome outcome, String reason) {
        return new AuditEvent(
                UUID.randomUUID(),
                Instant.parse("2026-12-23T10:00:00Z"),
                "request-0001",
                AuditActorType.OPERATOR,
                null,
                "shop",
                AuditAction.DATABASE_CREATE,
                null,
                outcome,
                reason
        );
    }
}
