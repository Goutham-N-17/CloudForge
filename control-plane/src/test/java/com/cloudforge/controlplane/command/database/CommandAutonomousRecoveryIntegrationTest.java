package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.service.CommandRecoveryScheduler;
import com.cloudforge.controlplane.command.service.CommandRecoveryProperties;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.context.annotation.Import;

import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;

import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        properties = {
                "cloudforge.command.recovery.enabled=true",
                "cloudforge.command.recovery.interval-ms=100",
                "cloudforge.command.recovery.initial-delay-ms=100",
                "cloudforge.command.recovery.batch-size=10",
                "cloudforge.command.recovery.max-batches-per-cycle=10",
                "cloudforge.node.health-monitor.enabled=false",
                "cloudforge.node.metric-retention.enabled=false"
        }
)
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class CommandAutonomousRecoveryIntegrationTest
        extends CommandResultDatabaseTestSupport {

    @Autowired
    private CommandRecoveryScheduler scheduler;

    @Autowired
    private CommandRecoveryProperties properties;

    @Autowired
    @Qualifier("commandRecoveryTaskScheduler")
    private ThreadPoolTaskScheduler taskScheduler;

    // ========================================================
    // A. Dedicated scheduler infrastructure
    // ========================================================

    @Test
    void shouldEnableActualRecoveryScheduler() {

        assertNotNull(scheduler);

        assertTrue(properties.isEnabled());

        assertEquals(
                100,
                properties.getIntervalMs()
        );

        assertEquals(
                10,
                properties.getBatchSize()
        );

        assertEquals(
                1,
                taskScheduler
                        .getScheduledThreadPoolExecutor()
                        .getCorePoolSize()
        );

        assertEquals(
                "cloudforge-command-recovery-",
                taskScheduler.getThreadNamePrefix()
        );
    }

    // ========================================================
    // B. Automatic execution lease recovery
    // ========================================================

    @Test
    void shouldAutomaticallyRecoverExpiredExecutionLease()
            throws InterruptedException {

        var fixture = createClaimedCommand();

        var originalCommand =
                loadCommand(fixture.commandId());

        var originalAttempt =
                loadAttempt(fixture.attemptId());

        assertEquals(
                CommandStatus.CLAIMED,
                originalCommand.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.CLAIMED,
                originalAttempt.getStatus()
        );

        // Advance only the controllable clock.
        // Do not manually invoke the recovery engine.

        clock.setTime(fixture.leaseExpiresAt());

        awaitCondition(

                () -> loadCommand(fixture.commandId())
                        .getStatus() == CommandStatus.PENDING,

                "Automatic retry was not scheduled"
        );

        var command =
                loadCommand(fixture.commandId());

        var attempt =
                loadAttempt(fixture.attemptId());

        assertEquals(
                CommandStatus.PENDING,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                attempt.getStatus()
        );

        assertEquals(
                fixture.leaseExpiresAt(),
                attempt.getFinishedAt()
        );

        assertEquals(
                fixture.leaseExpiresAt().plusSeconds(2),
                command.getAvailableAt()
        );

        assertEquals(
                originalCommand.getVersion() + 1,
                command.getVersion()
        );

        assertEquals(
                originalAttempt.getVersion() + 1,
                attempt.getVersion()
        );

        assertEquals(1, command.getAttemptCount());

        assertEquals(
                1L,
                countAttempts(fixture.commandId())
        );

        assertNull(command.getCompletedAt());
    }

    // ========================================================
    // C. Automatic pending command expiration
    // ========================================================

    @Test
    void shouldAutomaticallyExpirePendingCommand()
            throws InterruptedException {

        UUID commandId = createCommand(primaryNode);

        var original = loadCommand(commandId);

        assertEquals(
                CommandStatus.PENDING,
                original.getStatus()
        );

        Instant deadline = original.getExpiresAt();

        // No explicit expiration transaction invocation.

        clock.setTime(deadline);

        awaitCondition(

                () -> loadCommand(commandId)
                        .getStatus() == CommandStatus.EXPIRED,

                "Pending command was not automatically expired"
        );

        var command = loadCommand(commandId);

        assertEquals(
                CommandStatus.EXPIRED,
                command.getStatus()
        );

        assertEquals(
                deadline,
                command.getCompletedAt()
        );

        assertEquals(
                original.getVersion() + 1,
                command.getVersion()
        );

        assertEquals(0, command.getAttemptCount());

        assertEquals(0L, countAttempts(commandId));
    }

    // ========================================================
    // D. Retry deadline expiration
    // ========================================================

    @Test
    void shouldAutomaticallyExpireUnclaimedRetry()
            throws InterruptedException {

        var fixture = createClaimedCommand();

        clock.setTime(fixture.leaseExpiresAt());

        awaitCondition(

                () -> loadCommand(fixture.commandId())
                        .getStatus() == CommandStatus.PENDING,

                "Automatic retry was not scheduled"
        );

        var historicalAttempt =
                loadAttempt(fixture.attemptId());

        clock.setTime(fixture.commandExpiresAt());

        awaitCondition(

                () -> loadCommand(fixture.commandId())
                        .getStatus() == CommandStatus.EXPIRED,

                "Unclaimed retry was not automatically expired"
        );

        var command =
                loadCommand(fixture.commandId());

        var attempt =
                loadAttempt(fixture.attemptId());

        assertEquals(
                CommandStatus.EXPIRED,
                command.getStatus()
        );

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                attempt.getStatus()
        );

        assertEquals(
                historicalAttempt.getVersion(),
                attempt.getVersion()
        );

        assertEquals(
                historicalAttempt.getFinishedAt(),
                attempt.getFinishedAt()
        );

        assertEquals(
                fixture.commandExpiresAt(),
                command.getCompletedAt()
        );

        assertEquals(1, command.getAttemptCount());

        assertEquals(
                1L,
                countAttempts(fixture.commandId())
        );
    }

    // ========================================================
    // E. Bounded asynchronous verification
    // ========================================================

    private static void awaitCondition(

            BooleanSupplier condition,

            String failureMessage

    ) throws InterruptedException {

        long startedAt = System.nanoTime();

        long timeoutNanos =
                Duration.ofSeconds(20).toNanos();

        while (System.nanoTime() - startedAt
                < timeoutNanos) {

            if (condition.getAsBoolean()) {

                return;
            }

            Thread.sleep(50);
        }

        assertTrue(
                condition.getAsBoolean(),
                failureMessage
        );
    }
}