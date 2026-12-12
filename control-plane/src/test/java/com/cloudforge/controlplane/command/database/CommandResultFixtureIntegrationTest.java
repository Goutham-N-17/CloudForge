package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(
        CommandResultTestClock.TestClockConfiguration.class
)
class CommandResultFixtureIntegrationTest
        extends CommandResultDatabaseTestSupport {

    // ========================================================
    // A. Clock verification
    // ========================================================

    @Test
    void shouldInjectAndControlDeterministicClock() {

        Instant initialTime = now();

        assertSame(clock, injectedClock);

        assertEquals(
                ZoneOffset.UTC,
                clock.getZone()
        );

        clock.advance(
                Duration.ofSeconds(30)
        );

        assertEquals(
                initialTime.plusSeconds(30),
                injectedClock.instant()
        );
    }

    @Test
    void shouldShareClockStateAcrossTimeZones() {

        var alternateClock =
                clock.withZone(
                        ZoneId.of("Asia/Kolkata")
                );

        Instant initialTime =
                clock.instant();

        clock.advance(
                Duration.ofSeconds(10)
        );

        assertAll(
                () -> assertEquals(
                        ZoneId.of("Asia/Kolkata"),
                        alternateClock.getZone()
                ),

                () -> assertEquals(
                        initialTime.plusSeconds(10),
                        alternateClock.instant()
                )
        );
    }

    @Test
    void shouldRejectNegativeClockAdvancement() {

        Instant initialTime =
                clock.instant();

        assertThrows(
                IllegalArgumentException.class,
                () -> clock.advance(
                        Duration.ofSeconds(-1)
                )
        );

        assertEquals(
                initialTime,
                clock.instant()
        );
    }

    // ========================================================
    // B. Node fixture verification
    // ========================================================

    @Test
    void shouldPersistReadyNodeWithActiveCredential() {

        var node =
                loadNode(primaryNode.nodeId());

        assertAll(
                () -> assertEquals(
                        primaryNode.nodeId(),
                        node.getId()
                ),

                () -> assertEquals(
                        primaryNode.registrationEpoch(),
                        node.getRegistrationEpoch()
                ),

                () -> assertEquals(
                        NodeStatus.READY,
                        node.getStatus()
                ),

                () -> assertNotNull(
                        primaryNode.rawCredential()
                ),

                () -> assertEquals(
                        43,
                        primaryNode.rawCredential().length()
                )
        );

        Long credentialCount =
                jdbc.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM node_credentials
                        WHERE node_id = ?
                        """,
                        Long.class,
                        primaryNode.nodeId()
                );

        assertEquals(
                1L,
                credentialCount.longValue()
        );
    }

    @Test
    void shouldCreateIndependentNodeFixtures() {

        NodeFixture secondaryNode =
                createNode(true);

        assertNotEquals(
                primaryNode.nodeId(),
                secondaryNode.nodeId()
        );

        assertNotEquals(
                primaryNode.rawCredential(),
                secondaryNode.rawCredential()
        );

        assertEquals(
                NodeStatus.READY,
                loadNode(secondaryNode.nodeId())
                        .getStatus()
        );
    }

    // ========================================================
    // C. Pending command fixture
    // ========================================================

    @Test
    void shouldCreatePendingCommandWithoutAttempts() {

        var commandId =
                createCommand(primaryNode);

        Command command =
                loadCommand(commandId);

        assertAll(
                () -> assertEquals(
                        CommandStatus.PENDING,
                        command.getStatus()
                ),

                () -> assertEquals(
                        primaryNode.nodeId(),
                        command.getNodeId()
                ),

                () -> assertEquals(
                        0,
                        command.getAttemptCount()
                ),

                () -> assertEquals(
                        0L,
                        countAttempts(commandId)
                )
        );
    }

    // ========================================================
    // D. Claimed command fixture
    // ========================================================

    @Test
    void shouldPersistClaimedCommandAndExecutionAttempt() {

        ClaimedFixture fixture =
                createClaimedCommand();

        Command command =
                loadCommand(fixture.commandId());

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        CommandStatus.CLAIMED,
                        command.getStatus()
                ),

                () -> assertEquals(
                        CommandAttemptStatus.CLAIMED,
                        attempt.getStatus()
                ),

                () -> assertEquals(
                        command.getId(),
                        attempt.getCommandId()
                ),

                () -> assertEquals(
                        1,
                        command.getAttemptCount()
                ),

                () -> assertEquals(
                        1,
                        attempt.getAttemptNumber()
                ),

                () -> assertEquals(
                        primaryNode.registrationEpoch(),
                        attempt.getRegistrationEpoch()
                ),

                () -> assertEquals(
                        fixture.claimedAt(),
                        attempt.getClaimedAt()
                ),

                () -> assertEquals(
                        fixture.leaseExpiresAt(),
                        attempt.getLeaseExpiresAt()
                ),

                () -> assertEquals(
                        1L,
                        countAttempts(command.getId())
                )
        );

        assertTrue(
                leaseTokenService.matches(
                        fixture.leaseToken(),
                        attempt.getLeaseTokenHash()
                )
        );
    }

    @Test
    void shouldUseDeterministicLeaseExpiration() {

        ClaimedFixture fixture =
                createClaimedCommand();

        assertEquals(
                fixture.claimedAt()
                        .plusSeconds(30),
                fixture.leaseExpiresAt()
        );

        clock.setTime(
                fixture.leaseExpiresAt()
                        .minusNanos(1000)
        );

        CommandAttempt attempt =
                loadAttempt(fixture.attemptId());

        assertFalse(
                attempt.isLeaseExpiredAt(now())
        );

        clock.advance(
                Duration.ofNanos(1000)
        );

        assertTrue(
                attempt.isLeaseExpiredAt(now())
        );

        assertEquals(
                fixture.leaseExpiresAt(),
                now()
        );
    }

    // ========================================================
    // E. Request fixture verification
    // ========================================================

    @Test
    void shouldConstructValidSuccessAndFailureRequests() {

        ClaimedFixture fixture =
                createClaimedCommand();

        var success =
                successRequest(fixture);

        var failure =
                failedRequest(fixture);

        assertAll(
                () -> assertEquals(
                        fixture.attemptId(),
                        success.attemptId()
                ),

                () -> assertEquals(
                        fixture.attemptId(),
                        failure.attemptId()
                ),

                () -> assertEquals(
                        primaryNode.registrationEpoch(),
                        success.registrationEpoch()
                ),

                () -> assertEquals(
                        CommandAttemptStatus.SUCCEEDED,
                        success.status()
                ),

                () -> assertTrue(
                        success.result()
                                .get("acknowledged")
                                .asBoolean()
                ),

                () -> assertNull(
                        success.errorCode()
                ),

                () -> assertEquals(
                        CommandAttemptStatus.FAILED,
                        failure.status()
                ),

                () -> assertNull(
                        failure.result()
                ),

                () -> assertEquals(
                        "EXECUTION_FAILED",
                        failure.errorCode()
                )
        );
    }
}