
package com.cloudforge.controlplane.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "cloudforge.node")
public record NodeProperties(

        @Positive
        int heartbeatIntervalSeconds,

        @Positive
        int suspectTimeoutSeconds,

        @Positive
        int unreachableTimeoutSeconds,

        @Positive
        int metricsSampleIntervalSeconds

) {

    @AssertTrue(
            message = "Node timeouts must satisfy heartbeat < suspect < unreachable"
    )
    public boolean isTimeoutRangeValid() {

        return heartbeatIntervalSeconds < suspectTimeoutSeconds
                && suspectTimeoutSeconds < unreachableTimeoutSeconds;
    }

    public Duration heartbeatInterval() {

        return Duration.ofSeconds(
                heartbeatIntervalSeconds
        );
    }

    public Duration suspectTimeout() {

        return Duration.ofSeconds(
                suspectTimeoutSeconds
        );
    }

    public Duration unreachableTimeout() {

        return Duration.ofSeconds(
                unreachableTimeoutSeconds
        );
    }

    public Duration metricsSampleInterval() {

        return Duration.ofSeconds(
                metricsSampleIntervalSeconds
        );
    }
}
