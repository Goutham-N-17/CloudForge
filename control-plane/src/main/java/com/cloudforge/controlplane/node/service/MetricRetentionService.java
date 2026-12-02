
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.config.MetricRetentionProperties;
import com.cloudforge.controlplane.node.repository.NodeMetricRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Objects;


@Service
public class MetricRetentionService {

    private final NodeMetricRepository metricRepository;

    private final MetricRetentionProperties properties;

    private final Clock clock;


    public MetricRetentionService(
            NodeMetricRepository metricRepository,
            MetricRetentionProperties properties,
            Clock clock
    ) {

        this.metricRepository =
                Objects.requireNonNull(metricRepository);

        this.properties =
                Objects.requireNonNull(properties);

        this.clock =
                Objects.requireNonNull(clock);
    }


    public Instant calculateCutoff() {

        return clock.instant()
                .truncatedTo(ChronoUnit.MICROS)
                .minus(properties.retentionPeriod());
    }


    @Transactional(
            propagation = Propagation.REQUIRES_NEW
    )
    public int deleteExpiredBatch(
            Instant cutoff
    ) {

        Objects.requireNonNull(
                cutoff,
                "Retention cutoff is required"
        );

        Instant normalizedCutoff =
                cutoff.truncatedTo(ChronoUnit.MICROS);

        Instant maximumAllowedCutoff =
                calculateCutoff();

        if (
                normalizedCutoff.isAfter(
                        maximumAllowedCutoff
                )
        ) {

            throw new IllegalArgumentException(
                    "Cutoff exceeds the configured retention boundary"
            );
        }

        int batchSize = properties.batchSize();

        if (batchSize < 1 || batchSize > 10000) {

            throw new IllegalStateException(
                    "Invalid metric retention batch size"
            );
        }

        int deleted =
                metricRepository.deleteExpiredMetricsBatch(
                        normalizedCutoff,
                        batchSize
                );

        if (deleted < 0 || deleted > batchSize) {

            throw new IllegalStateException(
                    "Unexpected metric deletion count"
            );
        }

        return deleted;
    }
}
