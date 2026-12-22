package com.cloudforge.controlplane.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Managed databases.
 *
 * @param enabled                 whether new databases are accepted
 *                                and fulfilled; existing ones can
 *                                always be read
 * @param maxDatabasesPerProject  databases of a project that are not
 *                                deleted
 * @param maxAttempts             attempts before a request fails
 * @param operationTimeoutSeconds time after which another attempt may
 *                                take over an unfinished one
 * @param server                  the managed PostgreSQL instance
 */
@Validated
@ConfigurationProperties(prefix = "cloudforge.provisioning")
public record ProvisioningProperties(

        boolean enabled,

        @Min(1)
        @Max(1000)
        int maxDatabasesPerProject,

        @Min(1)
        @Max(100)
        int maxAttempts,

        @Min(60)
        @Max(3600)
        int operationTimeoutSeconds,

        @NotNull
        @Valid
        Server server

) {

    /**
     * @param database database for administration, not for projects
     * @param username restricted role, never a superuser
     */
    public record Server(

            @NotNull
            String host,

            @Min(1)
            @Max(65535)
            int port,

            @NotNull
            String database,

            @NotNull
            String username,

            @NotNull
            String password

    ) {

        /** Keeps the password out of logs and error messages. */
        @Override
        public String toString() {
            return "Server[host=" + host
                    + ", port=" + port
                    + ", database=" + database
                    + ", username=" + username
                    + ", password=<redacted>]";
        }
    }
}
