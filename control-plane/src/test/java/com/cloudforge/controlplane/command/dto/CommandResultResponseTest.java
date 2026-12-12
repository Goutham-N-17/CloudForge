package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class CommandResultResponseTest {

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
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final long EPOCH = 1L;

    private static final int ATTEMPT_NUMBER = 1;

    private static final Instant FINISHED_AT =
            Instant.parse(
                    "2026-12-12T05:00:05.123456Z"
            );

    private static final ObjectMapper MAPPER =
            new ObjectMapper()
                    .registerModule(new JavaTimeModule())
                    .disable(
                            SerializationFeature
                                    .WRITE_DATES_AS_TIMESTAMPS
                    );

    private static CommandResultResponse response(
            UUID commandId,
            UUID attemptId,
            UUID nodeId,
            long epoch,
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus,
            int attemptNumber,
            Instant finishedAt,
            boolean replay
    ) {

        return new CommandResultResponse(
                commandId,
                attemptId,
                nodeId,
                epoch,
                commandStatus,
                attemptStatus,
                attemptNumber,
                finishedAt,
                replay
        );
    }

    private static CommandResultResponse succeeded(
            boolean replay
    ) {

        return response(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                EPOCH,
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                ATTEMPT_NUMBER,
                FINISHED_AT,
                replay
        );
    }

    private static CommandResultResponse failed(
            boolean replay
    ) {

        return response(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                EPOCH,
                CommandStatus.FAILED,
                CommandAttemptStatus.FAILED,
                ATTEMPT_NUMBER,
                FINISHED_AT,
                replay
        );
    }

    // ========================================================
    // B. Valid construction — 4 tests
    // ========================================================

    @Test
    void shouldConstructSuccessfulResponse() {

        CommandResultResponse response =
                succeeded(false);

        assertAll(
                () -> assertEquals(
                        COMMAND_ID,
                        response.commandId()
                ),
                () -> assertEquals(
                        ATTEMPT_ID,
                        response.attemptId()
                ),
                () -> assertEquals(
                        NODE_ID,
                        response.nodeId()
                ),
                () -> assertEquals(
                        EPOCH,
                        response.registrationEpoch()
                ),
                () -> assertEquals(
                        CommandStatus.SUCCEEDED,
                        response.commandStatus()
                ),
                () -> assertEquals(
                        CommandAttemptStatus.SUCCEEDED,
                        response.attemptStatus()
                ),
                () -> assertEquals(
                        ATTEMPT_NUMBER,
                        response.attemptNumber()
                ),
                () -> assertEquals(
                        FINISHED_AT,
                        response.finishedAt()
                ),
                () -> assertFalse(
                        response.idempotentReplay()
                )
        );
    }

    @Test
    void shouldConstructFailedResponse() {

        CommandResultResponse response =
                failed(false);

        assertAll(
                () -> assertEquals(
                        CommandStatus.FAILED,
                        response.commandStatus()
                ),
                () -> assertEquals(
                        CommandAttemptStatus.FAILED,
                        response.attemptStatus()
                ),
                () -> assertEquals(
                        FINISHED_AT,
                        response.finishedAt()
                )
        );
    }

    @Test
    void shouldExposeSuccessfulStatusHelpers() {

        CommandResultResponse response =
                succeeded(false);

        assertAll(
                () -> assertTrue(response.isSucceeded()),
                () -> assertFalse(response.isFailed())
        );
    }

    @Test
    void shouldExposeFailedStatusHelpers() {

        CommandResultResponse response =
                failed(false);

        assertAll(
                () -> assertFalse(response.isSucceeded()),
                () -> assertTrue(response.isFailed())
        );
    }

    // ========================================================
    // C. Required identifiers — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullCommandId() {

        assertThrows(
                NullPointerException.class,
                () -> response(
                        null,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        FINISHED_AT,
                        false
                )
        );
    }

    @Test
    void shouldRejectNullAttemptId() {

        assertThrows(
                NullPointerException.class,
                () -> response(
                        COMMAND_ID,
                        null,
                        NODE_ID,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        FINISHED_AT,
                        false
                )
        );
    }

    @Test
    void shouldRejectNullNodeId() {

        assertThrows(
                NullPointerException.class,
                () -> response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        null,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        FINISHED_AT,
                        false
                )
        );
    }

    // ========================================================
    // D. Registration epoch validation — 7 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            Long.MIN_VALUE,
            -100L,
            -2L,
            -1L,
            0L
    })
    void shouldRejectNonPositiveEpoch(long epoch) {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        epoch,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        FINISHED_AT,
                        false
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            Long.MAX_VALUE
    })
    void shouldAcceptPositiveEpoch(long epoch) {

        CommandResultResponse response =
                response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        epoch,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        FINISHED_AT,
                        false
                );

        assertEquals(
                epoch,
                response.registrationEpoch()
        );
    }

    // ========================================================
    // E. Attempt number validation — 12 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -100,
            -1,
            0,
            11,
            100,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidAttemptNumber(
            int attemptNumber
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        attemptNumber,
                        FINISHED_AT,
                        false
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            2,
            5,
            9,
            10
    })
    void shouldAcceptValidAttemptNumber(
            int attemptNumber
    ) {

        CommandResultResponse response =
                response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        attemptNumber,
                        FINISHED_AT,
                        false
                );

        assertEquals(
                attemptNumber,
                response.attemptNumber()
        );
    }

    // ========================================================
    // F. Complete lifecycle status matrix — 35 tests
    // ========================================================

    static Stream<Arguments> statusCombinations() {

        return Arrays.stream(CommandStatus.values())

                .flatMap(commandStatus ->
                        Arrays.stream(
                                CommandAttemptStatus.values()
                        ).map(attemptStatus ->
                                Arguments.of(
                                        commandStatus,
                                        attemptStatus
                                )
                        )
                );
    }

    @ParameterizedTest(
            name = "{0} / {1}"
    )
    @MethodSource("statusCombinations")
    void shouldEnforceLifecycleStatusCombination(
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus
    ) {

        boolean valid =
                (commandStatus == CommandStatus.SUCCEEDED
                        && attemptStatus
                        == CommandAttemptStatus.SUCCEEDED)

                || (commandStatus == CommandStatus.FAILED
                        && attemptStatus
                        == CommandAttemptStatus.FAILED);

        if (valid) {

            CommandResultResponse response =
                    assertDoesNotThrow(
                            () -> response(
                                    COMMAND_ID,
                                    ATTEMPT_ID,
                                    NODE_ID,
                                    EPOCH,
                                    commandStatus,
                                    attemptStatus,
                                    ATTEMPT_NUMBER,
                                    FINISHED_AT,
                                    false
                            )
                    );

            assertAll(
                    () -> assertEquals(
                            commandStatus,
                            response.commandStatus()
                    ),
                    () -> assertEquals(
                            attemptStatus,
                            response.attemptStatus()
                    )
            );

        } else {

            assertThrows(
                    IllegalArgumentException.class,
                    () -> response(
                            COMMAND_ID,
                            ATTEMPT_ID,
                            NODE_ID,
                            EPOCH,
                            commandStatus,
                            attemptStatus,
                            ATTEMPT_NUMBER,
                            FINISHED_AT,
                            false
                    )
            );
        }
    }

    // ========================================================
    // G. Null status validation — 2 tests
    // ========================================================

    @Test
    void shouldRejectNullCommandStatus() {

        assertThrows(
                NullPointerException.class,
                () -> response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        null,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        FINISHED_AT,
                        false
                )
        );
    }

    @Test
    void shouldRejectNullAttemptStatus() {

        assertThrows(
                NullPointerException.class,
                () -> response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        null,
                        ATTEMPT_NUMBER,
                        FINISHED_AT,
                        false
                )
        );
    }

    // ========================================================
    // H. Completion timestamp validation — 13 tests
    // ========================================================

    @Test
    void shouldRejectNullCompletionTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        null,
                        false
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2026-12-12T05:00:05Z",
            "2026-12-12T05:00:05.001Z",
            "2026-12-12T05:00:05.123Z",
            "2026-12-12T05:00:05.000001Z",
            "2026-12-12T05:00:05.123456Z",
            "2026-12-12T05:00:05.123456000Z"
    })
    void shouldAcceptMicrosecondPrecision(
            String timestamp
    ) {

        Instant finishedAt =
                Instant.parse(timestamp);

        CommandResultResponse response =
                response(
                        COMMAND_ID,
                        ATTEMPT_ID,
                        NODE_ID,
                        EPOCH,
                        CommandStatus.SUCCEEDED,
                        CommandAttemptStatus.SUCCEEDED,
                        ATTEMPT_NUMBER,
                        finishedAt,
                        false
                );

        assertEquals(
                finishedAt,
                response.finishedAt()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2026-12-12T05:00:05.000000001Z",
            "2026-12-12T05:00:05.000000999Z",
            "2026-12-12T05:00:05.123456001Z",
            "2026-12-12T05:00:05.123456789Z",
            "2026-12-12T05:00:05.999999999Z",
            "2026-12-12T05:00:05.000001001Z"
    })
    void shouldRejectSubMicrosecondPrecision(
            String timestamp
    ) {

        Instant finishedAt =
                Instant.parse(timestamp);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> response(
                                COMMAND_ID,
                                ATTEMPT_ID,
                                NODE_ID,
                                EPOCH,
                                CommandStatus.SUCCEEDED,
                                CommandAttemptStatus.SUCCEEDED,
                                ATTEMPT_NUMBER,
                                finishedAt,
                                false
                        )
                );

        assertTrue(
                exception.getMessage()
                        .contains("microsecond precision")
        );
    }

    // ========================================================
    // I. Idempotent replay semantics — 4 tests
    // ========================================================

    @Test
    void shouldIdentifyNewlyAcceptedSuccess() {

        CommandResultResponse response =
                succeeded(false);

        assertAll(
                () -> assertFalse(
                        response.idempotentReplay()
                ),
                () -> assertTrue(
                        response.isNewlyAccepted()
                )
        );
    }

    @Test
    void shouldIdentifyNewlyAcceptedFailure() {

        CommandResultResponse response =
                failed(false);

        assertAll(
                () -> assertFalse(
                        response.idempotentReplay()
                ),
                () -> assertTrue(
                        response.isNewlyAccepted()
                )
        );
    }

    @Test
    void shouldIdentifySuccessfulReplay() {

        CommandResultResponse response =
                succeeded(true);

        assertAll(
                () -> assertTrue(
                        response.idempotentReplay()
                ),
                () -> assertFalse(
                        response.isNewlyAccepted()
                ),
                () -> assertTrue(
                        response.isSucceeded()
                ),
                () -> assertEquals(
                        FINISHED_AT,
                        response.finishedAt()
                )
        );
    }

    @Test
    void shouldIdentifyFailedReplay() {

        CommandResultResponse response =
                failed(true);

        assertAll(
                () -> assertTrue(
                        response.idempotentReplay()
                ),
                () -> assertFalse(
                        response.isNewlyAccepted()
                ),
                () -> assertTrue(
                        response.isFailed()
                ),
                () -> assertEquals(
                        FINISHED_AT,
                        response.finishedAt()
                )
        );
    }

    // ========================================================
    // J. Record equality and hash code — 3 tests
    // ========================================================

    @Test
    void shouldPreserveRecordEquality() {

        CommandResultResponse first =
                succeeded(false);

        CommandResultResponse second =
                succeeded(false);

        assertAll(
                () -> assertNotSame(first, second),
                () -> assertEquals(first, second),
                () -> assertEquals(
                        first.hashCode(),
                        second.hashCode()
                )
        );
    }

    @Test
    void shouldDistinguishReplayFromNewAcceptance() {

        assertNotEquals(
                succeeded(false),
                succeeded(true)
        );
    }

    @Test
    void shouldDistinguishSuccessFromFailure() {

        assertNotEquals(
                succeeded(false),
                failed(false)
        );
    }

    // ========================================================
    // K. JSON serialization contract — 4 tests
    // ========================================================

    @Test
    void shouldSerializeExactlyNineContractFields()
            throws Exception {

        JsonNode root =
                MAPPER.readTree(
                        MAPPER.writeValueAsBytes(
                                succeeded(false)
                        )
                );

        Set<String> expectedFields = Set.of(
                "commandId",
                "attemptId",
                "nodeId",
                "registrationEpoch",
                "commandStatus",
                "attemptStatus",
                "attemptNumber",
                "finishedAt",
                "idempotentReplay"
        );

        Set<String> actualFields =
                new HashSet<>();

        root.fieldNames()
                .forEachRemaining(actualFields::add);

        assertAll(
                () -> assertTrue(root.isObject()),
                () -> assertEquals(9, root.size()),
                () -> assertEquals(
                        expectedFields,
                        actualFields
                )
        );
    }

    @Test
    void shouldSerializeCorrectSuccessfulFieldValues()
            throws Exception {

        JsonNode root =
                MAPPER.readTree(
                        MAPPER.writeValueAsBytes(
                                succeeded(false)
                        )
                );

        assertAll(
                () -> assertEquals(
                        COMMAND_ID.toString(),
                        root.get("commandId").textValue()
                ),
                () -> assertEquals(
                        ATTEMPT_ID.toString(),
                        root.get("attemptId").textValue()
                ),
                () -> assertEquals(
                        NODE_ID.toString(),
                        root.get("nodeId").textValue()
                ),
                () -> assertTrue(
                        root.get("registrationEpoch")
                                .isIntegralNumber()
                ),
                () -> assertEquals(
                        EPOCH,
                        root.get("registrationEpoch")
                                .longValue()
                ),
                () -> assertEquals(
                        "SUCCEEDED",
                        root.get("commandStatus")
                                .textValue()
                ),
                () -> assertEquals(
                        "SUCCEEDED",
                        root.get("attemptStatus")
                                .textValue()
                ),
                () -> assertTrue(
                        root.get("attemptNumber")
                                .isIntegralNumber()
                ),
                () -> assertEquals(
                        ATTEMPT_NUMBER,
                        root.get("attemptNumber")
                                .intValue()
                ),
                () -> assertEquals(
                        FINISHED_AT.toString(),
                        root.get("finishedAt").textValue()
                ),
                () -> assertTrue(
                        root.get("idempotentReplay")
                                .isBoolean()
                ),
                () -> assertFalse(
                        root.get("idempotentReplay")
                                .booleanValue()
                )
        );
    }

    @Test
    void shouldSerializeFailedReplayCorrectly()
            throws Exception {

        JsonNode root =
                MAPPER.readTree(
                        MAPPER.writeValueAsBytes(
                                failed(true)
                        )
                );

        assertAll(
                () -> assertEquals(
                        "FAILED",
                        root.get("commandStatus")
                                .textValue()
                ),
                () -> assertEquals(
                        "FAILED",
                        root.get("attemptStatus")
                                .textValue()
                ),
                () -> assertTrue(
                        root.get("idempotentReplay")
                                .booleanValue()
                ),
                () -> assertEquals(
                        FINISHED_AT.toString(),
                        root.get("finishedAt").textValue()
                )
        );
    }

    @Test
    void shouldExcludeSensitiveAndDerivedProperties()
            throws Exception {

        JsonNode root =
                MAPPER.readTree(
                        MAPPER.writeValueAsBytes(
                                succeeded(false)
                        )
                );

        assertAll(
                () -> assertFalse(root.has("credential")),
                () -> assertFalse(root.has("leaseToken")),
                () -> assertFalse(root.has("leaseTokenHash")),
                () -> assertFalse(root.has("payload")),
                () -> assertFalse(root.has("result")),
                () -> assertFalse(root.has("errorCode")),
                () -> assertFalse(root.has("errorMessage")),
                () -> assertFalse(root.has("succeeded")),
                () -> assertFalse(root.has("failed")),
                () -> assertFalse(root.has("newlyAccepted"))
        );
    }

    // ========================================================
    // L. Diagnostic representation — 1 test
    // ========================================================

    @Test
    void shouldExposeExpectedDiagnosticMetadata() {

        String diagnostic =
                succeeded(false).toString();

        assertAll(
                () -> assertTrue(
                        diagnostic.contains(
                                COMMAND_ID.toString()
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                ATTEMPT_ID.toString()
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                NODE_ID.toString()
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "commandStatus=SUCCEEDED"
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "attemptStatus=SUCCEEDED"
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "idempotentReplay=false"
                        )
                )
        );
    }
}