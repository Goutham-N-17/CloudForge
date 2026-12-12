package com.cloudforge.agent.command.runtime;

import com.cloudforge.agent.dto.AgentCommandResultResponse;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandProcessingResultTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID COMMAND_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440003"
            );

    private static final Instant FINISHED_AT =
            Instant.parse("2026-12-12T10:00:05Z");

    private AgentCommandResultResponse acknowledgement(
            boolean successful,
            boolean replay
    ) {

        return new AgentCommandResultResponse(

                COMMAND_ID,

                ATTEMPT_ID,

                NODE_ID,

                1L,

                successful
                        ? CommandStatus.SUCCEEDED
                        : CommandStatus.FAILED,

                successful
                        ? CommandAttemptStatus.SUCCEEDED
                        : CommandAttemptStatus.FAILED,

                1,

                FINISHED_AT,

                replay
        );
    }

    // ========================================================
    // B. Processing status contract — 2 tests
    // ========================================================

    @Test
    void shouldExposeExactlyThreeProcessingStatuses() {

        assertArrayEquals(

                new CommandProcessingStatus[] {
                        CommandProcessingStatus.IDLE,
                        CommandProcessingStatus.SUCCEEDED,
                        CommandProcessingStatus.FAILED
                },

                CommandProcessingStatus.values()
        );
    }

    @Test
    void shouldResolveProcessingStatusByName() {

        for (CommandProcessingStatus status
                : CommandProcessingStatus.values()) {

            assertSame(

                    status,

                    CommandProcessingStatus.valueOf(
                            status.name()
                    )
            );
        }
    }

    // ========================================================
    // C. Idle processing contract — 4 tests
    // ========================================================

    @Test
    void shouldCreateIdleProcessingResult() {

        CommandProcessingResult result =
                CommandProcessingResult.idle();

        assertEquals(
                CommandProcessingStatus.IDLE,
                result.status()
        );

        assertNull(result.acknowledgement());
    }

    @Test
    void shouldIdentifyIdleProcessingResult() {

        assertTrue(
                CommandProcessingResult.idle()
                        .isIdle()
        );
    }

    @Test
    void shouldNotIdentifyIdleResultAsCompleted() {

        assertFalse(
                CommandProcessingResult.idle()
                        .isCompleted()
        );
    }

    @Test
    void shouldReturnEmptyAcknowledgementForIdleResult() {

        assertTrue(

                CommandProcessingResult.idle()

                        .acknowledgementOptional()

                        .isEmpty()
        );
    }

    // ========================================================
    // D. Successful acknowledgement — 4 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCreateSuccessfulProcessingResult(
            boolean replay
    ) {

        AgentCommandResultResponse response =
                acknowledgement(true, replay);

        CommandProcessingResult result =
                CommandProcessingResult.acknowledged(
                        response
                );

        assertAll(

                () -> assertEquals(
                        CommandProcessingStatus.SUCCEEDED,
                        result.status()
                ),

                () -> assertSame(
                        response,
                        result.acknowledgement()
                ),

                () -> assertEquals(
                        replay,
                        result.acknowledgement()
                                .idempotentReplay()
                )
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldIdentifySuccessfulResultAsCompleted(
            boolean replay
    ) {

        CommandProcessingResult result =
                CommandProcessingResult.acknowledged(
                        acknowledgement(true, replay)
                );

        assertTrue(result.isCompleted());

        assertFalse(result.isIdle());

        assertTrue(
                result.acknowledgementOptional()
                        .isPresent()
        );
    }

    // ========================================================
    // E. Failed acknowledgement — 4 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCreateFailedProcessingResult(
            boolean replay
    ) {

        AgentCommandResultResponse response =
                acknowledgement(false, replay);

        CommandProcessingResult result =
                CommandProcessingResult.acknowledged(
                        response
                );

        assertAll(

                () -> assertEquals(
                        CommandProcessingStatus.FAILED,
                        result.status()
                ),

                () -> assertSame(
                        response,
                        result.acknowledgement()
                ),

                () -> assertEquals(
                        replay,
                        result.acknowledgement()
                                .idempotentReplay()
                )
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldIdentifyFailedResultAsCompleted(
            boolean replay
    ) {

        CommandProcessingResult result =
                CommandProcessingResult.acknowledged(
                        acknowledgement(false, replay)
                );

        assertTrue(result.isCompleted());

        assertFalse(result.isIdle());

        assertTrue(
                result.acknowledgementOptional()
                        .isPresent()
        );
    }

    // ========================================================
    // F. Null validation — 4 tests
    // ========================================================

    @Test
    void shouldRejectNullProcessingStatus() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandProcessingResult(
                        null,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullAcknowledgementInFactory() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> CommandProcessingResult
                        .acknowledged(null)
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandProcessingStatus.class,
            names = {"SUCCEEDED", "FAILED"}
    )
    void shouldRejectMissingCompletedAcknowledgement(
            CommandProcessingStatus status
    ) {

        assertThrowsExactly(

                IllegalArgumentException.class,

                () -> new CommandProcessingResult(
                        status,
                        null
                )
        );
    }

    // ========================================================
    // G. Invalid status combinations — 4 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldRejectAcknowledgementForIdleStatus(
            boolean successful
    ) {

        assertThrowsExactly(

                IllegalArgumentException.class,

                () -> new CommandProcessingResult(

                        CommandProcessingStatus.IDLE,

                        acknowledgement(
                                successful,
                                false
                        )
                )
        );
    }

    @Test
    void shouldRejectFailedAcknowledgementForSuccessStatus() {

        assertThrowsExactly(

                IllegalArgumentException.class,

                () -> new CommandProcessingResult(

                        CommandProcessingStatus.SUCCEEDED,

                        acknowledgement(false, false)
                )
        );
    }

    @Test
    void shouldRejectSuccessfulAcknowledgementForFailureStatus() {

        assertThrowsExactly(

                IllegalArgumentException.class,

                () -> new CommandProcessingResult(

                        CommandProcessingStatus.FAILED,

                        acknowledgement(true, false)
                )
        );
    }

    // ========================================================
    // H. Record equality contract — 5 tests
    // ========================================================

    @Test
    void shouldConsiderIdleResultsEqual() {

        assertEquals(

                CommandProcessingResult.idle(),

                CommandProcessingResult.idle()
        );
    }

    @Test
    void shouldProvideConsistentIdleHashCode() {

        assertEquals(

                CommandProcessingResult.idle().hashCode(),

                CommandProcessingResult.idle().hashCode()
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldConsiderEquivalentAcknowledgementsEqual(
            boolean successful
    ) {

        CommandProcessingResult first =
                CommandProcessingResult.acknowledged(
                        acknowledgement(successful, false)
                );

        CommandProcessingResult second =
                CommandProcessingResult.acknowledged(
                        acknowledgement(successful, false)
                );

        assertEquals(first, second);

        assertEquals(
                first.hashCode(),
                second.hashCode()
        );
    }

    @Test
    void shouldDistinguishNewAcceptanceFromReplay() {

        CommandProcessingResult first =
                CommandProcessingResult.acknowledged(
                        acknowledgement(true, false)
                );

        CommandProcessingResult replay =
                CommandProcessingResult.acknowledged(
                        acknowledgement(true, true)
                );

        assertNotEquals(first, replay);
    }
}