package com.cloudforge.controlplane.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Retention of the audit events.
 *
 * @param retentionEnabled whether old events are deleted
 * @param retentionDays age after which an event is deleted
 * @param retentionIntervalMs pause between two deletion runs
 * @param batchSize most events deleted in one transaction
 */
@Validated
@ConfigurationProperties(prefix = "cloudforge.audit")
public record AuditProperties(
        boolean retentionEnabled,
        @Min(1) @Max(3650) int retentionDays,
        @Min(1_000) @Max(86_400_000) long retentionIntervalMs,
        @Min(1) @Max(10_000) int batchSize
) {

    public Duration retention() {
        return Duration.ofDays(retentionDays);
    }
}
