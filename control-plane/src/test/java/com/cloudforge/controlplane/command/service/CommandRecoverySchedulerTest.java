package com.cloudforge.controlplane.command.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;

import org.springframework.scheduling.annotation.Scheduled;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandRecoverySchedulerTest {

    private CommandRecoveryEngine engine;

    private CommandRecoveryScheduler scheduler;

    @BeforeEach
    void setUp() {

        engine = mock(CommandRecoveryEngine.class);

        scheduler =
                new CommandRecoveryScheduler(engine);
    }

    @Test
    void shouldRejectNullRecoveryEngine() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryScheduler(null)
        );
    }

    @Test
    void shouldInvokeExactlyOneRecoveryCycle() {

        scheduler.recoverCommands();

        verify(engine, times(1)).runOnce();

        verifyNoMoreInteractions(engine);
    }

    @Test
    void shouldInvokeEngineForEveryScheduledExecution() {

        scheduler.recoverCommands();

        scheduler.recoverCommands();

        scheduler.recoverCommands();

        verify(engine, times(3)).runOnce();
    }

    @Test
    void shouldContainUnexpectedEngineFailure() {

        when(engine.runOnce()).thenThrow(
                new IllegalStateException(
                        "Controlled recovery failure"
                )
        );

        assertDoesNotThrow(
                scheduler::recoverCommands
        );

        verify(engine, times(1)).runOnce();
    }

    @Test
    void shouldAllowNextCycleAfterPreviousFailure() {

        when(engine.runOnce())
                .thenThrow(new IllegalStateException())
                .thenReturn(null);

        assertDoesNotThrow(
                scheduler::recoverCommands
        );

        assertDoesNotThrow(
                scheduler::recoverCommands
        );

        verify(engine, times(2)).runOnce();
    }

    @Test
    void shouldNotImmediatelyRepeatFailedCycle() {

        when(engine.runOnce()).thenThrow(
                new IllegalStateException()
        );

        scheduler.recoverCommands();

        verify(engine, times(1)).runOnce();
    }

    @Test
    void shouldDeclareScheduledRecovery()
            throws NoSuchMethodException {

        assertNotNull(scheduledAnnotation());
    }

    @Test
    void shouldUseDedicatedRecoveryScheduler()
            throws NoSuchMethodException {

        assertEquals(
                "commandRecoveryTaskScheduler",
                scheduledAnnotation().scheduler()
        );
    }

    @Test
    void shouldUseConfigurableFixedDelay()
            throws NoSuchMethodException {

        assertEquals(
                "${cloudforge.command.recovery.interval-ms:5000}",
                scheduledAnnotation().fixedDelayString()
        );
    }

    @Test
    void shouldUseConfigurableInitialDelay()
            throws NoSuchMethodException {

        assertEquals(
                "${cloudforge.command.recovery.initial-delay-ms:5000}",
                scheduledAnnotation().initialDelayString()
        );
    }

    @Test
    void shouldNotUseFixedRateScheduling()
            throws NoSuchMethodException {

        assertEquals(
                -1L,
                scheduledAnnotation().fixedRate()
        );

        assertTrue(
                scheduledAnnotation()
                        .fixedRateString()
                        .isEmpty()
        );
    }

    @Test
    void shouldRequireServletApplication() {

        var annotation =
                CommandRecoveryScheduler.class.getAnnotation(
                        ConditionalOnWebApplication.class
                );

        assertNotNull(annotation);

        assertEquals(
                ConditionalOnWebApplication.Type.SERVLET,
                annotation.type()
        );
    }

    @Test
    void shouldRespectRecoveryEnabledProperty() {

        var annotation =
                CommandRecoveryScheduler.class.getAnnotation(
                        ConditionalOnProperty.class
                );

        assertNotNull(annotation);

        assertEquals(
                "cloudforge.command.recovery",
                annotation.prefix()
        );

        assertArrayEquals(
                new String[]{"enabled"},
                annotation.name()
        );

        assertEquals(
                "true",
                annotation.havingValue()
        );

        assertTrue(annotation.matchIfMissing());
    }

    private Scheduled scheduledAnnotation()
            throws NoSuchMethodException {

        var annotation =
                CommandRecoveryScheduler.class
                        .getMethod("recoverCommands")
                        .getAnnotation(Scheduled.class);

        assertNotNull(annotation);

        return annotation;
    }
}