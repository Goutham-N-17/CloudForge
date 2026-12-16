package com.cloudforge.gateway.health;

import java.time.Duration;
import java.util.Objects;

/**
 * When a backend is probed and how many results change its state.
 *
 * @param interval          delay between the end of one probe round
 *                          and the start of the next
 * @param timeout           longest time a probe may take
 * @param failureThreshold  consecutive failures that make a backend
 *                          unhealthy
 * @param recoveryThreshold consecutive successes that make an
 *                          unhealthy backend healthy again
 */
public record HealthPolicy(
        Duration interval,
        Duration timeout,
        int failureThreshold,
        int recoveryThreshold
) {

    public static final int MAX_THRESHOLD = 10;

    public HealthPolicy {

        Objects.requireNonNull(interval, "Probe interval is required");
        Objects.requireNonNull(timeout, "Probe timeout is required");

        if (interval.isNegative() || interval.isZero()) {
            throw new IllegalArgumentException("Probe interval must be positive");
        }
        if (timeout.isNegative() || timeout.isZero() || timeout.compareTo(interval) > 0) {
            throw new IllegalArgumentException("Probe timeout must be positive and at most the interval");
        }
        if (failureThreshold < 1 || failureThreshold > MAX_THRESHOLD
                || recoveryThreshold < 1 || recoveryThreshold > MAX_THRESHOLD) {
            throw new IllegalArgumentException("Probe thresholds must be between 1 and " + MAX_THRESHOLD);
        }
    }
}
