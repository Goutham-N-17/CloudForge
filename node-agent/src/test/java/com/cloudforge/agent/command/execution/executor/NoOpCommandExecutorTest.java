package com.cloudforge.agent.command.execution.executor;

import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.command.execution.CommandExecutor;
import com.cloudforge.agent.command.execution.CommandPayloadValidator;

import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class NoOpCommandExecutorTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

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

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

    private static final String LEASE_TOKEN =
            "A".repeat(43);

    private static final String INVALID_PAYLOAD_CODE =
            "INVALID_PAYLOAD";

    private static final String INVALID_PAYLOAD_MESSAGE =
            "Command payload rejected";

    private final CommandPayloadValidator validator =
            new CommandPayloadValidator();

    private final NoOpCommandExecutor executor =
            new NoOpCommandExecutor(validator);

    private static ObjectNode messagePayload(
            String message
    ) {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put("message", message);

        return payload;
    }

    private static AgentCommandAssignment assignment(
            JsonNode payload
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                CommandLimits.PAYLOAD_VERSION_1,
                payload,
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                CLAIMED_AT.plusSeconds(30),
                CLAIMED_AT.plusSeconds(300)
        );
    }

    // ========================================================
    // B. Reusable outcome assertions
    // ========================================================

    private static void assertSuccessfulOutcome(
            CommandExecutionOutcome outcome
    ) {

        assertNotNull(outcome);

        assertEquals(
                CommandAttemptStatus.SUCCEEDED,
                outcome.status()
        );

        assertTrue(outcome.isSucceeded());

        assertFalse(outcome.isFailed());

        JsonNode result = outcome.result();

        assertNotNull(result);

        assertTrue(result.isObject());

        assertEquals(1, result.size());

        assertTrue(result.has("acknowledged"));

        assertTrue(
                result.get("acknowledged").isBoolean()
        );

        assertTrue(
                result.get("acknowledged").booleanValue()
        );

        assertNull(outcome.errorCode());

        assertNull(outcome.errorMessage());
    }

    private static void assertInvalidPayloadOutcome(
            CommandExecutionOutcome outcome
    ) {

        assertNotNull(outcome);

        assertEquals(
                CommandAttemptStatus.FAILED,
                outcome.status()
        );

        assertTrue(outcome.isFailed());

        assertFalse(outcome.isSucceeded());

        assertNull(outcome.result());

        assertEquals(
                INVALID_PAYLOAD_CODE,
                outcome.errorCode()
        );

        assertEquals(
                INVALID_PAYLOAD_MESSAGE,
                outcome.errorMessage()
        );
    }

    // ========================================================
    // C. Constructor and interface contract
    // ========================================================

    @Test
    void shouldConstructExecutorWithValidDependency() {

        assertDoesNotThrow(
                () -> new NoOpCommandExecutor(
                        new CommandPayloadValidator()
                )
        );
    }

    @Test
    void shouldRejectNullPayloadValidator() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new NoOpCommandExecutor(null)
                );

        assertEquals(
                "Command payload validator is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldAdvertiseNoOpCommandType() {

        assertEquals(
                CommandType.NO_OP,
                executor.commandType()
        );
    }

    @Test
    void shouldPreserveStableCommandType() {

        for (int index = 0; index < 100; index++) {

            assertEquals(
                    CommandType.NO_OP,
                    executor.commandType()
            );
        }
    }

    @Test
    void shouldExecuteThroughCommandExecutorInterface()
            throws Exception {

        CommandExecutor commandExecutor = executor;

        assertEquals(
                CommandType.NO_OP,
                commandExecutor.commandType()
        );

        CommandExecutionOutcome outcome =
                commandExecutor.execute(
                        assignment(
                                MAPPER.createObjectNode()
                        )
                );

        assertSuccessfulOutcome(outcome);
    }

    // ========================================================
    // D. Successful execution
    // ========================================================

    @Test
    void shouldExecuteEmptyPayload()
            throws Exception {

        CommandExecutionOutcome outcome =
                executor.execute(
                        assignment(
                                MAPPER.createObjectNode()
                        )
                );

        assertSuccessfulOutcome(outcome);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "A",
            "CloudForge",
            "Hello CloudForge",
            "NO_OP",
            "123456789",
            " Leading whitespace",
            "Trailing whitespace ",
            " Both sides ",
            "Multiple   spaces",
            "command=value",
            "{\"example\":true}",
            "caf\u00E9",
            "\u4E2D\u6587",
            "\u0916\u092E\u093E\u0902\u0921",
            "\uD83D\uDE00",
            "CloudForge \uD83D\uDE80"
    })
    void shouldExecuteValidMessage(
            String message
    ) throws Exception {

        CommandExecutionOutcome outcome =
                executor.execute(
                        assignment(
                                messagePayload(message)
                        )
                );

        assertSuccessfulOutcome(outcome);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1,
            2,
            10,
            100,
            512,
            1023,
            1024
    })
    void shouldExecuteMessageWithinLengthLimit(
            int length
    ) throws Exception {

        CommandExecutionOutcome outcome =
                executor.execute(
                        assignment(
                                messagePayload(
                                        "A".repeat(length)
                                )
                        )
                );

        assertSuccessfulOutcome(outcome);
    }

    @Test
    void shouldExecuteMaximumLengthMultibyteMessage()
            throws Exception {

        String message =
                "\u4E2D".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH
                );

        assertSuccessfulOutcome(
                executor.execute(
                        assignment(
                                messagePayload(message)
                        )
                )
        );
    }

    @Test
    void shouldExecuteMaximumLengthSupplementaryUnicode()
            throws Exception {

        String message =
                "\uD83D\uDE00".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH / 2
                );

        assertEquals(
                CommandLimits.MAX_NO_OP_MESSAGE_LENGTH,
                message.length()
        );

        assertSuccessfulOutcome(
                executor.execute(
                        assignment(
                                messagePayload(message)
                        )
                )
        );
    }

    @Test
    void shouldExecuteEscapedMessage()
            throws Exception {

        String message =
                "Quotes: \"example\" and slash: \\";

        assertSuccessfulOutcome(
                executor.execute(
                        assignment(
                                messagePayload(message)
                        )
                )
        );
    }

    // ========================================================
    // E. Treat command messages strictly as data
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "echo CloudForge",
            "docker ps",
            "SELECT 1",
            "System.out.println(\"CloudForge\")",
            "${example}",
            "$(echo example)",
            "example && echo example",
            "https://example.com",
            "<script>example</script>"
    })
    void shouldTreatMessageAsOpaqueData(
            String message
    ) throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload(message)
                );

        CommandExecutionOutcome outcome =
                executor.execute(assignment);

        assertSuccessfulOutcome(outcome);

        assertFalse(
                outcome.result().has("message")
        );

        assertFalse(
                outcome.result().has("output")
        );

        assertFalse(
                outcome.result().has("exitCode")
        );

        assertEquals(
                message,
                assignment.payload()
                        .get("message")
                        .textValue()
        );
    }

    // ========================================================
    // F. Unknown payload fields
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "Message",
            "MESSAGE",
            "action",
            "command",
            "script",
            "arguments",
            "credential",
            "leaseToken",
            "nodeId",
            "unexpected"
    })
    void shouldReturnFailureForUnknownField(
            String fieldName
    ) throws Exception {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put(fieldName, "example");

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(payload)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "action",
            "command",
            "script",
            "unexpected",
            "credential",
            "leaseToken"
    })
    void shouldReturnFailureForAdditionalField(
            String fieldName
    ) throws Exception {

        ObjectNode payload =
                messagePayload("Valid message");

        payload.put(fieldName, "example");

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(payload)
                )
        );
    }

    @Test
    void shouldReturnFailureForUnknownNullField()
            throws Exception {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.putNull("unexpected");

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(payload)
                )
        );
    }

    // ========================================================
    // G. Invalid message types
    // ========================================================

    private static Stream<JsonNode> invalidMessageValues() {

        return Stream.of(

                MAPPER.getNodeFactory().nullNode(),

                MAPPER.getNodeFactory().missingNode(),

                MAPPER.getNodeFactory().numberNode(0),

                MAPPER.getNodeFactory().numberNode(123),

                MAPPER.getNodeFactory().numberNode(-1),

                MAPPER.getNodeFactory().numberNode(1.5),

                MAPPER.getNodeFactory().booleanNode(true),

                MAPPER.getNodeFactory().booleanNode(false),

                MAPPER.createObjectNode(),

                MAPPER.createObjectNode()
                        .put("text", "example"),

                MAPPER.createArrayNode(),

                MAPPER.createArrayNode()
                        .add("example"),

                MAPPER.createArrayNode()
                        .add(MAPPER.createObjectNode())
        );
    }

    @ParameterizedTest
    @MethodSource("invalidMessageValues")
    void shouldReturnFailureForNonTextualMessage(
            JsonNode message
    ) throws Exception {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.set("message", message);

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(payload)
                )
        );
    }

    // ========================================================
    // H. Blank messages
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "   ",
            "\t",
            "\n",
            "\r",
            "\r\n",
            " \t ",
            "\u1680",
            "\u2003",
            "\u2028",
            "\u205F",
            "\u3000"
    })
    void shouldReturnFailureForBlankMessage(
            String message
    ) throws Exception {

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(
                                messagePayload(message)
                        )
                )
        );
    }

    // ========================================================
    // I. Message length restrictions
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            1025,
            1026,
            2048,
            4096,
            16384
    })
    void shouldReturnFailureForOversizedMessage(
            int length
    ) throws Exception {

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(
                                messagePayload(
                                        "A".repeat(length)
                                )
                        )
                )
        );
    }

    @Test
    void shouldReturnFailureForOversizedSupplementaryUnicode()
            throws Exception {

        String message =
                "\uD83D\uDE00".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH / 2 + 1
                );

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(
                                messagePayload(message)
                        )
                )
        );
    }

    // ========================================================
    // J. ISO control characters
    // ========================================================

    private static Stream<String> controlCharacterMessages() {

        return IntStream.concat(

                IntStream.rangeClosed(
                        0x0000,
                        0x001F
                ),

                IntStream.rangeClosed(
                        0x007F,
                        0x009F
                )

        ).mapToObj(
                codePoint ->
                        "A" + (char) codePoint + "B"
        );
    }

    @ParameterizedTest
    @MethodSource("controlCharacterMessages")
    void shouldReturnFailureForIsoControlCharacter(
            String message
    ) throws Exception {

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(
                                messagePayload(message)
                        )
                )
        );
    }

    // ========================================================
    // K. Unicode integrity
    // ========================================================

    private static Stream<String> malformedUnicodeMessages() {

        return Stream.of(

                String.valueOf((char) 0xD800),

                String.valueOf((char) 0xDBFF),

                String.valueOf((char) 0xDC00),

                String.valueOf((char) 0xDFFF),

                "A" + (char) 0xD800,

                "A" + (char) 0xDC00,

                (char) 0xD800 + "A",

                (char) 0xDC00 + "A",

                "A" + (char) 0xD800 + "B",

                new String(new char[] {
                        (char) 0xD800,
                        (char) 0xD801
                }),

                new String(new char[] {
                        (char) 0xDC00,
                        (char) 0xDC01
                }),

                new String(new char[] {
                        (char) 0xDC00,
                        (char) 0xD800
                })
        );
    }

    @ParameterizedTest
    @MethodSource("malformedUnicodeMessages")
    void shouldReturnFailureForMalformedUnicode(
            String message
    ) throws Exception {

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(
                                messagePayload(message)
                        )
                )
        );
    }

    // ========================================================
    // L. Invalid assignment arguments
    // ========================================================

    @Test
    void shouldRejectNullAssignment() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> executor.execute(null)
                );

        assertEquals(
                "Command assignment is required",
                exception.getMessage()
        );
    }

    // ========================================================
    // M. Cooperative interruption handling
    // ========================================================

    @Test
    void shouldRejectPreInterruptedExecution()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                );

        verifyInterruptedExecution(assignment);
    }

    @Test
    void shouldRejectPreInterruptedExecutionWithValidMessage()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload("CloudForge")
                );

        verifyInterruptedExecution(assignment);
    }

    @Test
    void shouldPrioritizeInterruptionOverPayloadFailure()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload("")
                );

        verifyInterruptedExecution(assignment);
    }

    private void verifyInterruptedExecution(
            AgentCommandAssignment assignment
    ) throws Exception {

        FutureTask<Void> task =
                new FutureTask<>(() -> {

                    Thread.currentThread().interrupt();

                    try {

                        InterruptedException exception =
                                assertThrows(
                                        InterruptedException.class,
                                        () -> executor.execute(
                                                assignment
                                        )
                                );

                        assertEquals(
                                "NO_OP command execution interrupted",
                                exception.getMessage()
                        );

                        // Our current implementation preserves
                        // the interrupt flag when throwing.

                        assertTrue(
                                Thread.currentThread()
                                        .isInterrupted()
                        );

                    } finally {

                        // Clear the flag before the
                        // dedicated test thread exits.

                        Thread.interrupted();
                    }

                    return null;
                });

        Thread worker = Thread.ofPlatform()
                .daemon(true)
                .name("no-op-interruption-test")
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
                    "Interruption test worker did not terminate"
            );
        }
    }

    @Test
    void shouldNotInterruptNormalExecutionThread()
            throws Exception {

        assertFalse(
                Thread.currentThread().isInterrupted()
        );

        assertSuccessfulOutcome(
                executor.execute(
                        assignment(
                                MAPPER.createObjectNode()
                        )
                )
        );

        assertFalse(
                Thread.currentThread().isInterrupted()
        );
    }

    @Test
    void shouldAllowExecutionAfterInterruptFlagIsCleared()
            throws Exception {

        FutureTask<Void> task =
                new FutureTask<>(() -> {

                    AgentCommandAssignment assignment =
                            assignment(
                                    MAPPER.createObjectNode()
                            );

                    Thread.currentThread().interrupt();

                    try {

                        assertThrows(
                                InterruptedException.class,
                                () -> executor.execute(
                                        assignment
                                )
                        );

                        assertTrue(
                                Thread.currentThread()
                                        .isInterrupted()
                        );

                    } finally {

                        Thread.interrupted();
                    }

                    assertFalse(
                            Thread.currentThread()
                                    .isInterrupted()
                    );

                    assertSuccessfulOutcome(
                            executor.execute(assignment)
                    );

                    return null;
                });

        Thread worker = Thread.ofPlatform()
                .daemon(true)
                .name("no-op-interruption-recovery-test")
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

            assertFalse(worker.isAlive());
        }
    }

    // ========================================================
    // N. Assignment and result integrity
    // ========================================================

    @Test
    void shouldNotModifySuccessfulAssignmentPayload()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload("  CloudForge  ")
                );

        JsonNode original =
                assignment.payload();

        assertSuccessfulOutcome(
                executor.execute(assignment)
        );

        assertEquals(
                original,
                assignment.payload()
        );
    }

    @Test
    void shouldNotModifyInvalidAssignmentPayload()
            throws Exception {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put("unexpected", "example");

        AgentCommandAssignment assignment =
                assignment(payload);

        JsonNode original =
                assignment.payload();

        assertInvalidPayloadOutcome(
                executor.execute(assignment)
        );

        assertEquals(
                original,
                assignment.payload()
        );
    }

    @Test
    void shouldNotModifyAssignmentMetadata()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                );

        executor.execute(assignment);

        assertEquals(
                COMMAND_ID,
                assignment.commandId()
        );

        assertEquals(
                ATTEMPT_ID,
                assignment.attemptId()
        );

        assertEquals(
                NODE_ID,
                assignment.nodeId()
        );

        assertEquals(
                1L,
                assignment.registrationEpoch()
        );

        assertEquals(
                LEASE_TOKEN,
                assignment.leaseToken()
        );

        assertEquals(
                CLAIMED_AT,
                assignment.claimedAt()
        );

        assertEquals(
                CLAIMED_AT.plusSeconds(30),
                assignment.leaseExpiresAt()
        );

        assertEquals(
                CLAIMED_AT.plusSeconds(300),
                assignment.commandExpiresAt()
        );
    }

    @Test
    void shouldReturnIndependentSuccessfulOutcomes()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                );

        CommandExecutionOutcome first =
                executor.execute(assignment);

        CommandExecutionOutcome second =
                executor.execute(assignment);

        assertNotSame(first, second);

        assertEquals(first, second);

        assertSuccessfulOutcome(first);

        assertSuccessfulOutcome(second);
    }

    @Test
    void shouldProtectResultFromExternalMutation()
            throws Exception {

        CommandExecutionOutcome outcome =
                executor.execute(
                        assignment(
                                MAPPER.createObjectNode()
                        )
                );

        ObjectNode result =
                (ObjectNode) outcome.result();

        result.put("acknowledged", false);

        result.put("unexpected", true);

        assertSuccessfulOutcome(outcome);
    }

    @Test
    void shouldPreventMutationFromAffectingLaterExecution()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                );

        CommandExecutionOutcome first =
                executor.execute(assignment);

        ObjectNode firstResult =
                (ObjectNode) first.result();

        firstResult.removeAll();

        CommandExecutionOutcome second =
                executor.execute(assignment);

        assertSuccessfulOutcome(first);

        assertSuccessfulOutcome(second);
    }

    // ========================================================
    // O. Diagnostic security
    // ========================================================

    @Test
    void shouldNotEchoSensitiveMessageInSuccessfulResult()
            throws Exception {

        String sensitiveMessage =
                "CONFIDENTIAL_COMMAND_MESSAGE";

        CommandExecutionOutcome outcome =
                executor.execute(
                        assignment(
                                messagePayload(
                                        sensitiveMessage
                                )
                        )
                );

        assertSuccessfulOutcome(outcome);

        assertFalse(
                outcome.result().toString()
                        .contains(sensitiveMessage)
        );

        assertFalse(
                outcome.toString()
                        .contains(sensitiveMessage)
        );
    }

    @Test
    void shouldNotExposeLeaseTokenInSuccessfulResult()
            throws Exception {

        CommandExecutionOutcome outcome =
                executor.execute(
                        assignment(
                                MAPPER.createObjectNode()
                        )
                );

        assertSuccessfulOutcome(outcome);

        assertFalse(
                outcome.result().toString()
                        .contains(LEASE_TOKEN)
        );

        assertFalse(
                outcome.toString()
                        .contains(LEASE_TOKEN)
        );
    }

    @Test
    void shouldSanitizeInvalidPayloadFailure()
            throws Exception {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put(
                "CONFIDENTIAL_FIELD",
                "CONFIDENTIAL_VALUE"
        );

        CommandExecutionOutcome outcome =
                executor.execute(
                        assignment(payload)
                );

        assertInvalidPayloadOutcome(outcome);

        String diagnostics =
                outcome.errorCode()
                        + " "
                        + outcome.errorMessage()
                        + " "
                        + outcome.toString();

        assertFalse(
                diagnostics.contains("CONFIDENTIAL_FIELD")
        );

        assertFalse(
                diagnostics.contains("CONFIDENTIAL_VALUE")
        );

        assertFalse(
                diagnostics.contains(LEASE_TOKEN)
        );
    }

    @Test
    void shouldNotExposeInvalidMessageContents()
            throws Exception {

        String sensitiveMessage =
                "CONFIDENTIAL_MESSAGE\n";

        CommandExecutionOutcome outcome =
                executor.execute(
                        assignment(
                                messagePayload(
                                        sensitiveMessage
                                )
                        )
                );

        assertInvalidPayloadOutcome(outcome);

        assertFalse(
                outcome.errorMessage()
                        .contains("CONFIDENTIAL_MESSAGE")
        );

        assertFalse(
                outcome.toString()
                        .contains("CONFIDENTIAL_MESSAGE")
        );
    }

    @Test
    void shouldNotExposeAssignmentIdentifiersInFailure()
            throws Exception {

        CommandExecutionOutcome outcome =
                executor.execute(
                        assignment(
                                messagePayload("")
                        )
                );

        assertInvalidPayloadOutcome(outcome);

        String diagnostics =
                outcome.errorMessage()
                        + outcome.toString();

        assertFalse(
                diagnostics.contains(COMMAND_ID.toString())
        );

        assertFalse(
                diagnostics.contains(ATTEMPT_ID.toString())
        );

        assertFalse(
                diagnostics.contains(NODE_ID.toString())
        );
    }

    @Test
    void shouldReturnSameSanitizedFailureForDifferentInvalidPayloads()
            throws Exception {

        ObjectNode unknownField =
                MAPPER.createObjectNode();

        unknownField.put("unexpected", true);

        ObjectNode invalidMessage =
                MAPPER.createObjectNode();

        invalidMessage.put("message", 123);

        CommandExecutionOutcome first =
                executor.execute(
                        assignment(unknownField)
                );

        CommandExecutionOutcome second =
                executor.execute(
                        assignment(invalidMessage)
                );

        assertInvalidPayloadOutcome(first);

        assertInvalidPayloadOutcome(second);

        assertEquals(first, second);
    }

    // ========================================================
    // P. Repeated independent execution
    // ========================================================

    @Test
    void shouldSupportRepeatedSuccessfulExecution()
            throws Exception {

        for (int index = 0; index < 100; index++) {

            AgentCommandAssignment assignment =
                    assignment(
                            messagePayload(
                                    "Message " + index
                            )
                    );

            assertSuccessfulOutcome(
                    executor.execute(assignment)
            );
        }
    }

    @Test
    void shouldSupportRepeatedInvalidPayloadExecution()
            throws Exception {

        for (int index = 0; index < 25; index++) {

            assertInvalidPayloadOutcome(
                    executor.execute(
                            assignment(
                                    messagePayload("")
                            )
                    )
            );
        }
    }

    @Test
    void shouldSucceedAfterPreviousPayloadFailure()
            throws Exception {

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(
                                messagePayload("")
                        )
                )
        );

        assertSuccessfulOutcome(
                executor.execute(
                        assignment(
                                messagePayload("CloudForge")
                        )
                )
        );
    }

    @Test
    void shouldFailAfterPreviousSuccessfulExecution()
            throws Exception {

        assertSuccessfulOutcome(
                executor.execute(
                        assignment(
                                MAPPER.createObjectNode()
                        )
                )
        );

        assertInvalidPayloadOutcome(
                executor.execute(
                        assignment(
                                messagePayload("")
                        )
                )
        );
    }

    @Test
    void shouldIndependentlyExecuteAlternatingPayloads()
            throws Exception {

        for (int index = 0; index < 25; index++) {

            assertSuccessfulOutcome(
                    executor.execute(
                            assignment(
                                    messagePayload("Valid")
                            )
                    )
            );

            assertInvalidPayloadOutcome(
                    executor.execute(
                            assignment(
                                    messagePayload("")
                            )
                    )
            );
        }
    }

    // ========================================================
    // Q. Execution responsibility boundaries
    // ========================================================

    @Test
    void shouldKeepExecutorIndependentOfTemporalEligibility()
            throws Exception {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                );

        assertTrue(
                assignment.isLeaseExpiredAt(
                        CLAIMED_AT.plusSeconds(31)
                )
        );

        // Direct executor invocation intentionally bypasses
        // the orchestration layer's eligibility policy.
        //
        // Production orchestration must validate eligibility
        // before invoking the dispatcher.

        assertSuccessfulOutcome(
                executor.execute(assignment)
        );
    }
}