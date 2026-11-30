
package com.cloudforge.controlplane.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Type-safe configuration for CloudForge enrollment
 * and node credential security policies.
 */
@Validated
@ConfigurationProperties(prefix = "cloudforge.security")
public record SecurityProperties(

        @NotNull
        @Valid
        Enrollment enrollment,

        @NotNull
        @Valid
        Credential credential

) {

    /**
     * Enrollment token lifetime policy.
     */
    public record Enrollment(

            @Min(1)
            @Max(60)
            int defaultLifetimeMinutes,

            @Min(1)
            @Max(60)
            int minimumLifetimeMinutes,

            @Min(1)
            @Max(60)
            int maximumLifetimeMinutes

    ) {

        /**
         * Ensures that the configured lifetimes
         * follow the required ordering.
         */
        @AssertTrue(
                message = "Enrollment lifetimes must satisfy "
                        + "minimum <= default <= maximum"
        )
        public boolean isLifetimeRangeValid() {

            return minimumLifetimeMinutes
                    <= defaultLifetimeMinutes

                    && defaultLifetimeMinutes
                    <= maximumLifetimeMinutes;
        }


        public Duration defaultLifetime() {

            return Duration.ofMinutes(
                    defaultLifetimeMinutes
            );
        }


        public Duration minimumLifetime() {

            return Duration.ofMinutes(
                    minimumLifetimeMinutes
            );
        }


        public Duration maximumLifetime() {

            return Duration.ofMinutes(
                    maximumLifetimeMinutes
            );
        }
    }


    /**
     * Node credential usage tracking policy.
     */
    public record Credential(

            @Positive
            int usageUpdateIntervalSeconds

    ) {

        public Duration usageUpdateInterval() {

            return Duration.ofSeconds(
                    usageUpdateIntervalSeconds
            );
        }
    }
}
