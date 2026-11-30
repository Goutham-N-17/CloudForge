
package com.cloudforge.controlplane.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.ConfigurationPropertiesBindException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests CloudForge security configuration binding
 * and validation using an isolated Spring context.
 *
 * PostgreSQL is not required.
 */
class SecurityPropertiesTest {

    private static final String PREFIX =
            "cloudforge.security.";

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            TestConfiguration.class
                    );


    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(SecurityProperties.class)
    static class TestConfiguration {
    }


    /**
     * Creates a context runner with the approved
     * CloudForge security policy values.
     */
    private ApplicationContextRunner validConfiguration() {

        return contextRunner.withPropertyValues(

                PREFIX
                        + "enrollment.default-lifetime-minutes=15",

                PREFIX
                        + "enrollment.minimum-lifetime-minutes=1",

                PREFIX
                        + "enrollment.maximum-lifetime-minutes=60",

                PREFIX
                        + "credential.usage-update-interval-seconds=60"
        );
    }


    // ==============================
    // 1. Valid configuration
    // ==============================

    @Test
    @DisplayName("Approved security configuration must bind successfully")
    void shouldBindValidConfiguration() {

        validConfiguration().run(context -> {

            assertThat(context)
                    .hasNotFailed();

            assertThat(context)
                    .hasSingleBean(SecurityProperties.class);

            SecurityProperties properties =
                    context.getBean(SecurityProperties.class);

            assertThat(
                    properties.enrollment()
                            .defaultLifetimeMinutes()
            ).isEqualTo(15);

            assertThat(
                    properties.enrollment()
                            .minimumLifetimeMinutes()
            ).isEqualTo(1);

            assertThat(
                    properties.enrollment()
                            .maximumLifetimeMinutes()
            ).isEqualTo(60);

            assertThat(
                    properties.credential()
                            .usageUpdateIntervalSeconds()
            ).isEqualTo(60);
        });
    }


    @Test
    @DisplayName("Custom valid security policies must be accepted")
    void shouldBindCustomConfiguration() {

        validConfiguration()

                .withPropertyValues(

                        PREFIX
                                + "enrollment.default-lifetime-minutes=20",

                        PREFIX
                                + "enrollment.minimum-lifetime-minutes=5",

                        PREFIX
                                + "enrollment.maximum-lifetime-minutes=45",

                        PREFIX
                                + "credential.usage-update-interval-seconds=120"
                )

                .run(context -> {

                    assertThat(context)
                            .hasNotFailed();

                    SecurityProperties properties =
                            context.getBean(
                                    SecurityProperties.class
                            );

                    assertThat(
                            properties.enrollment()
                                    .defaultLifetimeMinutes()
                    ).isEqualTo(20);

                    assertThat(
                            properties.enrollment()
                                    .minimumLifetimeMinutes()
                    ).isEqualTo(5);

                    assertThat(
                            properties.enrollment()
                                    .maximumLifetimeMinutes()
                    ).isEqualTo(45);

                    assertThat(
                            properties.credential()
                                    .usageUpdateIntervalSeconds()
                    ).isEqualTo(120);
                });
    }


    // ==============================
    // 2. Duration conversions
    // ==============================

    @Test
    @DisplayName("Security settings must convert to correct durations")
    void shouldConvertConfigurationToDurations() {

        validConfiguration().run(context -> {

            assertThat(context)
                    .hasNotFailed();

            SecurityProperties properties =
                    context.getBean(SecurityProperties.class);

            assertThat(
                    properties.enrollment()
                            .defaultLifetime()
            ).isEqualTo(Duration.ofMinutes(15));

            assertThat(
                    properties.enrollment()
                            .minimumLifetime()
            ).isEqualTo(Duration.ofMinutes(1));

            assertThat(
                    properties.enrollment()
                            .maximumLifetime()
            ).isEqualTo(Duration.ofMinutes(60));

            assertThat(
                    properties.credential()
                            .usageUpdateInterval()
            ).isEqualTo(Duration.ofSeconds(60));
        });
    }


    @Test
    @DisplayName("Equal minimum default and maximum lifetimes are valid")
    void shouldAcceptEqualLifetimeBoundaries() {

        validConfiguration()

                .withPropertyValues(

                        PREFIX
                                + "enrollment.minimum-lifetime-minutes=15",

                        PREFIX
                                + "enrollment.default-lifetime-minutes=15",

                        PREFIX
                                + "enrollment.maximum-lifetime-minutes=15"
                )

                .run(context -> {

                    assertThat(context)
                            .hasNotFailed();

                    SecurityProperties properties =
                            context.getBean(
                                    SecurityProperties.class
                            );

                    assertThat(
                            properties.enrollment()
                                    .isLifetimeRangeValid()
                    ).isTrue();
                });
    }


    // ==============================
    // 3. Invalid configuration
    // ==============================

    @ParameterizedTest(name = "Invalid configuration: {0}")

    @ValueSource(strings = {

            "enrollment.minimum-lifetime-minutes=0",

            "enrollment.maximum-lifetime-minutes=61",

            "enrollment.minimum-lifetime-minutes=20",

            "enrollment.maximum-lifetime-minutes=10",

            "enrollment.minimum-lifetime-minutes=60",

            "enrollment.default-lifetime-minutes=0",

            "credential.usage-update-interval-seconds=0",

            "credential.usage-update-interval-seconds=-1",

            "enrollment.default-lifetime-minutes=invalid"
    })

    @DisplayName("Invalid security configuration must prevent context startup")
    void shouldRejectInvalidConfiguration(
            String invalidProperty
    ) {

        validConfiguration()

                .withPropertyValues(
                        PREFIX + invalidProperty
                )

                .run(context -> {

                    assertThat(context)
                            .hasFailed();

                    assertThat(
                            context.getStartupFailure()
                    ).isInstanceOf(
                            ConfigurationPropertiesBindException.class
                    );
                });
    }


    // ==============================
    // 4. Missing configuration
    // ==============================

    @Test
    @DisplayName("Missing enrollment configuration must be rejected")
    void shouldRejectMissingEnrollmentConfiguration() {

        contextRunner

                .withPropertyValues(

                        PREFIX
                                + "credential.usage-update-interval-seconds=60"
                )

                .run(context -> {

                    assertThat(context)
                            .hasFailed();

                    assertThat(
                            context.getStartupFailure()
                    ).isInstanceOf(
                            ConfigurationPropertiesBindException.class
                    );
                });
    }


    @Test
    @DisplayName("Missing credential configuration must be rejected")
    void shouldRejectMissingCredentialConfiguration() {

        contextRunner

                .withPropertyValues(

                        PREFIX
                                + "enrollment.default-lifetime-minutes=15",

                        PREFIX
                                + "enrollment.minimum-lifetime-minutes=1",

                        PREFIX
                                + "enrollment.maximum-lifetime-minutes=60"
                )

                .run(context -> {

                    assertThat(context)
                            .hasFailed();

                    assertThat(
                            context.getStartupFailure()
                    ).isInstanceOf(
                            ConfigurationPropertiesBindException.class
                    );
                });
    }
}
