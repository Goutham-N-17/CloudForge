package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.exception.CommandCreationException;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandCreationResultTest {

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final Instant NOW =
            Instant.parse("2026-12-10T07:30:00.123456Z");

    private static final Instant DEADLINE =
            NOW.plusSeconds(300);

    private static final UUID COMMAND_ID =
            UUID.randomUUID();

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID KEY =
            UUID.randomUUID();

    private Command newCommand() {

        return Command.createPending(
                COMMAND_ID,
                NODE_ID,
                CommandType.NO_OP,
                MAPPER.createObjectNode()
                        .put("message", "Result test"),
                1,
                KEY,
                0,
                3,
                NOW,
                DEADLINE,
                NOW
        );
    }

    private CommandCreationResult createResult(
            CommandStatus status,
            int attemptCount,
            int maxAttempts,
            Instant availableAt,
            Instant expiresAt,
            Instant completedAt,
            boolean newlyCreated
    ) {

        return new CommandCreationResult(
                COMMAND_ID,
                NODE_ID,
                CommandType.NO_OP,
                KEY,
                status,
                attemptCount,
                maxAttempts,
                availableAt,
                expiresAt,
                NOW,
                completedAt,
                newlyCreated
        );
    }

    // ========================================================
    // A. Successful creation
    // ========================================================

    @Test
    void shouldCreateResultFromNewCommand() {

        Command command = newCommand();

        CommandCreationResult result =
                CommandCreationResult.from(
                        command,
                        true
                );

        assertEquals(COMMAND_ID, result.commandId());

        assertEquals(NODE_ID, result.nodeId());

        assertEquals(
                CommandType.NO_OP,
                result.commandType()
        );

        assertEquals(KEY, result.idempotencyKey());

        assertEquals(
                CommandStatus.PENDING,
                result.status()
        );

        assertEquals(0, result.attemptCount());

        assertEquals(3, result.maxAttempts());

        assertEquals(NOW, result.availableAt());

        assertEquals(NOW, result.createdAt());

        assertEquals(DEADLINE, result.expiresAt());

        assertNull(result.completedAt());

        assertTrue(result.newlyCreated());

        assertFalse(result.isIdempotentReplay());
    }

    @Test
    void shouldReturnExistingPendingCommandAsReplay() {

        CommandCreationResult result =
                CommandCreationResult.from(
                        newCommand(),
                        false
                );

        assertFalse(result.newlyCreated());

        assertTrue(result.isIdempotentReplay());

        assertEquals(COMMAND_ID, result.commandId());
    }

    @Test
    void shouldReturnCurrentSuccessfulCommandState() {

        Command command = newCommand();

        command.markClaimed(NOW);

        Instant completedAt =
                NOW.plusSeconds(5);

        command.markSucceeded(completedAt);

        CommandCreationResult result =
                CommandCreationResult.from(
                        command,
                        false
                );

        assertEquals(
                CommandStatus.SUCCEEDED,
                result.status()
        );

        assertEquals(1, result.attemptCount());

        assertEquals(
                completedAt,
                result.completedAt()
        );

        assertTrue(result.isIdempotentReplay());
    }

    @Test
    void shouldReturnCurrentRetryAvailability() {

        Command command = newCommand();

        command.markClaimed(NOW);

        command.scheduleRetry(
                NOW.plusSeconds(20),
                NOW.plusSeconds(5)
        );

        CommandCreationResult result =
                CommandCreationResult.from(
                        command,
                        false
                );

        assertEquals(
                CommandStatus.PENDING,
                result.status()
        );

        assertEquals(1, result.attemptCount());

        assertEquals(
                NOW.plusSeconds(20),
                result.availableAt()
        );

        assertTrue(result.isIdempotentReplay());
    }

    @Test
    void shouldRemainSnapshotAfterEntityMutation() {

        Command command = newCommand();

        CommandCreationResult result =
                CommandCreationResult.from(
                        command,
                        true
                );

        command.markClaimed(NOW);

        command.markSucceeded(
                NOW.plusSeconds(5)
        );

        assertEquals(
                CommandStatus.PENDING,
                result.status()
        );

        assertEquals(0, result.attemptCount());

        assertNull(result.completedAt());
    }

    // ========================================================
    // B. Required fields
    // ========================================================

    @Test
    void shouldRejectNullCommandEntity() {

        assertThrows(
                NullPointerException.class,
                () -> CommandCreationResult.from(
                        null,
                        true
                )
        );
    }

    @Test
    void shouldRejectNullCommandId() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandCreationResult(
                        null,
                        NODE_ID,
                        CommandType.NO_OP,
                        KEY,
                        CommandStatus.PENDING,
                        0,
                        3,
                        NOW,
                        DEADLINE,
                        NOW,
                        null,
                        true
                )
        );
    }

    @Test
    void shouldRejectNullStatus() {

        assertThrows(
                NullPointerException.class,
                () -> createResult(
                        null,
                        0,
                        3,
                        NOW,
                        DEADLINE,
                        null,
                        false
                )
        );
    }

    // ========================================================
    // C. Attempt information
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 11})
    void shouldRejectInvalidMaximumAttempts(int maxAttempts) {

        assertThrows(
                IllegalArgumentException.class,
                () -> createResult(
                        CommandStatus.PENDING,
                        0,
                        maxAttempts,
                        NOW,
                        DEADLINE,
                        null,
                        true
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 4, 100})
    void shouldRejectInvalidAttemptCount(int attemptCount) {

        assertThrows(
                IllegalArgumentException.class,
                () -> createResult(
                        CommandStatus.PENDING,
                        attemptCount,
                        3,
                        NOW,
                        DEADLINE,
                        null,
                        false
                )
        );
    }

    @Test
    void shouldRejectNewlyCreatedCommandWithAttempts() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createResult(
                        CommandStatus.PENDING,
                        1,
                        3,
                        NOW,
                        DEADLINE,
                        null,
                        true
                )
        );
    }

    @Test
    void shouldRejectNewlyCreatedClaimedCommand() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createResult(
                        CommandStatus.CLAIMED,
                        1,
                        3,
                        NOW,
                        DEADLINE,
                        null,
                        true
                )
        );
    }

    // ========================================================
    // D. Timestamp validation
    // ========================================================

    @Test
    void shouldRejectAvailabilityBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createResult(
                        CommandStatus.PENDING,
                        0,
                        3,
                        NOW.minusSeconds(1),
                        DEADLINE,
                        null,
                        true
                )
        );
    }

    @Test
    void shouldRejectAvailabilityAtExpiration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createResult(
                        CommandStatus.PENDING,
                        0,
                        3,
                        DEADLINE,
                        DEADLINE,
                        null,
                        true
                )
        );
    }

    @Test
    void shouldRejectCompletionBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createResult(
                        CommandStatus.SUCCEEDED,
                        1,
                        3,
                        NOW,
                        DEADLINE,
                        NOW.minusSeconds(1),
                        false
                )
        );
    }

    // ========================================================
    // E. Status and completion consistency
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandStatus.class,
            names = {
                    "SUCCEEDED",
                    "FAILED",
                    "CANCELLED",
                    "EXPIRED"
            }
    )
    void shouldRejectTerminalStatusWithoutCompletion(
            CommandStatus status
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> createResult(
                        status,
                        1,
                        3,
                        NOW,
                        DEADLINE,
                        null,
                        false
                )
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandStatus.class,
            names = {
                    "PENDING",
                    "CLAIMED",
                    "RECONCILING"
            }
    )
    void shouldRejectActiveStatusWithCompletion(
            CommandStatus status
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> createResult(
                        status,
                        1,
                        3,
                        NOW,
                        DEADLINE,
                        NOW.plusSeconds(5),
                        false
                )
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandStatus.class,
            names = {
                    "SUCCEEDED",
                    "FAILED",
                    "CANCELLED",
                    "EXPIRED"
            }
    )
    void shouldAcceptTerminalReplay(
            CommandStatus status
    ) {

        CommandCreationResult result =
                createResult(
                        status,
                        1,
                        3,
                        NOW,
                        DEADLINE,
                        DEADLINE.plusSeconds(1),
                        false
                );

        assertEquals(status, result.status());

        assertTrue(result.isIdempotentReplay());
    }

    // ========================================================
    // F. Domain exceptions
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandCreationException.Reason.class)
    void shouldPreserveStructuredFailureReason(
            CommandCreationException.Reason reason
    ) {

        CommandCreationException exception =
                new CommandCreationException(reason);

        assertEquals(reason, exception.getReason());

        assertEquals(
                reason.getMessage(),
                exception.getMessage()
        );

        assertFalse(exception.getMessage().isBlank());

        assertNull(exception.getCause());
    }

    @Test
    void shouldRejectNullExceptionReason() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandCreationException(null)
        );
    }

    @Test
    void shouldUseUncheckedDomainException() {

        CommandCreationException exception =
                new CommandCreationException(
                        CommandCreationException.Reason
                                .IDEMPOTENCY_CONFLICT
                );

        assertInstanceOf(
                RuntimeException.class,
                exception
        );
    }
}