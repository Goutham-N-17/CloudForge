
package com.cloudforge.controlplane.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;


@Validated
@ConfigurationProperties(
        prefix = "cloudforge.node.health-monitor"
)
public record HealthMonitorProperties(

        @NotNull
        Boolean enabled,

        @Min(1000)
        @Max(60000)
        int intervalMs,

        @Min(1)
        @Max(1000)
        int batchSize,

        @Min(1)
        @Max(100)
        int maxBatchesPerRun,

        @Min(0)
        @Max(60000)
        int initialDelayMs

) {

    public Duration interval() {

        return Duration.ofMillis(intervalMs);
    }


    public Duration initialDelay() {

        return Duration.ofMillis(initialDelayMs);
    }
}
