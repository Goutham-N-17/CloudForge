
package com.cloudforge.controlplane.config;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;


class SchedulingConfigurationTest {

    private final WebApplicationContextRunner webRunner =
            new WebApplicationContextRunner()
                    .withUserConfiguration(
                            SchedulingConfiguration.class
                    );


    @Test
    void shouldCreateIndependentSchedulersWhenBothJobsEnabled() {

        webRunner.withPropertyValues(
                "cloudforge.node.health-monitor.enabled=true",
                "cloudforge.node.metric-retention.enabled=true"
        ).run(context -> {

            assertNull(context.getStartupFailure());

            var health = context.getBean(
                    "nodeHealthTaskScheduler",
                    ThreadPoolTaskScheduler.class
            );

            var retention = context.getBean(
                    "metricRetentionTaskScheduler",
                    ThreadPoolTaskScheduler.class
            );

            assertNotSame(health, retention);

            assertEquals(
                    1,
                    health.getScheduledThreadPoolExecutor()
                            .getCorePoolSize()
            );

            assertEquals(
                    1,
                    retention.getScheduledThreadPoolExecutor()
                            .getCorePoolSize()
            );

            assertEquals(
                    "cloudforge-health-",
                    health.getThreadNamePrefix()
            );

            assertEquals(
                    "cloudforge-retention-",
                    retention.getThreadNamePrefix()
            );
        });
    }


    @Test
    void shouldEnableOnlyHealthScheduler() {

        webRunner.withPropertyValues(
                "cloudforge.node.health-monitor.enabled=true",
                "cloudforge.node.metric-retention.enabled=false"
        ).run(context -> {

            assertNull(context.getStartupFailure());

            assertTrue(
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
    void shouldEnableOnlyRetentionScheduler() {

        webRunner.withPropertyValues(
                "cloudforge.node.health-monitor.enabled=false",
                "cloudforge.node.metric-retention.enabled=true"
        ).run(context -> {

            assertNull(context.getStartupFailure());

            assertFalse(
                    context.containsBean(
                            "nodeHealthTaskScheduler"
                    )
            );

            assertTrue(
                    context.containsBean(
                            "metricRetentionTaskScheduler"
                    )
            );
        });
    }


    @Test
    void shouldCreateMonitoringSchedulerOnlyWhenStateSamplingIsEnabled() {

        webRunner.withPropertyValues(
                "cloudforge.monitoring.state-enabled=true"
        ).run(context -> {

            assertNull(context.getStartupFailure());

            assertEquals(
                    "cloudforge-monitoring-",
                    context.getBean(
                            "monitoringTaskScheduler",
                            ThreadPoolTaskScheduler.class
                    ).getThreadNamePrefix()
            );
        });

        webRunner.withPropertyValues(
                "cloudforge.monitoring.state-enabled=false"
        ).run(context -> {

            assertNull(context.getStartupFailure());

            assertFalse(
                    context.containsBean(
                            "monitoringTaskScheduler"
                    )
            );
        });

        webRunner.run(context -> assertFalse(
                context.containsBean(
                        "monitoringTaskScheduler"
                )
        ));
    }


    @Test
    void shouldCreateAuditSchedulerOnlyWhenRetentionIsEnabled() {

        webRunner.withPropertyValues(
                "cloudforge.audit.retention-enabled=true"
        ).run(context -> {

            assertNull(context.getStartupFailure());

            assertEquals(
                    "cloudforge-audit-",
                    context.getBean(
                            "auditTaskScheduler",
                            ThreadPoolTaskScheduler.class
                    ).getThreadNamePrefix()
            );
        });

        webRunner.withPropertyValues(
                "cloudforge.audit.retention-enabled=false"
        ).run(context -> assertFalse(
                context.containsBean("auditTaskScheduler")
        ));

        webRunner.run(context -> assertFalse(
                context.containsBean("auditTaskScheduler")
        ));
    }


    @Test
    void shouldDisableBothDedicatedSchedulers() {

        webRunner.withPropertyValues(
                "cloudforge.node.health-monitor.enabled=false",
                "cloudforge.node.metric-retention.enabled=false"
        ).run(context -> {

            assertNull(context.getStartupFailure());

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
    void shouldDisableSchedulersInNonWebMode() {

        new ApplicationContextRunner()

                .withUserConfiguration(
                        SchedulingConfiguration.class
                )

                .withPropertyValues(
                        "cloudforge.node.health-monitor.enabled=true",
                        "cloudforge.node.metric-retention.enabled=true"
                )

                .run(context -> {

                    assertNull(
                            context.getStartupFailure()
                    );

                    assertTrue(
                            context.getBeansOfType(
                                    ThreadPoolTaskScheduler.class
                            ).isEmpty()
                    );
                });
    }


    @Test
    void shouldExecuteHealthTaskWhileRetentionThreadIsOccupied() {

        webRunner.withPropertyValues(
                "cloudforge.node.health-monitor.enabled=true",
                "cloudforge.node.metric-retention.enabled=true"
        ).run(context -> {

            var health = context.getBean(
                    "nodeHealthTaskScheduler",
                    ThreadPoolTaskScheduler.class
            );

            var retention = context.getBean(
                    "metricRetentionTaskScheduler",
                    ThreadPoolTaskScheduler.class
            );

            CountDownLatch retentionStarted =
                    new CountDownLatch(1);

            CountDownLatch releaseRetention =
                    new CountDownLatch(1);

            CountDownLatch healthCompleted =
                    new CountDownLatch(1);

            try {

                retention.execute(() -> {

                    retentionStarted.countDown();

                    try {

                        releaseRetention.await(
                                10,
                                TimeUnit.SECONDS
                        );

                    } catch (InterruptedException exception) {

                        Thread.currentThread()
                                .interrupt();
                    }
                });

                assertTrue(
                        retentionStarted.await(
                                5,
                                TimeUnit.SECONDS
                        )
                );

                health.execute(
                        healthCompleted::countDown
                );

                assertTrue(
                        healthCompleted.await(
                                5,
                                TimeUnit.SECONDS
                        ),
                        "Health task must not wait for retention"
                );

            } finally {

                releaseRetention.countDown();
            }
        });
    }
}
