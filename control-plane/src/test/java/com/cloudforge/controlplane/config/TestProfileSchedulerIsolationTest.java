package com.cloudforge.controlplane.config;

import org.junit.jupiter.api.Test;

import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.env.PropertySource;


import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TestProfileSchedulerIsolationTest {

    private static final String HEALTH_ENABLED =
            "cloudforge.node.health-monitor.enabled";

    private static final String RETENTION_ENABLED =
            "cloudforge.node.metric-retention.enabled";

    private static final String INCORRECT_RETENTION_PROPERTY =
            "cloudforge.metric-retention.enabled";

    private List<PropertySource<?>> loadTestProfile()
            throws IOException {

        return new YamlPropertySourceLoader().load(
                "cloudforge-test-profile",
                new ClassPathResource("application-test.yml")
        );
    }

    @Test
    void shouldExplicitlyDisableHealthMonitoring()
            throws IOException {

        var sources = loadTestProfile();

        assertTrue(
                sources.stream().anyMatch(source ->
                        "false".equalsIgnoreCase(
                                String.valueOf(
                                        source.getProperty(HEALTH_ENABLED)
                                )
                        )
                ),
                "Test profile must disable automatic health monitoring"
        );
    }

    @Test
    void shouldExplicitlyDisableMetricRetention()
            throws IOException {

        var sources = loadTestProfile();

        assertTrue(
                sources.stream().anyMatch(source ->
                        "false".equalsIgnoreCase(
                                String.valueOf(
                                        source.getProperty(RETENTION_ENABLED)
                                )
                        )
                ),
                "Test profile must disable automatic metric retention"
        );
    }

    @Test
    void shouldNotContainIncorrectRetentionProperty()
            throws IOException {

        var sources = loadTestProfile();

        assertFalse(
                sources.stream().anyMatch(source ->
                        source.containsProperty(
                                INCORRECT_RETENTION_PROPERTY
                        )
                ),
                "Metric retention must be nested under cloudforge.node"
        );
    }

    @Test
    void shouldDisableDedicatedSchedulersUsingActualTestProfile()
            throws IOException {

        var sources = loadTestProfile();

        new WebApplicationContextRunner()
                .withUserConfiguration(
                        SchedulingConfiguration.class
                )
                .withPropertyValues(
                        HEALTH_ENABLED + "=true",
                        RETENTION_ENABLED + "=true"
                )
                .withInitializer(context -> {

                    var propertySources = context
                            .getEnvironment()
                            .getPropertySources();

                    for (PropertySource<?> source : sources) {
                        propertySources.addFirst(source);
                    }
                })
                .run(context -> {

                    assertNull(context.getStartupFailure());

                    assertEquals(
                            "false",
                            context.getEnvironment()
                                    .getProperty(HEALTH_ENABLED)
                    );

                    assertEquals(
                            "false",
                            context.getEnvironment()
                                    .getProperty(RETENTION_ENABLED)
                    );

                    assertFalse(
                            context.containsBean(
                                    "nodeHealthTaskScheduler"
                            )
                    );

                    assertFalse(
                            context.containsBean(
                                    "metricRetentionTaskScheduler"
                            )
                    );
                });
    }

        @Test
    void shouldDisableCommandRecoveryInActualTestProfile()
            throws Exception {

        var sources =
                new YamlPropertySourceLoader().load(
                        "command-recovery-test-profile",
                        new ClassPathResource(
                                "application-test.yml"
                        )
                );

        assertFalse(sources.isEmpty());

        assertEquals(
                Boolean.FALSE,
                sources.getFirst().getProperty(
                        "cloudforge.command.recovery.enabled"
                )
        );
    }

    @Test
    void shouldNotCreateRecoverySchedulerUsingActualTestProfile()
            throws Exception {

        var sources =
                new YamlPropertySourceLoader().load(
                        "command-recovery-test-profile",
                        new ClassPathResource(
                                "application-test.yml"
                        )
                );

        new WebApplicationContextRunner()

                .withUserConfiguration(
                        SchedulingConfiguration.class
                )

                .withPropertyValues(
                        "cloudforge.command.recovery.enabled=true"
                )

                .withInitializer(context -> {

                    for (var source : sources) {

                        context.getEnvironment()
                                .getPropertySources()
                                .addFirst(source);
                    }
                })

                .run(context -> {

                    assertNull(context.getStartupFailure());

                    assertFalse(
                            context.containsBean(
                                    "commandRecoveryTaskScheduler"
                            )
                    );
                });
    }

    @Test
    void shouldCreateDedicatedRecoverySchedulerWhenEnabled() {

        new WebApplicationContextRunner()

                .withUserConfiguration(
                        SchedulingConfiguration.class
                )

                .withPropertyValues(
                        "cloudforge.command.recovery.enabled=true"
                )

                .run(context -> {

                    assertNull(context.getStartupFailure());

                    assertTrue(
                            context.containsBean(
                                    "commandRecoveryTaskScheduler"
                            )
                    );

                    var scheduler = context.getBean(
                            "commandRecoveryTaskScheduler",
                            org.springframework.scheduling.concurrent
                                    .ThreadPoolTaskScheduler.class
                    );

                    assertEquals(
                            1,
                            scheduler.getScheduledThreadPoolExecutor()
                                    .getCorePoolSize()
                    );

                    assertEquals(
                            "cloudforge-command-recovery-",
                            scheduler.getThreadNamePrefix()
                    );
                });
    }
}