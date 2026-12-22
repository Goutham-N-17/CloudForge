package com.cloudforge.controlplane.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Operational metrics.
 *
 * @param tokenHash      SHA-256 of the monitoring token in lowercase
 *                       hexadecimal, or empty to refuse all requests
 * @param stateEnabled   whether the state of the platform is sampled
 *                       from the database on a schedule
 * @param stateRefreshMs time between two samples of the state
 */
@Validated
@ConfigurationProperties(prefix = "cloudforge.monitoring")
public record MonitoringProperties(

        @NotNull
        @Pattern(regexp = "|[0-9a-f]{64}")
        String tokenHash,

        boolean stateEnabled,

        @Min(1000)
        @Max(3_600_000)
        long stateRefreshMs

) {
}
