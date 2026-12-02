
package com.cloudforge.controlplane.node.scheduler;

import com.cloudforge.controlplane.config.MetricRetentionProperties;
import com.cloudforge.controlplane.node.service.MetricRetentionService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;

@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "cloudforge.node.metric-retention", name = "enabled", havingValue = "true")
public class MetricRetentionScheduler {

    private static final Logger log = LoggerFactory.getLogger(
            MetricRetentionScheduler.class);

    private final MetricRetentionService retentionService;

    private final MetricRetentionProperties properties;

    public MetricRetentionScheduler(
            MetricRetentionService retentionService,
            MetricRetentionProperties properties) {

        this.retentionService = Objects.requireNonNull(retentionService);

        this.properties = Objects.requireNonNull(properties);
    }

    public record CleanupResult(

            Instant cutoff,

            int batches,

            long deletedRows,

            boolean batchLimitReached,

            boolean failed

    ) {
    }

    @Scheduled(scheduler = "metricRetentionTaskScheduler",

            fixedDelayString = "${cloudforge.node.metric-retention.interval-ms:3600000}",

            initialDelayString = "${cloudforge.node.metric-retention.initial-delay-ms:60000}")

    public void cleanupExpiredMetrics() {

        try {

            CleanupResult result = runOnce();

            if (result.failed()) {

                log.warn(
                        """
                                Metric retention cleanup incomplete: \
                                cutoff={}, batches={}, deletedRows={}
                                """,
                        result.cutoff(),
                        result.batches(),
                        result.deletedRows());

            } else if (result.deletedRows() > 0
                    || result.batchLimitReached()) {

                log.info(
                        """
                                Metric retention cleanup completed: \
                                cutoff={}, batches={}, deletedRows={}, \
                                batchLimitReached={}
                                """,
                        result.cutoff(),
                        result.batches(),
                        result.deletedRows(),
                        result.batchLimitReached());

            } else {

                log.debug(
                        "No expired node metrics found");
            }

        } catch (RuntimeException exception) {

            log.error(
                    "Metric retention execution failed: type={}",
                    exception.getClass().getSimpleName());
        }
    }

    public synchronized CleanupResult runOnce() {

        Instant cutoff = retentionService.calculateCutoff();

        int batches = 0;

        long deletedRows = 0;

        boolean batchLimitReached = false;

        boolean failed = false;

        while (batches < properties.maxBatchesPerRun()) {

            int deleted;

            try {

                deleted = retentionService.deleteExpiredBatch(
                        cutoff);

            } catch (RuntimeException exception) {

                failed = true;

                log.warn(
                        """
                                Metric retention batch failed: \
                                batch={}, type={}
                                """,
                        batches + 1,
                        exception.getClass().getSimpleName());

                break;
            }

            batches++;

            deletedRows += deleted;

            if (deleted < properties.batchSize()) {

                break;
            }

            if (batches == properties.maxBatchesPerRun()) {

                batchLimitReached = true;
            }
        }

        return new CleanupResult(
                cutoff,
                batches,
                deletedRows,
                batchLimitReached,
                failed);
    }
}
