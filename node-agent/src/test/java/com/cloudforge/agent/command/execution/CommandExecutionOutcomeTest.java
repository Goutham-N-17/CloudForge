package com.cloudforge.agent.command.execution;

import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class CommandExecutionOutcomeTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

    private static final String ERROR_CODE =
            "EXECUTION_FAILED";

    private static final String ERROR_MESSAGE =
            "Command execution failed";

    private static ObjectNode validResult() {

        ObjectNode result =
                MAPPER.createObjectNode();

        result.put("acknowledged", true);

        return result;
    }

    private static ObjectNode nestedResult() {

        ObjectNode result =
                MAPPER.createObjectNode();

        result.putObject("details")
                .put("acknowledged", true);

        result.putArray("items")
                .addObject()
                .put("value", 10);

        return result;
    }

    // ========================================================
    // B. Successful execution outcomes
    // ========================================================

    @Test
    void shouldConstructSuccessfulOutcome() {

        CommandExecutionOutcome outcome =
                new CommandExecutionOutcome(
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        null,
                        null
                );

        assertEquals(
                CommandAttemptStatus.SUCCEEDED,
                outcome.status()
        );

        assertTrue(outcome.isSucceeded());

        assertFalse(outcome.isFailed());

        assertTrue(
                outcome.result()
                        .get("acknowledged")
                        .booleanValue()
        );

        assertNull(outcome.errorCode());

        assertNull(outcome.errorMessage());
    }

    @Test
    void shouldCreateSuccessfulOutcomeThroughFactory() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        validResult()
                );

        assertEquals(
                CommandAttemptStatus.SUCCEEDED,
                outcome.status()
        );

        assertTrue(outcome.isSucceeded());

        assertFalse(outcome.isFailed());

        assertEquals(
                validResult(),
                outcome.result()
        );

        assertNull(outcome.errorCode());

        assertNull(outcome.errorMessage());
    }

    @Test
    void shouldAcceptEmptySuccessfulResult() {

        ObjectNode result =
                MAPPER.createObjectNode();

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        result
                );

        assertTrue(outcome.isSucceeded());

        assertTrue(outcome.result().isObject());

        assertEquals(0, outcome.result().size());
    }

    @Test
    void shouldRejectSuccessfulOutcomeWithoutResult() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandExecutionOutcome(
                        CommandAttemptStatus.SUCCEEDED,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullResultThroughSuccessFactory() {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.succeeded(
                        null
                )
        );
    }

    @Test
    void shouldRejectErrorCodeInSuccessfulOutcome() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandExecutionOutcome(
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        ERROR_CODE,
                        null
                )
        );
    }

    @Test
    void shouldRejectErrorMessageInSuccessfulOutcome() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandExecutionOutcome(
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        null,
                        ERROR_MESSAGE
                )
        );
    }

    @Test
    void shouldRejectBothErrorsInSuccessfulOutcome() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandExecutionOutcome(
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        ERROR_CODE,
                        ERROR_MESSAGE
                )
        );
    }

    // ========================================================
    // C. Failed execution outcomes
    // ========================================================

    @Test
    void shouldConstructFailedOutcome() {

        CommandExecutionOutcome outcome =
                new CommandExecutionOutcome(
                        CommandAttemptStatus.FAILED,
                        null,
                        ERROR_CODE,
                        ERROR_MESSAGE
                );

        assertEquals(
                CommandAttemptStatus.FAILED,
                outcome.status()
        );

        assertTrue(outcome.isFailed());

        assertFalse(outcome.isSucceeded());

        assertNull(outcome.result());

        assertEquals(
                ERROR_CODE,
                outcome.errorCode()
        );

        assertEquals(
                ERROR_MESSAGE,
                outcome.errorMessage()
        );
    }

    @Test
    void shouldCreateFailedOutcomeThroughFactory() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE
                );

        assertTrue(outcome.isFailed());

        assertFalse(outcome.isSucceeded());

        assertEquals(
                ERROR_CODE,
                outcome.errorCode()
        );

        assertEquals(
                ERROR_MESSAGE,
                outcome.errorMessage()
        );

        assertNull(outcome.result());
    }

    @Test
    void shouldCreateFailedOutcomeWithResult() {

        ObjectNode result =
                MAPPER.createObjectNode();

        result.put("acknowledged", false);

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        result
                );

        assertTrue(outcome.isFailed());

        assertEquals(
                result,
                outcome.result()
        );

        assertEquals(
                ERROR_CODE,
                outcome.errorCode()
        );

        assertEquals(
                ERROR_MESSAGE,
                outcome.errorMessage()
        );
    }

    @Test
    void shouldAcceptFailedOutcomeWithoutMessage() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        null
                );

        assertTrue(outcome.isFailed());

        assertEquals(
                ERROR_CODE,
                outcome.errorCode()
        );

        assertNull(outcome.errorMessage());

        assertNull(outcome.result());
    }

    @Test
    void shouldAcceptFailedOutcomeWithResultWithoutMessage() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        null,
                        validResult()
                );

        assertTrue(outcome.isFailed());

        assertEquals(
                validResult(),
                outcome.result()
        );

        assertNull(outcome.errorMessage());
    }

    @Test
    void shouldAcceptEmptyFailedResult() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        MAPPER.createObjectNode()
                );

        assertTrue(outcome.isFailed());

        assertTrue(outcome.result().isObject());

        assertEquals(0, outcome.result().size());
    }

    @Test
    void shouldRejectFailedOutcomeWithoutErrorCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        null,
                        ERROR_MESSAGE
                )
        );
    }

    @Test
    void shouldRejectFailedOutcomeWithoutAnyErrorInformation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandExecutionOutcome(
                        CommandAttemptStatus.FAILED,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldRejectFailedOutcomeWithResultButWithoutCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        null,
                        ERROR_MESSAGE,
                        validResult()
                )
        );
    }

    // ========================================================
    // D. Lifecycle status restrictions
    // ========================================================

    @Test
    void shouldRejectNullOutcomeStatus() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandExecutionOutcome(
                        null,
                        validResult(),
                        null,
                        null
                )
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {
                    "CLAIMED",
                    "LEASE_EXPIRED",
                    "CANCELLED"
            }
    )
    void shouldRejectUnsupportedLifecycleStatus(
            CommandAttemptStatus status
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandExecutionOutcome(
                        status,
                        null,
                        null,
                        null
                )
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {
                    "CLAIMED",
                    "LEASE_EXPIRED",
                    "CANCELLED"
            }
    )
    void shouldRejectUnsupportedStatusEvenWithValidResult(
            CommandAttemptStatus status
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandExecutionOutcome(
                        status,
                        validResult(),
                        null,
                        null
                )
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {
                    "CLAIMED",
                    "LEASE_EXPIRED",
                    "CANCELLED"
            }
    )
    void shouldRejectUnsupportedStatusEvenWithErrorDetails(
            CommandAttemptStatus status
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandExecutionOutcome(
                        status,
                        null,
                        ERROR_CODE,
                        ERROR_MESSAGE
                )
        );
    }

    // ========================================================
    // E. JSON result structure
    // ========================================================

    private static Stream<JsonNode> invalidResults() {

        return Stream.of(

                MAPPER.getNodeFactory().nullNode(),

                MAPPER.getNodeFactory().textNode(
                        "invalid-result"
                ),

                MAPPER.getNodeFactory().numberNode(
                        100
                ),

                MAPPER.getNodeFactory().numberNode(
                        10.5
                ),

                MAPPER.getNodeFactory().booleanNode(
                        true
                ),

                MAPPER.getNodeFactory().booleanNode(
                        false
                ),

                MAPPER.createArrayNode(),

                MAPPER.createArrayNode().add(1),

                MAPPER.getNodeFactory().missingNode()
        );
    }

    @ParameterizedTest
    @MethodSource("invalidResults")
    void shouldRejectNonObjectSuccessfulResult(
            JsonNode result
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.succeeded(
                        result
                )
        );
    }

    @ParameterizedTest
    @MethodSource("invalidResults")
    void shouldRejectNonObjectFailedResult(
            JsonNode result
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        result
                )
        );
    }

    // ========================================================
    // F. Blank error text validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "   ",
            "\t",
            "\n",
            "\r",
            "\u2003",
            "\u3000"
    })
    void shouldRejectBlankErrorCode(
            String errorCode
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        errorCode,
                        ERROR_MESSAGE
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "   ",
            "\t",
            "\n",
            "\r",
            "\u2003",
            "\u3000"
    })
    void shouldRejectBlankErrorMessage(
            String errorMessage
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        errorMessage
                )
        );
    }

    // ========================================================
    // G. Surrounding whitespace validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            " ERROR",
            "ERROR ",
            " ERROR ",
            "\tERROR",
            "ERROR\t",
            "\u2003ERROR",
            "ERROR\u2003",
            "\u3000ERROR",
            "ERROR\u3000"
    })
    void shouldRejectSurroundingWhitespaceInErrorCode(
            String errorCode
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        errorCode,
                        ERROR_MESSAGE
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            " Failure",
            "Failure ",
            " Failure ",
            "\tFailure",
            "Failure\t",
            "\u2003Failure",
            "Failure\u2003",
            "\u3000Failure",
            "Failure\u3000"
    })
    void shouldRejectSurroundingWhitespaceInErrorMessage(
            String errorMessage
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        errorMessage
                )
        );
    }

    // ========================================================
    // H. Error length boundaries
    // ========================================================

    @Test
    void shouldAcceptSingleCharacterErrorCode() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        "E",
                        ERROR_MESSAGE
                );

        assertEquals("E", outcome.errorCode());
    }

    @Test
    void shouldAcceptMaximumErrorCodeLength() {

        String errorCode =
                "E".repeat(
                        CommandLimits.MAX_ERROR_CODE_LENGTH
                );

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        errorCode,
                        ERROR_MESSAGE
                );

        assertEquals(
                CommandLimits.MAX_ERROR_CODE_LENGTH,
                outcome.errorCode().length()
        );

        assertEquals(
                errorCode,
                outcome.errorCode()
        );
    }

    @Test
    void shouldRejectErrorCodeAboveMaximumLength() {

        String errorCode =
                "E".repeat(
                        CommandLimits.MAX_ERROR_CODE_LENGTH + 1
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        errorCode,
                        ERROR_MESSAGE
                )
        );
    }

    @Test
    void shouldAcceptSingleCharacterErrorMessage() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        "E"
                );

        assertEquals("E", outcome.errorMessage());
    }

    @Test
    void shouldAcceptMaximumErrorMessageLength() {

        String errorMessage =
                "M".repeat(
                        CommandLimits.MAX_ERROR_MESSAGE_LENGTH
                );

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        errorMessage
                );

        assertEquals(
                CommandLimits.MAX_ERROR_MESSAGE_LENGTH,
                outcome.errorMessage().length()
        );

        assertEquals(
                errorMessage,
                outcome.errorMessage()
        );
    }

    @Test
    void shouldRejectErrorMessageAboveMaximumLength() {

        String errorMessage =
                "M".repeat(
                        CommandLimits.MAX_ERROR_MESSAGE_LENGTH + 1
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        errorMessage
                )
        );
    }

    // ========================================================
    // I. ISO control character validation
    // ========================================================

    private static Stream<String> controlCharacterTexts() {

        return Stream.of(

                "A" + (char) 0x0000 + "B",

                "A" + (char) 0x0001 + "B",

                "A" + (char) 0x0008 + "B",

                "A\tB",

                "A\nB",

                "A\rB",

                "A" + (char) 0x001B + "B",

                "A" + (char) 0x001F + "B",

                "A" + (char) 0x007F + "B",

                "A" + (char) 0x0080 + "B",

                "A" + (char) 0x0085 + "B",

                "A" + (char) 0x009F + "B"
        );
    }

    @ParameterizedTest
    @MethodSource("controlCharacterTexts")
    void shouldRejectControlCharactersInErrorCode(
            String errorCode
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        errorCode,
                        ERROR_MESSAGE
                )
        );
    }

    @ParameterizedTest
    @MethodSource("controlCharacterTexts")
    void shouldRejectControlCharactersInErrorMessage(
            String errorMessage
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        errorMessage
                )
        );
    }

    // ========================================================
    // J. Unicode integrity
    // ========================================================

    private static Stream<String> invalidUnicodeTexts() {

        return Stream.of(

                String.valueOf((char) 0xD800),

                String.valueOf((char) 0xDBFF),

                String.valueOf((char) 0xDC00),

                String.valueOf((char) 0xDFFF),

                "A" + (char) 0xD800,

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
    @MethodSource("invalidUnicodeTexts")
    void shouldRejectInvalidUnicodeInErrorCode(
            String errorCode
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        errorCode,
                        ERROR_MESSAGE
                )
        );
    }

    @ParameterizedTest
    @MethodSource("invalidUnicodeTexts")
    void shouldRejectInvalidUnicodeInErrorMessage(
            String errorMessage
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        errorMessage
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ASCII",
            "caf\u00E9",
            "\u4E2D\u6587",
            "\u0915\u092E\u093E\u0902\u0921",
            "\uD83D\uDE00",
            "CloudForge \uD83D\uDE80",
            "A B"
    })
    void shouldPreserveValidUnicodeErrorCode(
            String errorCode
    ) {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        errorCode,
                        ERROR_MESSAGE
                );

        assertEquals(
                errorCode,
                outcome.errorCode()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ASCII",
            "caf\u00E9",
            "\u4E2D\u6587",
            "\u0915\u092E\u093E\u0902\u0921",
            "\uD83D\uDE00",
            "CloudForge \uD83D\uDE80",
            "A B"
    })
    void shouldPreserveValidUnicodeErrorMessage(
            String errorMessage
    ) {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        errorMessage
                );

        assertEquals(
                errorMessage,
                outcome.errorMessage()
        );
    }

    @Test
    void shouldMeasureErrorCodeInUtf16CodeUnits() {

        String emoji = "\uD83D\uDE00";

        String errorCode =
                emoji.repeat(
                        CommandLimits.MAX_ERROR_CODE_LENGTH / 2
                );

        assertEquals(
                CommandLimits.MAX_ERROR_CODE_LENGTH,
                errorCode.length()
        );

        assertDoesNotThrow(
                () -> CommandExecutionOutcome.failed(
                        errorCode,
                        ERROR_MESSAGE
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        errorCode + emoji,
                        ERROR_MESSAGE
                )
        );
    }

    @Test
    void shouldMeasureErrorMessageInUtf16CodeUnits() {

        String emoji = "\uD83D\uDE00";

        String errorMessage =
                emoji.repeat(
                        CommandLimits.MAX_ERROR_MESSAGE_LENGTH / 2
                );

        assertEquals(
                CommandLimits.MAX_ERROR_MESSAGE_LENGTH,
                errorMessage.length()
        );

        assertDoesNotThrow(
                () -> CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        errorMessage
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        errorMessage + emoji
                )
        );
    }

    // ========================================================
    // K. Defensive copying
    // ========================================================

    @Test
    void shouldDefensivelyCopySuccessfulResultAtConstruction() {

        ObjectNode source = validResult();

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        source
                );

        source.put("acknowledged", false);

        source.put("unexpected", true);

        assertTrue(
                outcome.result()
                        .get("acknowledged")
                        .booleanValue()
        );

        assertFalse(
                outcome.result()
                        .has("unexpected")
        );
    }

    @Test
    void shouldDefensivelyCopyFailedResultAtConstruction() {

        ObjectNode source = validResult();

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        source
                );

        source.removeAll();

        assertEquals(
                validResult(),
                outcome.result()
        );
    }

    @Test
    void shouldDefensivelyCopySuccessfulResultOnAccess() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        validResult()
                );

        ObjectNode returned =
                (ObjectNode) outcome.result();

        returned.put("acknowledged", false);

        assertTrue(
                outcome.result()
                        .get("acknowledged")
                        .booleanValue()
        );
    }

    @Test
    void shouldDefensivelyCopyFailedResultOnAccess() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        validResult()
                );

        ObjectNode returned =
                (ObjectNode) outcome.result();

        returned.removeAll();

        assertEquals(
                validResult(),
                outcome.result()
        );
    }

    @Test
    void shouldReturnIndependentResultCopies() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        validResult()
                );

        JsonNode first = outcome.result();

        JsonNode second = outcome.result();

        assertNotSame(first, second);

        assertEquals(first, second);
    }

    @Test
    void shouldDeepCopyNestedObjectsAtConstruction() {

        ObjectNode source = nestedResult();

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        source
                );

        ObjectNode sourceDetails =
                (ObjectNode) source.get("details");

        sourceDetails.put(
                "acknowledged",
                false
        );

        assertTrue(
                outcome.result()
                        .get("details")
                        .get("acknowledged")
                        .booleanValue()
        );
    }

    @Test
    void shouldDeepCopyNestedArraysAtConstruction() {

        ObjectNode source = nestedResult();

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        source
                );

        ObjectNode sourceItem =
                (ObjectNode) source.get("items").get(0);

        sourceItem.put("value", 999);

        assertEquals(
                10,
                outcome.result()
                        .get("items")
                        .get(0)
                        .get("value")
                        .intValue()
        );
    }

    @Test
    void shouldDeepCopyNestedObjectsOnAccess() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        nestedResult()
                );

        ObjectNode returnedDetails =
                (ObjectNode) outcome.result()
                        .get("details");

        returnedDetails.put(
                "acknowledged",
                false
        );

        assertTrue(
                outcome.result()
                        .get("details")
                        .get("acknowledged")
                        .booleanValue()
        );
    }

    @Test
    void shouldDeepCopyNestedArraysOnAccess() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        nestedResult()
                );

        ObjectNode returnedItem =
                (ObjectNode) outcome.result()
                        .get("items")
                        .get(0);

        returnedItem.put("value", 999);

        assertEquals(
                10,
                outcome.result()
                        .get("items")
                        .get(0)
                        .get("value")
                        .intValue()
        );
    }

    @Test
    void shouldReturnNullWhenFailedResultIsAbsent() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE
                );

        assertNull(outcome.result());

        assertNull(outcome.result());
    }

    // ========================================================
    // L. Record equality and hash code
    // ========================================================

    @Test
    void shouldConsiderEquivalentSuccessfulOutcomesEqual() {

        CommandExecutionOutcome first =
                CommandExecutionOutcome.succeeded(
                        validResult()
                );

        CommandExecutionOutcome second =
                CommandExecutionOutcome.succeeded(
                        validResult()
                );

        assertEquals(first, second);

        assertEquals(
                first.hashCode(),
                second.hashCode()
        );
    }

    @Test
    void shouldConsiderEquivalentFailedOutcomesEqual() {

        CommandExecutionOutcome first =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE
                );

        CommandExecutionOutcome second =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        null
                );

        assertEquals(first, second);

        assertEquals(
                first.hashCode(),
                second.hashCode()
        );
    }

    @Test
    void shouldDistinguishDifferentExecutionStatuses() {

        CommandExecutionOutcome successful =
                CommandExecutionOutcome.succeeded(
                        validResult()
                );

        CommandExecutionOutcome failed =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        validResult()
                );

        assertNotEquals(
                successful,
                failed
        );
    }

    @Test
    void shouldDistinguishDifferentResultValues() {

        ObjectNode firstResult =
                validResult();

        ObjectNode secondResult =
                validResult();

        secondResult.put(
                "acknowledged",
                false
        );

        assertNotEquals(

                CommandExecutionOutcome.succeeded(
                        firstResult
                ),

                CommandExecutionOutcome.succeeded(
                        secondResult
                )
        );
    }

    @Test
    void shouldDistinguishDifferentErrorCodes() {

        assertNotEquals(

                CommandExecutionOutcome.failed(
                        "ERROR_A",
                        ERROR_MESSAGE
                ),

                CommandExecutionOutcome.failed(
                        "ERROR_B",
                        ERROR_MESSAGE
                )
        );
    }

    @Test
    void shouldDistinguishDifferentErrorMessages() {

        assertNotEquals(

                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        "Failure A"
                ),

                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        "Failure B"
                )
        );
    }

    @Test
    void shouldPreserveHashCodeAfterSourceMutation() {

        ObjectNode source = nestedResult();

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        source
                );

        int originalHashCode =
                outcome.hashCode();

        source.removeAll();

        assertEquals(
                originalHashCode,
                outcome.hashCode()
        );
    }

    @Test
    void shouldPreserveHashCodeAfterAccessorMutation() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        nestedResult()
                );

        int originalHashCode =
                outcome.hashCode();

        ObjectNode returned =
                (ObjectNode) outcome.result();

        returned.removeAll();

        assertEquals(
                originalHashCode,
                outcome.hashCode()
        );
    }

    // ========================================================
    // M. Sensitive diagnostic protection
    // ========================================================

    @Test
    void shouldRedactSuccessfulResultInToString() {

        ObjectNode result =
                MAPPER.createObjectNode();

        result.put(
                "privateField",
                "CONFIDENTIAL_RESULT"
        );

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        result
                );

        String diagnostic =
                outcome.toString();

        assertTrue(
                diagnostic.contains(
                        "status=SUCCEEDED"
                )
        );

        assertTrue(
                diagnostic.contains(
                        "result=[REDACTED]"
                )
        );

        assertTrue(
                diagnostic.contains(
                        "errorCode=null"
                )
        );

        assertTrue(
                diagnostic.contains(
                        "errorMessage=null"
                )
        );

        assertFalse(
                diagnostic.contains(
                        "privateField"
                )
        );

        assertFalse(
                diagnostic.contains(
                        "CONFIDENTIAL_RESULT"
                )
        );
    }

    @Test
    void shouldRedactFailedResultAndErrorsInToString() {

        ObjectNode result =
                MAPPER.createObjectNode();

        result.put(
                "privateField",
                "CONFIDENTIAL_RESULT"
        );

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        "CONFIDENTIAL_CODE",
                        "CONFIDENTIAL_MESSAGE",
                        result
                );

        String diagnostic =
                outcome.toString();

        assertTrue(
                diagnostic.contains("status=FAILED")
        );

        assertTrue(
                diagnostic.contains("result=[REDACTED]")
        );

        assertTrue(
                diagnostic.contains("errorCode=[REDACTED]")
        );

        assertTrue(
                diagnostic.contains("errorMessage=[REDACTED]")
        );

        assertFalse(
                diagnostic.contains("CONFIDENTIAL_RESULT")
        );

        assertFalse(
                diagnostic.contains("CONFIDENTIAL_CODE")
        );

        assertFalse(
                diagnostic.contains("CONFIDENTIAL_MESSAGE")
        );

        assertFalse(
                diagnostic.contains("privateField")
        );
    }

    @Test
    void shouldRepresentAbsentFailedResultAsNull() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE
                );

        String diagnostic =
                outcome.toString();

        assertTrue(
                diagnostic.contains("result=null")
        );

        assertFalse(
                diagnostic.contains(ERROR_MESSAGE)
        );
    }

    @Test
    void shouldRepresentAbsentErrorMessageAsNull() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        null
                );

        assertTrue(
                outcome.toString()
                        .contains("errorMessage=null")
        );
    }

    @Test
    void shouldNotExposeInvalidErrorCodeInException() {

        String sensitiveCode =
                "CONFIDENTIAL_CODE"
                        + "X".repeat(
                                CommandLimits.MAX_ERROR_CODE_LENGTH
                        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> CommandExecutionOutcome.failed(
                                sensitiveCode,
                                ERROR_MESSAGE
                        )
                );

        assertFalse(
                exception.getMessage()
                        .contains("CONFIDENTIAL_CODE")
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldNotExposeInvalidErrorMessageInException() {

        String sensitiveMessage =
                "CONFIDENTIAL_MESSAGE\n";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> CommandExecutionOutcome.failed(
                                ERROR_CODE,
                                sensitiveMessage
                        )
                );

        assertFalse(
                exception.getMessage()
                        .contains("CONFIDENTIAL_MESSAGE")
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldNotExposeInvalidResultInException() {

        JsonNode sensitiveResult =
                MAPPER.getNodeFactory()
                        .textNode("CONFIDENTIAL_RESULT");

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> CommandExecutionOutcome.succeeded(
                                sensitiveResult
                        )
                );

        assertFalse(
                exception.getMessage()
                        .contains("CONFIDENTIAL_RESULT")
        );

        assertNull(exception.getCause());
    }
}