
package com.cloudforge.controlplane.node.service;

import com.cloudforge.controlplane.config.NodeProperties;
import com.cloudforge.controlplane.node.entity.NodeMetric;
import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

@Component
public final class MetricSamplingPolicy {

    private final Duration sampleInterval;

    public MetricSamplingPolicy(
            NodeProperties nodeProperties
    ) {

        Objects.requireNonNull(
                nodeProperties,
                "Node properties are required"
        );

        this.sampleInterval =
                nodeProperties.metricsSampleInterval();

        if (sampleInterval.isZero()
                || sampleInterval.isNegative()) {

            throw new IllegalArgumentException(
                    "Metric sampling interval must be positive"
            );
        }
    }

    public boolean shouldSample(
            long registrationEpoch,
            Instant receivedAt,
            Optional<NodeMetric> latestMetric
    ) {

        if (registrationEpoch <= 0) {

            throw new NodeHeartbeatException(
                    NodeHeartbeatException.Reason
                            .INVALID_REQUEST
            );
        }

        if (receivedAt == null) {

            throw invalidTimestamp();
        }

        Objects.requireNonNull(
                latestMetric,
                "Latest metric result is required"
        );

        if (latestMetric.isEmpty()) {

            return true;
        }

        NodeMetric previous = latestMetric.get();

        Instant previousSampleTime =
                previous.getSampledAt();

        if (receivedAt.isBefore(previousSampleTime)) {

            throw invalidTimestamp();
        }

        if (previous.getRegistrationEpoch()
                > registrationEpoch) {

            throw new IllegalStateException(
                    "Stored metric epoch exceeds node epoch"
            );
        }

        if (previous.getRegistrationEpoch()
                < registrationEpoch) {

            return true;
        }

        Duration elapsed = Duration.between(
                previousSampleTime,
                receivedAt
        );

        return elapsed.compareTo(sampleInterval) >= 0;
    }

    private NodeHeartbeatException invalidTimestamp() {

        return new NodeHeartbeatException(
                NodeHeartbeatException.Reason
                        .INVALID_TIMESTAMP
        );
    }
}
