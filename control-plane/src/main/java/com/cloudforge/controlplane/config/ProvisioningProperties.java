package com.cloudforge.controlplane.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Managed databases.
 *
 * @param enabled                whether new databases are accepted;
 *                               existing ones can always be read
 * @param maxDatabasesPerProject databases of a project that are not
 *                               deleted
 */
@Validated
@ConfigurationProperties(prefix = "cloudforge.provisioning")
public record ProvisioningProperties(

        boolean enabled,

        @Min(1)
        @Max(1000)
        int maxDatabasesPerProject

) {
}
