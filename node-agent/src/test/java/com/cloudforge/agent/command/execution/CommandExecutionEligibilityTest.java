package com.cloudforge.agent.command.execution;

import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.identity.AgentIdentity;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import java.util.Objects;
import java.util.UUID;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class CommandExecutionEligibilityTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final UUID COMMAND_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final UUID OTHER_NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440003"
            );

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

    private static final Instant LEASE_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(30);

    private static final Instant COMMAND_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(300);

    private static final Duration DEFAULT_MARGIN =
            Duration.ofSeconds(2);

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static AgentIdentity identity(
            UUID nodeId,
            long registrationEpoch
    ) {

        return new AgentIdentity(
                AgentIdentity.CURRENT_SCHEMA_VERSION,
                URI.create("http://127.0.0.1:8080"),
                nodeId,
                "eligibility-test-node",
                registrationEpoch,
                CREDENTIAL,
                10,
                CLAIMED_AT.minusSeconds(60)
        );
    }

    private static AgentIdentity validIdentity() {

        return identity(
                NODE_ID,
                1L
        );
    }

    private static AgentCommandAssignment assignment(
            UUID nodeId,
            long registrationEpoch,
            Instant claimedAt,
            Instant leaseExpiresAt,
            Instant commandExpiresAt
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                nodeId,
                registrationEpoch,
                CommandType.NO_OP,
                CommandLimits.PAYLOAD_VERSION_1,
                MAPPER.createObjectNode(),
                1,
                3,
                LEASE_TOKEN,
                claimedAt,
                leaseExpiresAt,
                commandExpiresAt
        );
    }

    private static AgentCommandAssignment validAssignment() {

        return assignment(
                NODE_ID,
                1L,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private static CommandExecutionEligibility policyAt(
            Instant timestamp
    ) {

        return policyAt(
                timestamp,
                DEFAULT_MARGIN
        );
    }

    private static CommandExecutionEligibility policyAt(
            Instant timestamp,
            Duration minimumRemainingLease
    ) {

        return new CommandExecutionEligibility(
                Clock.fixed(
                        timestamp,
                        ZoneOffset.UTC
                ),
                minimumRemainingLease
        );
    }

    // ========================================================
    // B. Reusable rejection assertion
    // ========================================================

    private static void assertRejected(
            CommandExecutionEligibility policy,
            AgentIdentity identity,
            AgentCommandAssignment assignment,
            CommandExecutionIneligibilityReason expectedReason
    ) {

        CommandExecutionIneligibilityException exception =
                assertThrows(
                        CommandExecutionIneligibilityException.class,
                        () -> policy.validate(
                                identity,
                                assignment
                        )
                );

        assertSame(
                expectedReason,
                exception.reason()
        );

        assertEquals(
                "Command execution rejected: "
                        + expectedReason.name(),
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }

    // ========================================================
    // C. Constructor validation
    // ========================================================

    @Test
    void shouldUseDefaultMinimumRemainingLease() {

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility();

        assertEquals(
                Duration.ofSeconds(2),
                policy.minimumRemainingLease()
        );

        assertEquals(
                DEFAULT_MARGIN,
                CommandExecutionEligibility
                        .DEFAULT_MINIMUM_REMAINING_LEASE
        );
    }

    @Test
    void shouldRejectNullClock() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new CommandExecutionEligibility(
                                null,
                                DEFAULT_MARGIN
                        )
                );

        assertEquals(
                "Execution clock is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectNullMinimumRemainingLease() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new CommandExecutionEligibility(
                                Clock.systemUTC(),
                                null
                        )
                );

        assertEquals(
                "Minimum remaining lease is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectZeroMinimumRemainingLease() {

        assertThrows(
                IllegalArgumentException.class,
                () -> policyAt(
                        CLAIMED_AT,
                        Duration.ZERO
                )
        );
    }

    private static Stream<Duration> negativeDurations() {

        return Stream.of(
                Duration.ofNanos(-1),
                Duration.ofMillis(-1),
                Duration.ofSeconds(-1),
                Duration.ofSeconds(-30),
                Duration.ofMinutes(-1),
                Duration.ofDays(-1)
        );
    }

    @ParameterizedTest
    @MethodSource("negativeDurations")
    void shouldRejectNegativeMinimumRemainingLease(
            Duration minimumRemainingLease
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> policyAt(
                                CLAIMED_AT,
                                minimumRemainingLease
                        )
                );

        assertEquals(
                "Minimum remaining lease must be positive",
                exception.getMessage()
        );
    }

    private static Stream<Duration> positiveDurations() {

        return Stream.of(
                Duration.ofNanos(1),
                Duration.ofNanos(999),
                Duration.ofMillis(1),
                Duration.ofMillis(500),
                Duration.ofSeconds(1),
                Duration.ofSeconds(2),
                Duration.ofSeconds(5),
                Duration.ofSeconds(30),
                Duration.ofSeconds(60),
                Duration.ofDays(1)
        );
    }

    @ParameterizedTest
    @MethodSource("positiveDurations")
    void shouldAcceptPositiveMinimumRemainingLease(
            Duration minimumRemainingLease
    ) {

        CommandExecutionEligibility policy =
                policyAt(
                        CLAIMED_AT,
                        minimumRemainingLease
                );

        assertEquals(
                minimumRemainingLease,
                policy.minimumRemainingLease()
        );
    }

    // ========================================================
    // D. Null validation arguments
    // ========================================================

    @Test
    void shouldRejectNullIdentity() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> policyAt(CLAIMED_AT)
                                .validate(
                                        null,
                                        validAssignment()
                                )
                );

        assertEquals(
                "Agent identity is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectNullAssignment() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> policyAt(CLAIMED_AT)
                                .validate(
                                        validIdentity(),
                                        null
                                )
                );

        assertEquals(
                "Command assignment is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldValidateIdentityBeforeNullAssignment() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> policyAt(CLAIMED_AT)
                                .validate(null, null)
                );

        assertEquals(
                "Agent identity is required",
                exception.getMessage()
        );
    }

    // ========================================================
    // E. Valid assignment identity
    // ========================================================

    @Test
    void shouldAcceptMatchingNodeIdentity() {

        assertDoesNotThrow(
                () -> policyAt(CLAIMED_AT)
                        .validate(
                                validIdentity(),
                                validAssignment()
                        )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            2L,
            10L,
            100L,
            1000L,
            Long.MAX_VALUE
    })
    void shouldAcceptMatchingRegistrationEpoch(
            long registrationEpoch
    ) {

        AgentIdentity identity =
                identity(
                        NODE_ID,
                        registrationEpoch
                );

        AgentCommandAssignment assignment =
                assignment(
                        NODE_ID,
                        registrationEpoch,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                );

        assertDoesNotThrow(
                () -> policyAt(CLAIMED_AT)
                        .validate(
                                identity,
                                assignment
                        )
        );
    }

    // ========================================================
    // F. Node identity mismatch
    // ========================================================

    @Test
    void shouldRejectAssignmentForDifferentNode() {

        AgentCommandAssignment assignment =
                assignment(
                        OTHER_NODE_ID,
                        1L,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                );

        assertRejected(
                policyAt(CLAIMED_AT),
                validIdentity(),
                assignment,
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );
    }

    @Test
    void shouldRejectDifferentLocalNodeIdentity() {

        assertRejected(
                policyAt(CLAIMED_AT),
                identity(OTHER_NODE_ID, 1L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );
    }

    // ========================================================
    // G. Registration epoch mismatch
    // ========================================================

    private static Stream<Arguments> mismatchedEpochs() {

        return Stream.of(
                Arguments.of(1L, 2L),
                Arguments.of(2L, 1L),
                Arguments.of(1L, 100L),
                Arguments.of(100L, 1L),
                Arguments.of(100L, 101L),
                Arguments.of(101L, 100L),
                Arguments.of(1L, Long.MAX_VALUE),
                Arguments.of(Long.MAX_VALUE, 1L)
        );
    }

    @ParameterizedTest
    @MethodSource("mismatchedEpochs")
    void shouldRejectMismatchedRegistrationEpoch(
            long identityEpoch,
            long assignmentEpoch
    ) {

        AgentIdentity identity =
                identity(
                        NODE_ID,
                        identityEpoch
                );

        AgentCommandAssignment assignment =
                assignment(
                        NODE_ID,
                        assignmentEpoch,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                );

        assertRejected(
                policyAt(CLAIMED_AT),
                identity,
                assignment,
                CommandExecutionIneligibilityReason
                        .REGISTRATION_EPOCH_MISMATCH
        );
    }

    // ========================================================
    // H. Future claim timestamp validation
    // ========================================================

    private static Stream<Instant> timestampsBeforeClaim() {

        return Stream.of(
                CLAIMED_AT.minusNanos(1),
                CLAIMED_AT.minusNanos(999),
                CLAIMED_AT.minusNanos(1000),
                CLAIMED_AT.minusMillis(1),
                CLAIMED_AT.minusSeconds(1),
                CLAIMED_AT.minusSeconds(5),
                CLAIMED_AT.minusSeconds(30),
                CLAIMED_AT.minusSeconds(300)
        );
    }

    @ParameterizedTest
    @MethodSource("timestampsBeforeClaim")
    void shouldRejectFutureClaimTimestamp(
            Instant timestamp
    ) {

        assertRejected(
                policyAt(timestamp),
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .CLAIM_TIMESTAMP_IN_FUTURE
        );
    }

    // ========================================================
    // I. Valid execution window
    // ========================================================

    private static Stream<Instant> eligibleTimestamps() {

        return Stream.of(
                CLAIMED_AT,
                CLAIMED_AT.plusNanos(1),
                CLAIMED_AT.plusNanos(1000),
                CLAIMED_AT.plusMillis(1),
                CLAIMED_AT.plusSeconds(1),
                CLAIMED_AT.plusSeconds(5),
                CLAIMED_AT.plusSeconds(10),
                CLAIMED_AT.plusSeconds(15),
                CLAIMED_AT.plusSeconds(20),
                CLAIMED_AT.plusSeconds(25),
                CLAIMED_AT.plusSeconds(27),
                CLAIMED_AT.plusSeconds(28).minusNanos(1),
                CLAIMED_AT.plusSeconds(28)
        );
    }

    @ParameterizedTest
    @MethodSource("eligibleTimestamps")
    void shouldAcceptTimestampWithinExecutionWindow(
            Instant timestamp
    ) {

        assertDoesNotThrow(
                () -> policyAt(timestamp)
                        .validate(
                                validIdentity(),
                                validAssignment()
                        )
        );
    }

    @Test
    void shouldAcceptExactlyMinimumRemainingLease() {

        Instant timestamp =
                LEASE_EXPIRES_AT.minus(
                        DEFAULT_MARGIN
                );

        assertDoesNotThrow(
                () -> policyAt(timestamp)
                        .validate(
                                validIdentity(),
                                validAssignment()
                        )
        );
    }

    // ========================================================
    // J. Insufficient remaining lease
    // ========================================================

    private static Stream<Instant> insufficientLeaseTimestamps() {

        return Stream.of(
                CLAIMED_AT.plusSeconds(28).plusNanos(1),
                CLAIMED_AT.plusSeconds(28).plusNanos(999),
                CLAIMED_AT.plusSeconds(28).plusNanos(1000),
                CLAIMED_AT.plusMillis(28001),
                CLAIMED_AT.plusMillis(28500),
                CLAIMED_AT.plusSeconds(29),
                CLAIMED_AT.plusMillis(29500),
                LEASE_EXPIRES_AT.minusMillis(1),
                LEASE_EXPIRES_AT.minusNanos(1000),
                LEASE_EXPIRES_AT.minusNanos(1)
        );
    }

    @ParameterizedTest
    @MethodSource("insufficientLeaseTimestamps")
    void shouldRejectInsufficientRemainingLease(
            Instant timestamp
    ) {

        assertRejected(
                policyAt(timestamp),
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .INSUFFICIENT_LEASE_TIME
        );
    }

    // ========================================================
    // K. Lease expiration
    // ========================================================

    private static Stream<Instant> expiredLeaseTimestamps() {

        return Stream.of(
                LEASE_EXPIRES_AT,
                LEASE_EXPIRES_AT.plusNanos(1),
                LEASE_EXPIRES_AT.plusNanos(1000),
                LEASE_EXPIRES_AT.plusMillis(1),
                LEASE_EXPIRES_AT.plusSeconds(1),
                LEASE_EXPIRES_AT.plusSeconds(10),
                LEASE_EXPIRES_AT.plusSeconds(100),
                COMMAND_EXPIRES_AT.minusNanos(1)
        );
    }

    @ParameterizedTest
    @MethodSource("expiredLeaseTimestamps")
    void shouldRejectExpiredLease(
            Instant timestamp
    ) {

        assertRejected(
                policyAt(timestamp),
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .LEASE_EXPIRED
        );
    }

    // ========================================================
    // L. Absolute command expiration
    // ========================================================

    private static Stream<Instant> expiredCommandTimestamps() {

        return Stream.of(
                COMMAND_EXPIRES_AT,
                COMMAND_EXPIRES_AT.plusNanos(1),
                COMMAND_EXPIRES_AT.plusNanos(1000),
                COMMAND_EXPIRES_AT.plusMillis(1),
                COMMAND_EXPIRES_AT.plusSeconds(1),
                COMMAND_EXPIRES_AT.plusSeconds(60),
                COMMAND_EXPIRES_AT.plusSeconds(3600)
        );
    }

    @ParameterizedTest
    @MethodSource("expiredCommandTimestamps")
    void shouldRejectExpiredCommand(
            Instant timestamp
    ) {

        assertRejected(
                policyAt(timestamp),
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .COMMAND_EXPIRED
        );
    }

    // ========================================================
    // M. Configurable safety margin
    // ========================================================

    private static Stream<Duration> supportedLeaseMargins() {

        return Stream.of(
                Duration.ofNanos(1),
                Duration.ofNanos(1000),
                Duration.ofMillis(1),
                Duration.ofMillis(500),
                Duration.ofSeconds(1),
                Duration.ofSeconds(2),
                Duration.ofSeconds(5),
                Duration.ofSeconds(10),
                Duration.ofSeconds(29),
                Duration.ofSeconds(30)
        );
    }

    @ParameterizedTest
    @MethodSource("supportedLeaseMargins")
    void shouldAcceptExactConfiguredLeaseMargin(
            Duration margin
    ) {

        Instant timestamp =
                LEASE_EXPIRES_AT.minus(margin);

        assertDoesNotThrow(
                () -> policyAt(timestamp, margin)
                        .validate(
                                validIdentity(),
                                validAssignment()
                        )
        );
    }

    @ParameterizedTest
    @MethodSource("supportedLeaseMargins")
    void shouldRejectOneNanosecondBelowConfiguredMargin(
            Duration margin
    ) {

        Instant timestamp =
                LEASE_EXPIRES_AT
                        .minus(margin)
                        .plusNanos(1);

        CommandExecutionIneligibilityReason expected =
                margin.equals(Duration.ofNanos(1))

                        ? CommandExecutionIneligibilityReason
                                .LEASE_EXPIRED

                        : CommandExecutionIneligibilityReason
                                .INSUFFICIENT_LEASE_TIME;

        assertRejected(
                policyAt(timestamp, margin),
                validIdentity(),
                validAssignment(),
                expected
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            31L,
            60L,
            300L,
            3600L
    })
    void shouldRejectLeaseShorterThanConfiguredMinimum(
            long minimumSeconds
    ) {

        assertRejected(
                policyAt(
                        CLAIMED_AT,
                        Duration.ofSeconds(minimumSeconds)
                ),
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .INSUFFICIENT_LEASE_TIME
        );
    }

    @Test
    void shouldAcceptOneNanosecondRemainingLease() {

        assertDoesNotThrow(
                () -> policyAt(
                        LEASE_EXPIRES_AT.minusNanos(1),
                        Duration.ofNanos(1)
                ).validate(
                        validIdentity(),
                        validAssignment()
                )
        );
    }

    // ========================================================
    // N. Short and deadline-capped leases
    // ========================================================

    @Test
    void shouldRejectLeaseShorterThanDefaultMargin() {

        AgentCommandAssignment assignment =
                assignment(
                        NODE_ID,
                        1L,
                        CLAIMED_AT,
                        CLAIMED_AT.plusSeconds(1),
                        COMMAND_EXPIRES_AT
                );

        assertRejected(
                policyAt(CLAIMED_AT),
                validIdentity(),
                assignment,
                CommandExecutionIneligibilityReason
                        .INSUFFICIENT_LEASE_TIME
        );
    }

    @Test
    void shouldAcceptLeaseEqualToDefaultMargin() {

        AgentCommandAssignment assignment =
                assignment(
                        NODE_ID,
                        1L,
                        CLAIMED_AT,
                        CLAIMED_AT.plusSeconds(2),
                        COMMAND_EXPIRES_AT
                );

        assertDoesNotThrow(
                () -> policyAt(CLAIMED_AT)
                        .validate(
                                validIdentity(),
                                assignment
                        )
        );
    }

    @Test
    void shouldRejectOneNanosecondElapsedFromTwoSecondLease() {

        AgentCommandAssignment assignment =
                assignment(
                        NODE_ID,
                        1L,
                        CLAIMED_AT,
                        CLAIMED_AT.plusSeconds(2),
                        COMMAND_EXPIRES_AT
                );

        assertRejected(
                policyAt(CLAIMED_AT.plusNanos(1)),
                validIdentity(),
                assignment,
                CommandExecutionIneligibilityReason
                        .INSUFFICIENT_LEASE_TIME
        );
    }

    @Test
    void shouldAcceptLeaseEndingAtCommandDeadline() {

        AgentCommandAssignment assignment =
                assignment(
                        NODE_ID,
                        1L,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        LEASE_EXPIRES_AT
                );

        assertDoesNotThrow(
                () -> policyAt(CLAIMED_AT)
                        .validate(
                                validIdentity(),
                                assignment
                        )
        );
    }

    @Test
    void shouldPrioritizeCommandExpiryAtSharedDeadline() {

        AgentCommandAssignment assignment =
                assignment(
                        NODE_ID,
                        1L,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        LEASE_EXPIRES_AT
                );

        assertRejected(
                policyAt(LEASE_EXPIRES_AT),
                validIdentity(),
                assignment,
                CommandExecutionIneligibilityReason
                        .COMMAND_EXPIRED
        );
    }

    @Test
    void shouldRejectInsufficientTimeBeforeSharedDeadline() {

        AgentCommandAssignment assignment =
                assignment(
                        NODE_ID,
                        1L,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        LEASE_EXPIRES_AT
                );

        assertRejected(
                policyAt(
                        LEASE_EXPIRES_AT.minusSeconds(1)
                ),
                validIdentity(),
                assignment,
                CommandExecutionIneligibilityReason
                        .INSUFFICIENT_LEASE_TIME
        );
    }

    // ========================================================
    // O. Deterministic rejection precedence
    // ========================================================

    @Test
    void shouldPrioritizeNodeMismatchOverEpochMismatch() {

        assertRejected(
                policyAt(CLAIMED_AT),
                identity(OTHER_NODE_ID, 2L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );
    }

    @Test
    void shouldPrioritizeNodeMismatchOverFutureClaim() {

        assertRejected(
                policyAt(CLAIMED_AT.minusSeconds(1)),
                identity(OTHER_NODE_ID, 1L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );
    }

    @Test
    void shouldPrioritizeNodeMismatchOverExpiredCommand() {

        assertRejected(
                policyAt(COMMAND_EXPIRES_AT),
                identity(OTHER_NODE_ID, 1L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );
    }

    @Test
    void shouldPrioritizeEpochMismatchOverFutureClaim() {

        assertRejected(
                policyAt(CLAIMED_AT.minusSeconds(1)),
                identity(NODE_ID, 2L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .REGISTRATION_EPOCH_MISMATCH
        );
    }

    @Test
    void shouldPrioritizeEpochMismatchOverExpiredCommand() {

        assertRejected(
                policyAt(COMMAND_EXPIRES_AT),
                identity(NODE_ID, 2L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .REGISTRATION_EPOCH_MISMATCH
        );
    }

    @Test
    void shouldPrioritizeCommandExpiryOverLeaseExpiry() {

        assertRejected(
                policyAt(COMMAND_EXPIRES_AT.plusSeconds(1)),
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .COMMAND_EXPIRED
        );
    }

    @Test
    void shouldPrioritizeLeaseExpiryOverInsufficientLease() {

        assertRejected(
                policyAt(LEASE_EXPIRES_AT),
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .LEASE_EXPIRED
        );
    }

    // ========================================================
    // P. Observable test clock
    // ========================================================

    private static final class RecordingClock
            extends Clock {

        private final AtomicReference<Instant> timestamp;

        private final AtomicInteger readCount =
                new AtomicInteger();

        private final ZoneId zone;

        private boolean interruptOnRead;

        private RecordingClock(Instant timestamp) {

            this(
                    timestamp,
                    ZoneOffset.UTC
            );
        }

        private RecordingClock(
                Instant timestamp,
                ZoneId zone
        ) {

            this.timestamp =
                    new AtomicReference<>(
                            Objects.requireNonNull(timestamp)
                    );

            this.zone =
                    Objects.requireNonNull(zone);
        }

        @Override
        public ZoneId getZone() {

            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {

            return new RecordingClock(
                    timestamp.get(),
                    zone
            );
        }

        @Override
        public Instant instant() {

            readCount.incrementAndGet();

            if (interruptOnRead) {

                Thread.currentThread().interrupt();
            }

            return timestamp.get();
        }

        private void setTimestamp(Instant timestamp) {

            this.timestamp.set(
                    Objects.requireNonNull(timestamp)
            );
        }

        private int readCount() {

            return readCount.get();
        }
    }

    // ========================================================
    // Q. Clock usage and consistency
    // ========================================================

    @Test
    void shouldNotReadClockDuringConstruction() {

        RecordingClock clock =
                new RecordingClock(CLAIMED_AT);

        new CommandExecutionEligibility(
                clock,
                DEFAULT_MARGIN
        );

        assertEquals(0, clock.readCount());
    }

    @Test
    void shouldReadClockExactlyOnceForValidAssignment() {

        RecordingClock clock =
                new RecordingClock(CLAIMED_AT);

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility(
                        clock,
                        DEFAULT_MARGIN
                );

        assertDoesNotThrow(
                () -> policy.validate(
                        validIdentity(),
                        validAssignment()
                )
        );

        assertEquals(1, clock.readCount());
    }

    @Test
    void shouldNotReadClockForMismatchedNode() {

        RecordingClock clock =
                new RecordingClock(CLAIMED_AT);

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility(
                        clock,
                        DEFAULT_MARGIN
                );

        assertRejected(
                policy,
                identity(OTHER_NODE_ID, 1L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );

        assertEquals(0, clock.readCount());
    }

    @Test
    void shouldNotReadClockForMismatchedEpoch() {

        RecordingClock clock =
                new RecordingClock(CLAIMED_AT);

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility(
                        clock,
                        DEFAULT_MARGIN
                );

        assertRejected(
                policy,
                identity(NODE_ID, 2L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .REGISTRATION_EPOCH_MISMATCH
        );

        assertEquals(0, clock.readCount());
    }

    @Test
    void shouldReadClockOnceForExpiredLease() {

        RecordingClock clock =
                new RecordingClock(LEASE_EXPIRES_AT);

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility(
                        clock,
                        DEFAULT_MARGIN
                );

        assertRejected(
                policy,
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .LEASE_EXPIRED
        );

        assertEquals(1, clock.readCount());
    }

    @Test
    void shouldReadClockOnceForExpiredCommand() {

        RecordingClock clock =
                new RecordingClock(COMMAND_EXPIRES_AT);

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility(
                        clock,
                        DEFAULT_MARGIN
                );

        assertRejected(
                policy,
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .COMMAND_EXPIRED
        );

        assertEquals(1, clock.readCount());
    }

    @Test
    void shouldReadFreshTimestampForEachValidation() {

        RecordingClock clock =
                new RecordingClock(CLAIMED_AT);

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility(
                        clock,
                        DEFAULT_MARGIN
                );

        AgentIdentity identity = validIdentity();

        AgentCommandAssignment assignment =
                validAssignment();

        assertDoesNotThrow(
                () -> policy.validate(
                        identity,
                        assignment
                )
        );

        clock.setTimestamp(
                CLAIMED_AT.plusSeconds(29)
        );

        assertRejected(
                policy,
                identity,
                assignment,
                CommandExecutionIneligibilityReason
                        .INSUFFICIENT_LEASE_TIME
        );

        clock.setTimestamp(
                LEASE_EXPIRES_AT
        );

        assertRejected(
                policy,
                identity,
                assignment,
                CommandExecutionIneligibilityReason
                        .LEASE_EXPIRED
        );

        clock.setTimestamp(
                COMMAND_EXPIRES_AT
        );

        assertRejected(
                policy,
                identity,
                assignment,
                CommandExecutionIneligibilityReason
                        .COMMAND_EXPIRED
        );

        assertEquals(4, clock.readCount());
    }

    @Test
    void shouldRejectBackwardClockAdjustmentBeforeClaim() {

        RecordingClock clock =
                new RecordingClock(
                        CLAIMED_AT.plusSeconds(10)
                );

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility(
                        clock,
                        DEFAULT_MARGIN
                );

        assertDoesNotThrow(
                () -> policy.validate(
                        validIdentity(),
                        validAssignment()
                )
        );

        clock.setTimestamp(
                CLAIMED_AT.minusNanos(1)
        );

        assertRejected(
                policy,
                validIdentity(),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .CLAIM_TIMESTAMP_IN_FUTURE
        );

        assertEquals(2, clock.readCount());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UTC",
            "Asia/Kolkata",
            "America/New_York",
            "Europe/London",
            "Asia/Tokyo"
    })
    void shouldBeIndependentOfClockTimeZone(
            String zoneId
    ) {

        Clock clock = Clock.fixed(
                CLAIMED_AT.plusSeconds(10),
                ZoneId.of(zoneId)
        );

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility(
                        clock,
                        DEFAULT_MARGIN
                );

        assertDoesNotThrow(
                () -> policy.validate(
                        validIdentity(),
                        validAssignment()
                )
        );
    }

    // ========================================================
    // R. Dedicated interruption test helper
    // ========================================================

    @FunctionalInterface
    private interface InterruptibleTest {

        void run() throws Exception;
    }

    private static void runOnDedicatedThread(
            InterruptibleTest test
    ) throws Exception {

        FutureTask<Void> task =
                new FutureTask<>(() -> {

                    try {

                        test.run();

                    } finally {

                        Thread.interrupted();
                    }

                    return null;
                });

        Thread worker = Thread.ofPlatform()
                .daemon(true)
                .name("execution-eligibility-test")
                .unstarted(task);

        worker.start();

        try {

            task.get(
                    5,
                    TimeUnit.SECONDS
            );

        } finally {

            worker.interrupt();

            worker.join(5000);

            assertFalse(
                    worker.isAlive(),
                    "Eligibility test worker did not terminate"
            );
        }
    }

    // ========================================================
    // S. Cooperative interruption handling
    // ========================================================

    @Test
    void shouldRejectPreInterruptedValidation()
            throws Exception {

        runOnDedicatedThread(() -> {

            RecordingClock clock =
                    new RecordingClock(CLAIMED_AT);

            CommandExecutionEligibility policy =
                    new CommandExecutionEligibility(
                            clock,
                            DEFAULT_MARGIN
                    );

            Thread.currentThread().interrupt();

            InterruptedException exception =
                    assertThrows(
                            InterruptedException.class,
                            () -> policy.validate(
                                    validIdentity(),
                                    validAssignment()
                            )
                    );

            assertEquals(
                    "Command eligibility validation interrupted",
                    exception.getMessage()
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(0, clock.readCount());
        });
    }

    @Test
    void shouldPrioritizeInterruptionOverNodeMismatch()
            throws Exception {

        runOnDedicatedThread(() -> {

            CommandExecutionEligibility policy =
                    policyAt(CLAIMED_AT);

            Thread.currentThread().interrupt();

            assertThrows(
                    InterruptedException.class,
                    () -> policy.validate(
                            identity(OTHER_NODE_ID, 1L),
                            validAssignment()
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );
        });
    }

    @Test
    void shouldPrioritizeInterruptionOverEpochMismatch()
            throws Exception {

        runOnDedicatedThread(() -> {

            CommandExecutionEligibility policy =
                    policyAt(CLAIMED_AT);

            Thread.currentThread().interrupt();

            assertThrows(
                    InterruptedException.class,
                    () -> policy.validate(
                            identity(NODE_ID, 2L),
                            validAssignment()
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );
        });
    }

    @Test
    void shouldPrioritizeInterruptionOverExpiredLease()
            throws Exception {

        runOnDedicatedThread(() -> {

            CommandExecutionEligibility policy =
                    policyAt(LEASE_EXPIRES_AT);

            Thread.currentThread().interrupt();

            assertThrows(
                    InterruptedException.class,
                    () -> policy.validate(
                            validIdentity(),
                            validAssignment()
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );
        });
    }

    @Test
    void shouldDetectInterruptionDuringClockRead()
            throws Exception {

        runOnDedicatedThread(() -> {

            RecordingClock clock =
                    new RecordingClock(CLAIMED_AT);

            clock.interruptOnRead = true;

            CommandExecutionEligibility policy =
                    new CommandExecutionEligibility(
                            clock,
                            DEFAULT_MARGIN
                    );

            InterruptedException exception =
                    assertThrows(
                            InterruptedException.class,
                            () -> policy.validate(
                                    validIdentity(),
                                    validAssignment()
                            )
                    );

            assertEquals(
                    "Command eligibility validation interrupted",
                    exception.getMessage()
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(1, clock.readCount());
        });
    }

    @Test
    void shouldNotInterruptNormalValidationThread() {

        assertFalse(
                Thread.currentThread().isInterrupted()
        );

        assertDoesNotThrow(
                () -> policyAt(CLAIMED_AT)
                        .validate(
                                validIdentity(),
                                validAssignment()
                        )
        );

        assertFalse(
                Thread.currentThread().isInterrupted()
        );
    }

    @Test
    void shouldAllowValidationAfterInterruptFlagIsCleared()
            throws Exception {

        runOnDedicatedThread(() -> {

            CommandExecutionEligibility policy =
                    policyAt(CLAIMED_AT);

            Thread.currentThread().interrupt();

            assertThrows(
                    InterruptedException.class,
                    () -> policy.validate(
                            validIdentity(),
                            validAssignment()
                    )
            );

            assertTrue(Thread.interrupted());

            assertFalse(
                    Thread.currentThread().isInterrupted()
            );

            assertDoesNotThrow(
                    () -> policy.validate(
                            validIdentity(),
                            validAssignment()
                    )
            );
        });
    }

    // ========================================================
    // T. Assignment integrity and responsibility boundaries
    // ========================================================

    @Test
    void shouldNotModifyAssignmentAfterSuccessfulValidation() {

        AgentCommandAssignment assignment =
                validAssignment();

        AgentCommandAssignment original =
                validAssignment();

        assertDoesNotThrow(
                () -> policyAt(CLAIMED_AT)
                        .validate(
                                validIdentity(),
                                assignment
                        )
        );

        assertEquals(
                original,
                assignment
        );
    }

    @Test
    void shouldNotModifyAssignmentAfterRejectedValidation() {

        AgentCommandAssignment assignment =
                validAssignment();

        AgentCommandAssignment original =
                validAssignment();

        assertRejected(
                policyAt(LEASE_EXPIRES_AT),
                validIdentity(),
                assignment,
                CommandExecutionIneligibilityReason
                        .LEASE_EXPIRED
        );

        assertEquals(
                original,
                assignment
        );
    }

    @Test
    void shouldKeepEligibilityIndependentOfPayloadSemantics() {

        AgentCommandAssignment assignment =
                new AgentCommandAssignment(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        1L,
                        CommandType.NO_OP,
                        CommandLimits.PAYLOAD_VERSION_1,
                        MAPPER.createObjectNode()
                                .put("unexpected", true),
                        1,
                        3,
                        LEASE_TOKEN,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                );

        // Eligibility checks identity and time only.
        // Command-specific validation belongs to the executor.

        assertDoesNotThrow(
                () -> policyAt(CLAIMED_AT)
                        .validate(
                                validIdentity(),
                                assignment
                        )
        );
    }

    // ========================================================
    // U. Diagnostic security
    // ========================================================

    @Test
    void shouldNotExposeIdentityOrAssignmentSecrets() {

        CommandExecutionIneligibilityException exception =
                assertThrows(
                        CommandExecutionIneligibilityException.class,
                        () -> policyAt(LEASE_EXPIRES_AT)
                                .validate(
                                        validIdentity(),
                                        validAssignment()
                                )
                );

        String diagnostic =
                exception.getMessage()
                        + " "
                        + exception.toString();

        assertFalse(diagnostic.contains(CREDENTIAL));

        assertFalse(diagnostic.contains(LEASE_TOKEN));

        assertFalse(
                diagnostic.contains(COMMAND_ID.toString())
        );

        assertFalse(
                diagnostic.contains(ATTEMPT_ID.toString())
        );

        assertFalse(
                diagnostic.contains(NODE_ID.toString())
        );

        assertFalse(
                diagnostic.contains(
                        CLAIMED_AT.toString()
                )
        );

        assertNull(exception.getCause());
    }

    // ========================================================
    // V. Independent repeated validation
    // ========================================================

    @Test
    void shouldSupportRepeatedEligibleValidation() {

        CommandExecutionEligibility policy =
                policyAt(CLAIMED_AT);

        AgentIdentity identity =
                validIdentity();

        AgentCommandAssignment assignment =
                validAssignment();

        for (int index = 0;
                index < 100;
                index++) {

            assertDoesNotThrow(
                    () -> policy.validate(
                            identity,
                            assignment
                    )
            );
        }
    }

    @Test
    void shouldAcceptValidIdentityAfterIdentityRejection() {

        CommandExecutionEligibility policy =
                policyAt(CLAIMED_AT);

        assertRejected(
                policy,
                identity(OTHER_NODE_ID, 1L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );

        assertDoesNotThrow(
                () -> policy.validate(
                        validIdentity(),
                        validAssignment()
                )
        );
    }

    @Test
    void shouldRejectInvalidIdentityAfterSuccessfulValidation() {

        CommandExecutionEligibility policy =
                policyAt(CLAIMED_AT);

        assertDoesNotThrow(
                () -> policy.validate(
                        validIdentity(),
                        validAssignment()
                )
        );

        assertRejected(
                policy,
                identity(NODE_ID, 2L),
                validAssignment(),
                CommandExecutionIneligibilityReason
                        .REGISTRATION_EPOCH_MISMATCH
        );
    }

    @Test
    void shouldNotCachePreviousEligibilityDecision() {

        RecordingClock clock =
                new RecordingClock(CLAIMED_AT);

        CommandExecutionEligibility policy =
                new CommandExecutionEligibility(
                        clock,
                        DEFAULT_MARGIN
                );

        for (int index = 0;
                index < 25;
                index++) {

            clock.setTimestamp(CLAIMED_AT);

            assertDoesNotThrow(
                    () -> policy.validate(
                            validIdentity(),
                            validAssignment()
                    )
            );

            clock.setTimestamp(LEASE_EXPIRES_AT);

            assertRejected(
                    policy,
                    validIdentity(),
                    validAssignment(),
                    CommandExecutionIneligibilityReason
                            .LEASE_EXPIRED
            );
        }

        assertEquals(50, clock.readCount());
    }
}