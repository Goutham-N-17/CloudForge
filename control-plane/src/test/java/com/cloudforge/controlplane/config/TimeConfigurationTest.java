
package com.cloudforge.controlplane.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the Clock configuration independently
 * of the CloudForge database and web infrastructure.
 */
class TimeConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            TimeConfiguration.class
                    );


    @Test
    @DisplayName("Application must provide exactly one Clock bean")
    void shouldRegisterClockBean() {

        contextRunner.run(context -> {

            assertThat(context)
                    .hasNotFailed();

            assertThat(context)
                    .hasSingleBean(Clock.class);
        });
    }


    @Test
    @DisplayName("Application Clock must use UTC")
    void shouldUseUtcClock() {

        contextRunner.run(context -> {

            Clock clock =
                    context.getBean(Clock.class);

            assertThat(clock.getZone())
                    .isEqualTo(ZoneOffset.UTC);
        });
    }


    @Test
    @DisplayName("Application Clock must be a singleton")
    void shouldReuseClockBean() {

        contextRunner.run(context -> {

            Clock first =
                    context.getBean(Clock.class);

            Clock second =
                    context.getBean(Clock.class);

            assertThat(first)
                    .isSameAs(second);
        });
    }


    @Test
    @DisplayName("Application Clock must return current system time")
    void shouldReturnCurrentSystemTime() {

        contextRunner.run(context -> {

            Clock clock =
                    context.getBean(Clock.class);

            Instant before = Instant.now();

            Instant actual = clock.instant();

            Instant after = Instant.now();

            assertThat(actual)

                    .isAfterOrEqualTo(
                            before.minus(Duration.ofSeconds(1))
                    )

                    .isBeforeOrEqualTo(
                            after.plus(Duration.ofSeconds(1))
                    );
        });
    }
}
