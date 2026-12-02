
package com.cloudforge.controlplane.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;


@Validated
@ConfigurationProperties(
        prefix = "cloudforge.node.metric-retention"
)
public record MetricRetentionProperties(

        @NotNull
        Boolean enabled,

        @Min(1)
        @Max(365)
        int retentionDays,

        @Min(1000)
        @Max(86400000)
        long intervalMs,

        @Min(1)
        @Max(10000)
        int batchSize,

        @Min(1)
        @Max(100)
        int maxBatchesPerRun,

        @Min(0)
        @Max(86400000)
        long initialDelayMs

) {

    public Duration retentionPeriod() {

        return Duration.ofDays(retentionDays);
    }


    public Duration interval() {

        return Duration.ofMillis(intervalMs);
    }


    public Duration initialDelay() {

        return Duration.ofMillis(initialDelayMs);
    }
}
