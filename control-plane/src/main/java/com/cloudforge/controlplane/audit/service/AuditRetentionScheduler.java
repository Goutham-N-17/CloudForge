package com.cloudforge.controlplane.audit.service;

import com.cloudforge.controlplane.config.AuditProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Deletes audit events older than the retention, in batches.
 */
@Component
@ConditionalOnProperty(
        prefix = "cloudforge.audit",
        name = "retention-enabled",
        havingValue = "true"
)
public class AuditRetentionScheduler {

    /** Most batches of one run, so a backlog cannot hold the thread. */
    static final int MAX_BATCHES = 100;

    private static final Logger LOGGER =
            LoggerFactory.getLogger(AuditRetentionScheduler.class);

    private final AuditService audit;

    private final AuditProperties properties;

    private final Clock clock;

    public AuditRetentionScheduler(
            AuditService audit,
            AuditProperties properties,
            Clock clock
    ) {
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(
            scheduler = "auditTaskScheduler",
            fixedDelayString = "${cloudforge.audit.retention-interval-ms}",
            initialDelayString = "${cloudforge.audit.retention-interval-ms}"
    )
    public void scheduledRun() {
        runOnce();
    }

    /**
     * Deletes the events that are older than the retention.
     *
     * @return the number of deleted events, or -1 after a failure
     */
    public long runOnce() {

        Instant cutoff = clock.instant()
                .truncatedTo(ChronoUnit.MICROS)
                .minus(properties.retention());
        long deleted = 0;

        try {
            for (int batch = 0; batch < MAX_BATCHES; batch++) {
                int rows = audit.deleteBefore(cutoff, properties.batchSize());
                deleted += rows;
                if (rows < properties.batchSize()) {
                    break;
                }
            }
        } catch (DataAccessException | TransactionException exception) {
            LOGGER.warn(
                    "Audit retention stopped after {} events: {}",
                    deleted,
                    exception.getClass().getSimpleName()
            );
            return -1;
        }

        if (deleted > 0) {
            LOGGER.info(
                    "Audit retention deleted {} events before {}",
                    deleted,
                    cutoff
            );
        }
        return deleted;
    }
}
