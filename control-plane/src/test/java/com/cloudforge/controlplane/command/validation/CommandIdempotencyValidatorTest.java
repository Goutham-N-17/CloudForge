package com.cloudforge.controlplane.command.validation;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandStatus;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.exception.CommandCreationException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandIdempotencyValidatorTest {

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final Instant NOW =
            Instant.parse("2026-12-10T09:00:00.123456Z");

    private static final Duration INITIAL_DELAY =
            Duration.ofSeconds(10);

    private static final Duration VALIDITY =
            Duration.ofMinutes(5);

    private static final int PRIORITY = 20;

    private static final int MAX_ATTEMPTS = 3;

    private final CommandIdempotencyValidator validator =
            new CommandIdempotencyValidator();

    private UUID nodeId;

    private UUID key;

    private JsonNode payload;

    private CommandCreationRequest request;

    private Command command;

    // ========================================================
    // A. Test initialization
    // ========================================================

    @BeforeEach
    void setUp() {

        nodeId = UUID.randomUUID();

        key = UUID.randomUUID();

        payload = MAPPER.createObjectNode()
                .put("message", "Original command");

        request = new CommandCreationRequest(
                nodeId,
                CommandType.NO_OP,
                payload,
                1,
                key,
                PRIORITY,
                MAX_ATTEMPTS,
                INITIAL_DELAY,
                VALIDITY
        );

        command = Command.createPending(
                UUID.randomUUID(),
                nodeId,
                CommandType.NO_OP,
                payload,
                1,
                key,
                PRIORITY,
                MAX_ATTEMPTS,
                NOW.plus(INITIAL_DELAY),
                NOW.plus(VALIDITY),
                NOW
        );
    }

    // ========================================================
    // B. Assertion helpers
    // ========================================================

    private void assertCompatible(
            Command existing
    ) {

        assertTrue(
                validator.isCompatible(
                        request,
                        existing
                )
        );

        assertDoesNotThrow(
                () -> validator.validate(
                        request,
                        existing
                )
        );
    }

    private void assertIncompatible(
            Command existing
    ) {

        assertFalse(
                validator.isCompatible(
                        request,
                        existing
                )
        );

        CommandCreationException exception =
                assertThrows(
                        CommandCreationException.class,
                        () -> validator.validate(
                                request,
                                existing
                        )
                );

        assertEquals(
                CommandCreationException.Reason
                        .IDEMPOTENCY_CONFLICT,
                exception.getReason()
        );
    }

    private Command matchingMock() {

        Command existing = mock(Command.class);

        when(existing.getIdempotencyKey())
                .thenReturn(key);

        when(existing.getNodeId())
                .thenReturn(nodeId);

        when(existing.getCommandType())
                .thenReturn(CommandType.NO_OP);

        when(existing.getPayload())
                .thenReturn(payload.deepCopy());

        when(existing.getPayloadVersion())
                .thenReturn(1);

        when(existing.getPriority())
                .thenReturn(PRIORITY);

        when(existing.getMaxAttempts())
                .thenReturn(MAX_ATTEMPTS);

        when(existing.getCreatedAt())
                .thenReturn(NOW);

        when(existing.getInitialAvailableAt())
                .thenReturn(NOW.plus(INITIAL_DELAY));

        when(existing.getExpiresAt())
                .thenReturn(NOW.plus(VALIDITY));

        return existing;
    }

    // ========================================================
    // C. Compatible requests
    // ========================================================

    @Test
    void shouldAcceptIdenticalCreationParameters() {

        assertCompatible(command);
    }

    @Test
    void shouldAcceptStructurallyEqualJsonPayload() {

        Command existing = matchingMock();

        JsonNode separatePayload =
                MAPPER.createObjectNode()
                        .put(
                                "message",
                                "Original command"
                        );

        assertNotSame(payload, separatePayload);

        when(existing.getPayload())
                .thenReturn(separatePayload);

        assertCompatible(existing);
    }

    @Test
    void shouldCompareRelativeDurationsInsteadOfAbsoluteTimes() {

        Command existing = matchingMock();

        Instant differentCreationTime =
                NOW.plusSeconds(120);

        when(existing.getCreatedAt())
                .thenReturn(differentCreationTime);

        when(existing.getInitialAvailableAt())
                .thenReturn(
                        differentCreationTime.plus(
                                INITIAL_DELAY
                        )
                );

        when(existing.getExpiresAt())
                .thenReturn(
                        differentCreationTime.plus(
                                VALIDITY
                        )
                );

        assertCompatible(existing);
    }

    // ========================================================
    // D. Immutable parameter mismatches
    // ========================================================

    @Test
    void shouldRejectDifferentIdempotencyKey() {

        Command existing = matchingMock();

        when(existing.getIdempotencyKey())
                .thenReturn(UUID.randomUUID());

        assertIncompatible(existing);
    }

    @Test
    void shouldRejectDifferentTargetNode() {

        Command existing = matchingMock();

        when(existing.getNodeId())
                .thenReturn(UUID.randomUUID());

        assertIncompatible(existing);
    }

    @Test
    void shouldRejectMissingCommandType() {

        Command existing = matchingMock();

        when(existing.getCommandType())
                .thenReturn(null);

        assertIncompatible(existing);
    }

    @Test
    void shouldRejectDifferentPayload() {

        Command existing = matchingMock();

        when(existing.getPayload())
                .thenReturn(
                        MAPPER.createObjectNode()
                                .put(
                                        "message",
                                        "Different command"
                                )
                );

        assertIncompatible(existing);
    }

    @Test
    void shouldRejectEmptyPayloadWhenOriginalContainsMessage() {

        Command existing = matchingMock();

        when(existing.getPayload())
                .thenReturn(MAPPER.createObjectNode());

        assertIncompatible(existing);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "original command",
            "Original Command",
            "Original command ",
            " Original command"
    })
    void shouldPreserveExactPayloadText(
            String message
    ) {

        Command existing = matchingMock();

        when(existing.getPayload())
                .thenReturn(
                        MAPPER.createObjectNode()
                                .put("message", message)
                );

        assertIncompatible(existing);
    }

    @Test
    void shouldRejectDifferentPayloadVersion() {

        Command existing = matchingMock();

        when(existing.getPayloadVersion())
                .thenReturn(2);

        assertIncompatible(existing);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 19, 21, 100})
    void shouldRejectDifferentPriority(
            int priority
    ) {

        Command existing = matchingMock();

        when(existing.getPriority())
                .thenReturn(priority);

        assertIncompatible(existing);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 4, 10})
    void shouldRejectDifferentMaximumAttempts(
            int attempts
    ) {

        Command existing = matchingMock();

        when(existing.getMaxAttempts())
                .thenReturn(attempts);

        assertIncompatible(existing);
    }

    // ========================================================
    // E. Original scheduling parameters
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 9, 11, 60})
    void shouldRejectDifferentInitialDelay(
            long seconds
    ) {

        Command existing = matchingMock();

        when(existing.getInitialAvailableAt())
                .thenReturn(NOW.plusSeconds(seconds));

        assertIncompatible(existing);
    }

    @Test
    void shouldRejectOneMicrosecondInitialDelayDifference() {

        Command existing = matchingMock();

        when(existing.getInitialAvailableAt())
                .thenReturn(
                        NOW.plus(INITIAL_DELAY)
                                .plusNanos(1000)
                );

        assertIncompatible(existing);
    }

    @ParameterizedTest
    @ValueSource(longs = {60, 299, 301, 600})
    void shouldRejectDifferentValidityDuration(
            long seconds
    ) {

        Command existing = matchingMock();

        when(existing.getExpiresAt())
                .thenReturn(NOW.plusSeconds(seconds));

        assertIncompatible(existing);
    }

    @Test
    void shouldRejectOneMicrosecondValidityDifference() {

        Command existing = matchingMock();

        when(existing.getExpiresAt())
                .thenReturn(
                        NOW.plus(VALIDITY)
                                .plusNanos(1000)
                );

        assertIncompatible(existing);
    }

    // ========================================================
    // F. Lifecycle-independent idempotency
    // ========================================================

    @Test
    void shouldAcceptCommandAfterClaiming() {

        command.markClaimed(
                NOW.plusSeconds(10)
        );

        assertEquals(
                CommandStatus.CLAIMED,
                command.getStatus()
        );

        assertCompatible(command);
    }

    @Test
    void shouldAcceptSuccessfullyCompletedCommand() {

        command.markClaimed(
                NOW.plusSeconds(10)
        );

        command.markSucceeded(
                NOW.plusSeconds(11)
        );

        assertEquals(
                CommandStatus.SUCCEEDED,
                command.getStatus()
        );

        assertCompatible(command);
    }

    @Test
    void shouldAcceptFailedCommand() {

        command.markClaimed(
                NOW.plusSeconds(10)
        );

        command.markFailed(
                NOW.plusSeconds(11)
        );

        assertEquals(
                CommandStatus.FAILED,
                command.getStatus()
        );

        assertCompatible(command);
    }

    @Test
    void shouldAcceptCancelledCommand() {

        command.cancel(
                NOW.plusSeconds(1)
        );

        assertEquals(
                CommandStatus.CANCELLED,
                command.getStatus()
        );

        assertCompatible(command);
    }

    @Test
    void shouldAcceptExpiredCommand() {

        command.markExpired(
                NOW.plus(VALIDITY)
        );

        assertEquals(
                CommandStatus.EXPIRED,
                command.getStatus()
        );

        assertCompatible(command);
    }

    @Test
    void shouldAcceptReconcilingCommand() {

        command.markClaimed(
                NOW.plusSeconds(10)
        );

        command.markReconciling(
                NOW.plusSeconds(40)
        );

        assertEquals(
                CommandStatus.RECONCILING,
                command.getStatus()
        );

        assertCompatible(command);
    }

    @Test
    void shouldAcceptCommandAfterRetryChangesAvailability() {

        command.markClaimed(
                NOW.plusSeconds(10)
        );

        command.scheduleRetry(
                NOW.plusSeconds(30),
                NOW.plusSeconds(11)
        );

        assertEquals(
                NOW.plusSeconds(30),
                command.getAvailableAt()
        );

        assertEquals(
                NOW.plus(INITIAL_DELAY),
                command.getInitialAvailableAt()
        );

        assertEquals(
                1,
                command.getAttemptCount()
        );

        assertCompatible(command);
    }

    @Test
    void shouldAcceptCommandAfterMultipleRetries() {

        command.markClaimed(
                NOW.plusSeconds(10)
        );

        command.scheduleRetry(
                NOW.plusSeconds(30),
                NOW.plusSeconds(11)
        );

        command.markClaimed(
                NOW.plusSeconds(30)
        );

        command.scheduleRetry(
                NOW.plusSeconds(60),
                NOW.plusSeconds(31)
        );

        assertEquals(
                NOW.plusSeconds(60),
                command.getAvailableAt()
        );

        assertEquals(
                2,
                command.getAttemptCount()
        );

        assertCompatible(command);
    }

    @Test
    void shouldNotCompareMutableExecutionState() {

        Command existing = matchingMock();

        assertCompatible(existing);

        verify(existing, never()).getStatus();

        verify(existing, never()).getAttemptCount();

        verify(existing, never()).getAvailableAt();

        verify(existing, never()).getCompletedAt();

        verify(existing, never()).getUpdatedAt();

        verify(existing, never()).getVersion();
    }

    // ========================================================
    // G. Required arguments
    // ========================================================

    @Test
    void shouldRejectNullRequest() {

        assertThrows(
                NullPointerException.class,
                () -> validator.isCompatible(
                        null,
                        command
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> validator.validate(
                        null,
                        command
                )
        );
    }

    @Test
    void shouldRejectNullExistingCommand() {

        assertThrows(
                NullPointerException.class,
                () -> validator.isCompatible(
                        request,
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> validator.validate(
                        request,
                        null
                )
        );
    }
}