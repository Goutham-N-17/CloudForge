package com.cloudforge.controlplane.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Storage of managed databases.
 *
 * @param capacityBytes     capacity that the databases of all
 *                          projects may reserve together; a
 *                          reservation, not a disk quota
 * @param measureIntervalMs time between two measurements of the
 *                          sizes of the databases
 */
@Validated
@ConfigurationProperties(prefix = "cloudforge.provisioning.storage")
public record StorageProperties(
        @Min(32L * 1024 * 1024)
        long capacityBytes,
        @Min(1000)
        @Max(86_400_000)
        long measureIntervalMs
) {
}
