package com.cloudforge.controlplane.command.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration for bounded background command recovery.
 */
@Component
@ConfigurationProperties(prefix = "cloudforge.command.recovery")
public class CommandRecoveryProperties {

    private boolean enabled = true;

    private long intervalMs = 5000;

    private long initialDelayMs = 5000;

    private int batchSize = 100;

    private int maxBatchesPerCycle = 10;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getIntervalMs() {
        return intervalMs;
    }

    public void setIntervalMs(long intervalMs) {

        if (intervalMs <= 0) {
            throw new IllegalArgumentException(
                    "Recovery interval must be positive"
            );
        }

        this.intervalMs = intervalMs;
    }

    public long getInitialDelayMs() {
        return initialDelayMs;
    }

    public void setInitialDelayMs(long initialDelayMs) {

        if (initialDelayMs < 0) {
            throw new IllegalArgumentException(
                    "Recovery initial delay cannot be negative"
            );
        }

        this.initialDelayMs = initialDelayMs;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {

        if (batchSize < 1 || batchSize > 1000) {
            throw new IllegalArgumentException(
                    "Recovery batch size must be between 1 and 1000"
            );
        }

        this.batchSize = batchSize;
    }

    public int getMaxBatchesPerCycle() {
        return maxBatchesPerCycle;
    }

    public void setMaxBatchesPerCycle(
            int maxBatchesPerCycle
    ) {

        if (maxBatchesPerCycle < 1
                || maxBatchesPerCycle > 100) {

            throw new IllegalArgumentException(
                    "Recovery maximum batches must be between 1 and 100"
            );
        }

        this.maxBatchesPerCycle = maxBatchesPerCycle;
    }
}