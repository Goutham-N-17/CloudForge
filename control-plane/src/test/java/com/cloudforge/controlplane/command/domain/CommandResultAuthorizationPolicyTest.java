package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;
import com.cloudforge.controlplane.command.security.CommandLeaseTokenService;

import com.cloudforge.controlplane.node.entity.Node;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandResultAuthorizationPolicyTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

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

    private static final UUID OTHER_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440099"
            );

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String LEASE_HASH =
            "a".repeat(64);

    private static final long CURRENT_EPOCH = 2L;

    private static final int CURRENT_ATTEMPT = 2;

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T10:00:00Z");

    private static final Instant LEASE_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(30);

    private static final Instant COMMAND_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(300);

    private static final Instant VALID_COMPLETION_TIME =
            CLAIMED_AT.plusSeconds(10);

    private CommandLeaseTokenService leaseTokenService;

    private CommandResultAuthorizationPolicy policy;

    private Node node;

    private Command command;

    private CommandAttempt attempt;

    // ========================================================
    // B. Setup
    // ========================================================

    @BeforeEach
    void setUp() {

        leaseTokenService =
                mock(CommandLeaseTokenService.class);

        node = mock(Node.class);

        command = mock(Command.class);

        attempt = mock(CommandAttempt.class);

        policy = new CommandResultAuthorizationPolicy(
                leaseTokenService
        );

        configureIdentity();

        configureLifecycle();

        configureExpirationBehavior();
    }

    private void configureIdentity() {

        when(node.getId())
                .thenReturn(NODE_ID);

        when(node.getRegistrationEpoch())
                .thenReturn(CURRENT_EPOCH);

        when(command.getId())
                .thenReturn(COMMAND_ID);

        when(command.getNodeId())
                .thenReturn(NODE_ID);

        when(command.getAttemptCount())
                .thenReturn(CURRENT_ATTEMPT);

        when(attempt.getId())
                .thenReturn(ATTEMPT_ID);

        when(attempt.getCommandId())
                .thenReturn(COMMAND_ID);

        when(attempt.getAttemptNumber())
                .thenReturn(CURRENT_ATTEMPT);

        when(attempt.getLeaseTokenHash())
                .thenReturn(LEASE_HASH);

        when(attempt.getRegistrationEpoch())
                .thenReturn(CURRENT_EPOCH);

        when(attempt.matchesRegistrationEpoch(anyLong()))
                .thenAnswer(invocation ->
                        invocation.getArgument(0, Long.class)
                                == CURRENT_EPOCH
                );

        when(leaseTokenService.matches(
                LEASE_TOKEN,
                LEASE_HASH
        )).thenReturn(true);
    }

    private void configureLifecycle() {

        when(command.getStatus())
                .thenReturn(CommandStatus.CLAIMED);

        when(attempt.getStatus())
                .thenReturn(CommandAttemptStatus.CLAIMED);

        when(command.getUpdatedAt())
                .thenReturn(CLAIMED_AT);

        when(attempt.getUpdatedAt())
                .thenReturn(CLAIMED_AT);

        when(attempt.getClaimedAt())
                .thenReturn(CLAIMED_AT);

        when(command.getExpiresAt())
                .thenReturn(COMMAND_EXPIRES_AT);

        when(attempt.getLeaseExpiresAt())
                .thenReturn(LEASE_EXPIRES_AT);
    }

    private void configureExpirationBehavior() {

        when(command.isExpiredAt(any(Instant.class)))
                .thenAnswer(invocation -> {

                    Instant time =
                            invocation.getArgument(0);

                    return !time.isBefore(
                            command.getExpiresAt()
                    );
                });

        when(attempt.isLeaseExpiredAt(any(Instant.class)))
                .thenAnswer(invocation -> {

                    Instant time =
                            invocation.getArgument(0);

                    return !time.isBefore(
                            attempt.getLeaseExpiresAt()
                    );
                });
    }

    // ========================================================
    // C. Request fixtures
    // ========================================================

    private static CommandResultRequest request() {

        return request(
                ATTEMPT_ID,
                CURRENT_EPOCH,
                LEASE_TOKEN
        );
    }

    private static CommandResultRequest request(
            UUID attemptId,
            long epoch,
            String leaseToken
    ) {

        return new CommandResultRequest(
                attemptId,
                epoch,
                leaseToken,
                CommandAttemptStatus.SUCCEEDED,
                JsonNodeFactory.instance
                        .objectNode()
                        .put("acknowledged", true),
                null,
                null
        );
    }

    private static CommandResultRequest failedRequest() {

        return new CommandResultRequest(
                ATTEMPT_ID,
                CURRENT_EPOCH,
                LEASE_TOKEN,
                CommandAttemptStatus.FAILED,
                null,
                "EXECUTION_FAILED",
                "Command execution failed"
        );
    }

    // ========================================================
    // D. Assertion helpers
    // ========================================================

    private void assertAuthorizationRejected(
            CommandResultRequest request,
            CommandResultRejectionReason expectedReason
    ) {

        CommandResultRejectedException exception =
                assertThrows(
                        CommandResultRejectedException.class,
                        () -> policy.validateAuthorization(
                                node,
                                command,
                                attempt,
                                request
                        )
                );

        assertRejection(exception, expectedReason);
    }

    private void assertEligibilityRejected(
            Instant completionTime,
            CommandResultRejectionReason expectedReason
    ) {

        CommandResultRejectedException exception =
                assertThrows(
                        CommandResultRejectedException.class,
                        () -> policy.validateNewResultEligibility(
                                command,
                                attempt,
                                completionTime
                        )
                );

        assertRejection(exception, expectedReason);
    }

    private static void assertRejection(
            CommandResultRejectedException exception,
            CommandResultRejectionReason expectedReason
    ) {

        assertAll(
                () -> assertSame(
                        expectedReason,
                        exception.reason()
                ),

                () -> assertEquals(
                        "Command result submission rejected: "
                                + expectedReason.name(),
                        exception.getMessage()
                ),

                () -> assertNull(
                        exception.getCause()
                ),

                () -> assertFalse(
                        exception.toString()
                                .contains(LEASE_TOKEN)
                ),

                () -> assertFalse(
                        exception.toString()
                                .contains(LEASE_HASH)
                )
        );
    }

    // ========================================================
    // E. Constructor validation — 1 test
    // ========================================================

    @Test
    void shouldRejectNullLeaseTokenService() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandResultAuthorizationPolicy(
                        null
                )
        );
    }

    // ========================================================
    // F. Null authorization inputs — 4 tests
    // ========================================================

    @Test
    void shouldRejectNullNode() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateAuthorization(
                        null,
                        command,
                        attempt,
                        request()
                )
        );

        verifyNoInteractions(leaseTokenService);
    }

    @Test
    void shouldRejectNullCommand() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateAuthorization(
                        node,
                        null,
                        attempt,
                        request()
                )
        );

        verifyNoInteractions(leaseTokenService);
    }

    @Test
    void shouldRejectNullAttempt() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateAuthorization(
                        node,
                        command,
                        null,
                        request()
                )
        );

        verifyNoInteractions(leaseTokenService);
    }

    @Test
    void shouldRejectNullRequest() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateAuthorization(
                        node,
                        command,
                        attempt,
                        null
                )
        );

        verifyNoInteractions(leaseTokenService);
    }

    // ========================================================
    // G. Valid authorization — 1 test
    // ========================================================

    @Test
    void shouldAuthorizeMatchingExecutionIdentity() {

        assertDoesNotThrow(
                () -> policy.validateAuthorization(
                        node,
                        command,
                        attempt,
                        request()
                )
        );

        verify(leaseTokenService, times(1))
                .matches(
                        LEASE_TOKEN,
                        LEASE_HASH
                );

        verifyNoMoreInteractions(leaseTokenService);
    }

    // ========================================================
    // H. Command ownership — 1 test
    // ========================================================

    @Test
    void shouldRejectCommandOwnedByAnotherNode() {

        when(command.getNodeId())
                .thenReturn(OTHER_ID);

        assertAuthorizationRejected(
                request(),
                CommandResultRejectionReason
                        .COMMAND_OWNERSHIP_MISMATCH
        );

        verifyNoInteractions(leaseTokenService);
    }

    // ========================================================
    // I. Attempt identity — 2 tests
    // ========================================================

    @Test
    void shouldRejectAttemptBelongingToAnotherCommand() {

        when(attempt.getCommandId())
                .thenReturn(OTHER_ID);

        assertAuthorizationRejected(
                request(),
                CommandResultRejectionReason
                        .ATTEMPT_NOT_FOUND
        );

        verifyNoInteractions(leaseTokenService);
    }

    @Test
    void shouldRejectMismatchedAttemptIdentifier() {

        CommandResultRequest mismatchedRequest =
                request(
                        OTHER_ID,
                        CURRENT_EPOCH,
                        LEASE_TOKEN
                );

        assertAuthorizationRejected(
                mismatchedRequest,
                CommandResultRejectionReason
                        .ATTEMPT_NOT_FOUND
        );

        verifyNoInteractions(leaseTokenService);
    }

    // ========================================================
    // J. Lease token authorization — 2 tests
    // ========================================================

    @Test
    void shouldRejectIncorrectLeaseToken() {

        String incorrectToken =
                "C".repeat(42) + "A";

        when(leaseTokenService.matches(
                incorrectToken,
                LEASE_HASH
        )).thenReturn(false);

        assertAuthorizationRejected(
                request(
                        ATTEMPT_ID,
                        CURRENT_EPOCH,
                        incorrectToken
                ),

                CommandResultRejectionReason
                        .INVALID_LEASE_TOKEN
        );

        verify(leaseTokenService)
                .matches(
                        incorrectToken,
                        LEASE_HASH
                );
    }

    @Test
    void shouldRejectLeaseHashVerificationFailure() {

        when(leaseTokenService.matches(
                LEASE_TOKEN,
                LEASE_HASH
        )).thenReturn(false);

        assertAuthorizationRejected(
                request(),

                CommandResultRejectionReason
                        .INVALID_LEASE_TOKEN
        );
    }

    // ========================================================
    // K. Registration epoch fencing — 4 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            3L
    })
    void shouldRejectMismatchedSubmittedEpoch(
            long epoch
    ) {

        assertAuthorizationRejected(
                request(
                        ATTEMPT_ID,
                        epoch,
                        LEASE_TOKEN
                ),

                CommandResultRejectionReason
                        .REGISTRATION_EPOCH_MISMATCH
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            3L
    })
    void shouldRejectMismatchedPersistedAttemptEpoch(
            long attemptEpoch
    ) {

        when(attempt.getRegistrationEpoch())
                .thenReturn(attemptEpoch);

        when(attempt.matchesRegistrationEpoch(anyLong()))
                .thenAnswer(invocation ->
                        invocation.getArgument(0, Long.class)
                                == attemptEpoch
                );

        assertAuthorizationRejected(
                request(),

                CommandResultRejectionReason
                        .ATTEMPT_EPOCH_MISMATCH
        );
    }

    // ========================================================
    // L. Current attempt validation — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            3
    })
    void shouldRejectNonCurrentAttemptNumber(
            int attemptNumber
    ) {

        when(attempt.getAttemptNumber())
                .thenReturn(attemptNumber);

        assertAuthorizationRejected(
                request(),

                CommandResultRejectionReason
                        .STALE_ATTEMPT
        );
    }

    // ========================================================
    // M. Terminal replay authorization — 2 tests
    // ========================================================

    @Test
    void shouldAuthorizeSuccessfulTerminalReplayIdentity() {

        when(command.getStatus())
                .thenReturn(CommandStatus.SUCCEEDED);

        when(attempt.getStatus())
                .thenReturn(CommandAttemptStatus.SUCCEEDED);

        assertDoesNotThrow(
                () -> policy.validateAuthorization(
                        node,
                        command,
                        attempt,
                        request()
                )
        );

        verify(command, never())
                .isExpiredAt(any(Instant.class));

        verify(attempt, never())
                .isLeaseExpiredAt(any(Instant.class));
    }

    @Test
    void shouldAuthorizeFailedTerminalReplayIdentity() {

        when(command.getStatus())
                .thenReturn(CommandStatus.FAILED);

        when(attempt.getStatus())
                .thenReturn(CommandAttemptStatus.FAILED);

        assertDoesNotThrow(
                () -> policy.validateAuthorization(
                        node,
                        command,
                        attempt,
                        failedRequest()
                )
        );

        verify(command, never())
                .isExpiredAt(any(Instant.class));

        verify(attempt, never())
                .isLeaseExpiredAt(any(Instant.class));
    }

    // ========================================================
    // N. Null eligibility inputs — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullEligibilityCommand() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateNewResultEligibility(
                        null,
                        attempt,
                        VALID_COMPLETION_TIME
                )
        );
    }

    @Test
    void shouldRejectNullEligibilityAttempt() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateNewResultEligibility(
                        command,
                        null,
                        VALID_COMPLETION_TIME
                )
        );
    }

    @Test
    void shouldRejectNullCompletionTime() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateNewResultEligibility(
                        command,
                        attempt,
                        null
                )
        );
    }

    // ========================================================
    // O. Command lifecycle states — 6 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandStatus.class,
            names = {
                    "PENDING",
                    "SUCCEEDED",
                    "FAILED",
                    "RECONCILING",
                    "CANCELLED",
                    "EXPIRED"
            }
    )
    void shouldRejectNonClaimedCommand(
            CommandStatus status
    ) {

        when(command.getStatus())
                .thenReturn(status);

        assertEligibilityRejected(
                VALID_COMPLETION_TIME,

                CommandResultRejectionReason
                        .COMMAND_NOT_CLAIMED
        );
    }

    // ========================================================
    // P. Attempt lifecycle states — 4 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {
                    "SUCCEEDED",
                    "FAILED",
                    "LEASE_EXPIRED",
                    "CANCELLED"
            }
    )
    void shouldRejectNonClaimedAttempt(
            CommandAttemptStatus status
    ) {

        when(attempt.getStatus())
                .thenReturn(status);

        assertEligibilityRejected(
                VALID_COMPLETION_TIME,

                CommandResultRejectionReason
                        .ATTEMPT_NOT_CLAIMED
        );
    }

    // ========================================================
    // Q. Valid completion timestamps — 4 tests
    // ========================================================

    @Test
    void shouldAcceptCompletionAtClaimTimestamp() {

        assertDoesNotThrow(
                () -> policy.validateNewResultEligibility(
                        command,
                        attempt,
                        CLAIMED_AT
                )
        );
    }

    @Test
    void shouldAcceptCompletionInsideLeaseWindow() {

        assertDoesNotThrow(
                () -> policy.validateNewResultEligibility(
                        command,
                        attempt,
                        VALID_COMPLETION_TIME
                )
        );
    }

    @Test
    void shouldAcceptCompletionOneMicrosecondBeforeLeaseExpiry() {

        Instant completionTime =
                LEASE_EXPIRES_AT.minus(
                        1,
                        ChronoUnit.MICROS
                );

        assertDoesNotThrow(
                () -> policy.validateNewResultEligibility(
                        command,
                        attempt,
                        completionTime
                )
        );
    }

    @Test
    void shouldNormalizeCompletionTimeToMicroseconds() {

        Instant original =
                CLAIMED_AT.plusSeconds(10)
                        .plusNanos(123456789);

        Instant normalized =
                original.truncatedTo(
                        ChronoUnit.MICROS
                );

        assertDoesNotThrow(
                () -> policy.validateNewResultEligibility(
                        command,
                        attempt,
                        original
                )
        );

        verify(command)
                .isExpiredAt(normalized);

        verify(attempt)
                .isLeaseExpiredAt(normalized);
    }

    // ========================================================
    // R. Invalid completion timestamps — 3 tests
    // ========================================================

    @Test
    void shouldRejectCompletionBeforeClaimTimestamp() {

        Instant completionTime =
                CLAIMED_AT.minus(
                        1,
                        ChronoUnit.MICROS
                );

        assertEligibilityRejected(
                completionTime,

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    @Test
    void shouldRejectCompletionBeforeCommandUpdate() {

        when(command.getUpdatedAt())
                .thenReturn(
                        VALID_COMPLETION_TIME.plus(
                                1,
                                ChronoUnit.MICROS
                        )
                );

        assertEligibilityRejected(
                VALID_COMPLETION_TIME,

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    @Test
    void shouldRejectCompletionBeforeAttemptUpdate() {

        when(attempt.getUpdatedAt())
                .thenReturn(
                        VALID_COMPLETION_TIME.plus(
                                1,
                                ChronoUnit.MICROS
                        )
                );

        assertEligibilityRejected(
                VALID_COMPLETION_TIME,

                CommandResultRejectionReason
                        .INVALID_COMPLETION_TIME
        );
    }

    // ========================================================
    // S. Lease expiration boundaries — 3 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            1L,
            1000000L
    })
    void shouldRejectCompletionAtOrAfterLeaseExpiration(
            long microsecondsAfterExpiration
    ) {

        Instant completionTime =
                LEASE_EXPIRES_AT.plus(
                        microsecondsAfterExpiration,
                        ChronoUnit.MICROS
                );

        assertEligibilityRejected(
                completionTime,

                CommandResultRejectionReason
                        .LEASE_EXPIRED
        );
    }

    // ========================================================
    // T. Command expiration boundaries — 3 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            1L,
            1000000L
    })
    void shouldRejectCompletionAtOrAfterCommandExpiration(
            long microsecondsAfterExpiration
    ) {

        Instant completionTime =
                COMMAND_EXPIRES_AT.plus(
                        microsecondsAfterExpiration,
                        ChronoUnit.MICROS
                );

        assertEligibilityRejected(
                completionTime,

                CommandResultRejectionReason
                        .COMMAND_EXPIRED
        );

        verify(attempt, never())
                .isLeaseExpiredAt(any(Instant.class));
    }

    // ========================================================
    // U. Validation precedence — 3 tests
    // ========================================================

    @Test
    void shouldValidateOwnershipBeforeLeaseAuthorization() {

        when(command.getNodeId())
                .thenReturn(OTHER_ID);

        when(leaseTokenService.matches(
                LEASE_TOKEN,
                LEASE_HASH
        )).thenReturn(false);

        assertAuthorizationRejected(
                request(),

                CommandResultRejectionReason
                        .COMMAND_OWNERSHIP_MISMATCH
        );

        verifyNoInteractions(leaseTokenService);
    }

    @Test
    void shouldValidateLeaseTokenBeforeEpochFencing() {

        when(leaseTokenService.matches(
                LEASE_TOKEN,
                LEASE_HASH
        )).thenReturn(false);

        assertAuthorizationRejected(
                request(
                        ATTEMPT_ID,
                        1L,
                        LEASE_TOKEN
                ),

                CommandResultRejectionReason
                        .INVALID_LEASE_TOKEN
        );

        verify(node, never())
                .getRegistrationEpoch();

        verify(attempt, never())
                .matchesRegistrationEpoch(anyLong());
    }

    @Test
    void shouldValidateLifecycleBeforeTemporalEligibility() {

        when(command.getStatus())
                .thenReturn(CommandStatus.CANCELLED);

        assertEligibilityRejected(
                COMMAND_EXPIRES_AT.plusSeconds(1),

                CommandResultRejectionReason
                        .COMMAND_NOT_CLAIMED
        );

        verify(command, never())
                .isExpiredAt(any(Instant.class));

        verify(attempt, never())
                .isLeaseExpiredAt(any(Instant.class));
    }

    // ========================================================
    // V. Entity mutation protection — 2 tests
    // ========================================================

    @Test
    void shouldNotModifyEntitiesDuringAuthorization() {

        policy.validateAuthorization(
                node,
                command,
                attempt,
                request()
        );

        verify(node).getId();

        verify(node).getRegistrationEpoch();

        verify(command).getNodeId();

        verify(command).getId();

        verify(command).getAttemptCount();

        verify(attempt).getCommandId();

        verify(attempt).getId();

        verify(attempt).getLeaseTokenHash();

        verify(attempt)
                .matchesRegistrationEpoch(
                        CURRENT_EPOCH
                );

        verify(attempt).getAttemptNumber();

        verifyNoMoreInteractions(
                node,
                command,
                attempt
        );
    }

    @Test
    void shouldNotModifyEntitiesDuringEligibilityValidation() {

        policy.validateNewResultEligibility(
                command,
                attempt,
                VALID_COMPLETION_TIME
        );

        verify(command).getStatus();

        verify(attempt).getStatus();

        verify(attempt).getClaimedAt();

        verify(command).getUpdatedAt();

        verify(attempt).getUpdatedAt();

        verify(command)
                .isExpiredAt(
                        VALID_COMPLETION_TIME
                );

        verify(attempt)
                .isLeaseExpiredAt(
                        VALID_COMPLETION_TIME
                );

        verify(command).getExpiresAt();

        verify(attempt).getLeaseExpiresAt();

        verifyNoMoreInteractions(
                command,
                attempt
        );

        verifyNoInteractions(
                node,
                leaseTokenService
        );
    }
}