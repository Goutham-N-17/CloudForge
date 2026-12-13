package com.cloudforge.controlplane.config;

import com.cloudforge.controlplane.command.service.CommandRecoveryEngine;
import com.cloudforge.controlplane.command.service.CommandRecoveryScheduler;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner
        .WebApplicationContextRunner;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandRecoverySchedulingIntegrationTest {

    private WebApplicationContextRunner contextRunner(
            CommandRecoveryEngine engine
    ) {

        return new WebApplicationContextRunner()

                .withUserConfiguration(
                        SchedulingConfiguration.class,
                        CommandRecoveryScheduler.class
                )

                .withBean(
                        CommandRecoveryEngine.class,
                        () -> engine
                )

                .withPropertyValues(

                        "cloudforge.node.health-monitor.enabled=false",

                        "cloudforge.node.metric-retention.enabled=false",

                        "cloudforge.command.recovery.interval-ms=50",

                        "cloudforge.command.recovery.initial-delay-ms=10"
                );
    }

    @Test
    void shouldAutomaticallyInvokeRecoveryEngine() {

        var engine = mock(CommandRecoveryEngine.class);

        var invoked = new CountDownLatch(2);

        var threadName =
                new AtomicReference<String>();

        when(engine.runOnce()).thenAnswer(invocation -> {

            threadName.set(
                    Thread.currentThread().getName()
            );

            invoked.countDown();

            return null;
        });

        contextRunner(engine)

                .withPropertyValues(
                        "cloudforge.command.recovery.enabled=true"
                )

                .run(context -> {

                    assertNull(context.getStartupFailure());

                    assertTrue(
                            invoked.await(
                                    10,
                                    TimeUnit.SECONDS
                            )
                    );

                    assertNotNull(threadName.get());

                    assertTrue(
                            threadName.get().startsWith(
                                    "cloudforge-command-recovery-"
                            )
                    );
                });
    }

    @Test
    void shouldContinueScheduledExecutionAfterFailure() {

        var engine = mock(CommandRecoveryEngine.class);

        var recovered = new CountDownLatch(1);

        when(engine.runOnce())

                .thenThrow(
                        new IllegalStateException(
                                "Controlled scheduled failure"
                        )
                )

                .thenAnswer(invocation -> {

                    recovered.countDown();

                    return null;
                });

        contextRunner(engine)

                .withPropertyValues(
                        "cloudforge.command.recovery.enabled=true"
                )

                .run(context -> {

                    assertNull(context.getStartupFailure());

                    assertTrue(
                            recovered.await(
                                    10,
                                    TimeUnit.SECONDS
                            )
                    );
                });

        verify(engine, atLeast(2)).runOnce();
    }

    @Test
    void shouldNotRegisterSchedulerWhenDisabled() {

        var engine = mock(CommandRecoveryEngine.class);

        contextRunner(engine)

                .withPropertyValues(
                        "cloudforge.command.recovery.enabled=false"
                )

                .run(context -> {

                    assertNull(context.getStartupFailure());

                    assertFalse(
                            context.containsBean(
                                    "commandRecoveryTaskScheduler"
                            )
                    );

                    assertTrue(
                            context.getBeansOfType(
                                    CommandRecoveryScheduler.class
                            ).isEmpty()
                    );
                });

        verifyNoInteractions(engine);
    }
}