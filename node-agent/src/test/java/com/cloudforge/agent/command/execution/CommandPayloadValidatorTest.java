package com.cloudforge.agent.command.execution;

import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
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
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class CommandPayloadValidatorTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

    private static final CommandType COMMAND_TYPE =
            CommandType.NO_OP;

    private static final int PAYLOAD_VERSION =
            CommandLimits.PAYLOAD_VERSION_1;

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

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

    private static final String LEASE_TOKEN =
            "A".repeat(43);

    private final CommandPayloadValidator validator =
            new CommandPayloadValidator();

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
                COMMAND_TYPE,
                PAYLOAD_VERSION,
                payload,
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                CLAIMED_AT.plusSeconds(30),
                CLAIMED_AT.plusSeconds(300)
        );
    }

    private void validate(JsonNode payload) {

        validator.validate(
                COMMAND_TYPE,
                PAYLOAD_VERSION,
                payload
        );
    }

    // ========================================================
    // B. Valid NO_OP payloads
    // ========================================================

    @Test
    void shouldAcceptEmptyPayload() {

        assertDoesNotThrow(
                () -> validate(
                        MAPPER.createObjectNode()
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "A",
            "Hello CloudForge",
            "Hello World",
            "123456789",
            "NO_OP",
            " Leading whitespace",
            "Trailing whitespace ",
            " Both sides ",
            "Multiple   spaces",
            "command=value",
            "{\"example\":true}",
            "echo CloudForge",
            "docker ps",
            "caf\u00E9",
            "\u4E2D\u6587",
            "\u0916\u092E\u093E\u0902\u0921",
            "\uD83D\uDE00",
            "CloudForge \uD83D\uDE80"
    })
    void shouldAcceptValidMessage(
            String message
    ) {

        assertDoesNotThrow(
                () -> validate(
                        messagePayload(message)
                )
        );
    }

    @Test
    void shouldAcceptEscapedJsonCharacters() {

        String message =
                "Quotes: \"example\" and slash: \\";

        assertDoesNotThrow(
                () -> validate(
                        messagePayload(message)
                )
        );
    }

    // ========================================================
    // C. Null argument validation
    // ========================================================

    @Test
    void shouldRejectNullCommandType() {

        assertThrows(
                NullPointerException.class,
                () -> validator.validate(
                        null,
                        PAYLOAD_VERSION,
                        MAPPER.createObjectNode()
                )
        );
    }

    @Test
    void shouldRejectNullPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(null)
        );
    }

    @Test
    void shouldRejectNullAssignment() {

        assertThrows(
                NullPointerException.class,
                () -> validator.validate(
                        (AgentCommandAssignment) null
                )
        );
    }

    // ========================================================
    // D. Payload version validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -100,
            -10,
            -1,
            0,
            2,
            3,
            10,
            100,
            Integer.MAX_VALUE
    })
    void shouldRejectUnsupportedPayloadVersion(
            int version
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                COMMAND_TYPE,
                                version,
                                MAPPER.createObjectNode()
                        )
                );

        assertEquals(
                "Unsupported command payload version",
                exception.getMessage()
        );
    }

    @Test
    void shouldAcceptSupportedPayloadVersion() {

        assertDoesNotThrow(
                () -> validator.validate(
                        COMMAND_TYPE,
                        CommandLimits.PAYLOAD_VERSION_1,
                        MAPPER.createObjectNode()
                )
        );
    }

    // ========================================================
    // E. Invalid payload structures
    // ========================================================

    private static Stream<JsonNode> invalidPayloads() {

        return Stream.of(

                MAPPER.getNodeFactory().nullNode(),

                MAPPER.getNodeFactory().missingNode(),

                MAPPER.getNodeFactory().textNode("message"),

                MAPPER.getNodeFactory().textNode(""),

                MAPPER.getNodeFactory().numberNode(0),

                MAPPER.getNodeFactory().numberNode(-1),

                MAPPER.getNodeFactory().numberNode(10.5),

                MAPPER.getNodeFactory().booleanNode(true),

                MAPPER.getNodeFactory().booleanNode(false),

                MAPPER.createArrayNode(),

                MAPPER.createArrayNode().add("message"),

                MAPPER.createArrayNode().add(MAPPER.createObjectNode())
        );
    }

    @ParameterizedTest
    @MethodSource("invalidPayloads")
    void shouldRejectNonObjectPayload(
            JsonNode payload
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validate(payload)
                );

        assertEquals(
                "Command payload must be a JSON object",
                exception.getMessage()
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
            "messages",
            "message ",
            " message",
            "command",
            "commandType",
            "action",
            "script",
            "arguments",
            "credential",
            "leaseToken",
            "nodeId",
            "registrationEpoch",
            "payloadVersion",
            "result",
            "errorCode",
            "unexpected"
    })
    void shouldRejectUnknownField(
            String fieldName
    ) {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put(
                fieldName,
                "example"
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validate(payload)
                );

        assertEquals(
                "NO_OP payload contains unsupported fields",
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "action",
            "command",
            "script",
            "credential",
            "leaseToken",
            "Message",
            "unexpected"
    })
    void shouldRejectAdditionalFieldAlongsideMessage(
            String fieldName
    ) {

        ObjectNode payload =
                messagePayload("Valid message");

        payload.put(
                fieldName,
                "unexpected"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(payload)
        );
    }

    @Test
    void shouldRejectUnknownFieldWithNullValue() {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.putNull("unexpected");

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(payload)
        );
    }

    @Test
    void shouldRejectMultipleUnknownFields() {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put("action", "restart");

        payload.put("target", "container");

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(payload)
        );
    }

    // ========================================================
    // G. Invalid message types
    // ========================================================

    private static Stream<JsonNode> invalidMessageValues() {

        return Stream.of(

                MAPPER.getNodeFactory().nullNode(),

                MAPPER.getNodeFactory().numberNode(0),

                MAPPER.getNodeFactory().numberNode(1),

                MAPPER.getNodeFactory().numberNode(-1),

                MAPPER.getNodeFactory().numberNode(1.5),

                MAPPER.getNodeFactory().booleanNode(true),

                MAPPER.getNodeFactory().booleanNode(false),

                MAPPER.createArrayNode(),

                MAPPER.createArrayNode().add("example"),

                MAPPER.createObjectNode(),

                MAPPER.createObjectNode()
                        .put("text", "example"),

                MAPPER.getNodeFactory().missingNode()
        );
    }

    @ParameterizedTest
    @MethodSource("invalidMessageValues")
    void shouldRejectNonTextualMessage(
            JsonNode message
    ) {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.set(
                "message",
                message
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validate(payload)
                );

        assertEquals(
                "NO_OP message must be a string",
                exception.getMessage()
        );
    }

    // ========================================================
    // H. Blank message validation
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
            "\u2000",
            "\u2001",
            "\u2002",
            "\u2003",
            "\u2004",
            "\u2005",
            "\u2006",
            "\u2008",
            "\u2009",
            "\u200A",
            "\u2028",
            "\u2029",
            "\u205F",
            "\u3000"
    })
    void shouldRejectBlankMessage(
            String message
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validate(
                                messagePayload(message)
                        )
                );

        assertEquals(
                "NO_OP message cannot be blank",
                exception.getMessage()
        );
    }

    // ========================================================
    // I. Message length boundaries
    // ========================================================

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
    void shouldAcceptMessageWithinMaximumLength(
            int length
    ) {

        assertDoesNotThrow(
                () -> validate(
                        messagePayload(
                                "A".repeat(length)
                        )
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            1025,
            1026,
            2048,
            4096,
            16384
    })
    void shouldRejectMessageAboveMaximumLength(
            int length
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validate(
                                messagePayload(
                                        "A".repeat(length)
                                )
                        )
                );

        assertEquals(
                "NO_OP message exceeds maximum length",
                exception.getMessage()
        );
    }

    @Test
    void shouldAcceptMaximumLengthMultibyteMessage() {

        String message =
                "\u4E2D".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH
                );

        assertDoesNotThrow(
                () -> validate(
                        messagePayload(message)
                )
        );
    }

    @Test
    void shouldAcceptMaximumLengthSupplementaryUnicode() {

        String emoji = "\uD83D\uDE00";

        String message = emoji.repeat(
                CommandLimits.MAX_NO_OP_MESSAGE_LENGTH / 2
        );

        assertEquals(
                CommandLimits.MAX_NO_OP_MESSAGE_LENGTH,
                message.length()
        );

        assertDoesNotThrow(
                () -> validate(
                        messagePayload(message)
                )
        );
    }

    @Test
    void shouldRejectSupplementaryUnicodeAboveMaximumLength() {

        String emoji = "\uD83D\uDE00";

        String message = emoji.repeat(
                CommandLimits.MAX_NO_OP_MESSAGE_LENGTH / 2 + 1
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(
                        messagePayload(message)
                )
        );
    }

    @Test
    void shouldAcceptMixedUnicodeAtExactLengthBoundary() {

        String message =
                "A".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH - 2
                ) + "\uD83D\uDE00";

        assertEquals(
                CommandLimits.MAX_NO_OP_MESSAGE_LENGTH,
                message.length()
        );

        assertDoesNotThrow(
                () -> validate(
                        messagePayload(message)
                )
        );
    }

    @Test
    void shouldRejectMixedUnicodeAboveExactLengthBoundary() {

        String message =
                "A".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH - 1
                ) + "\uD83D\uDE00";

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(
                        messagePayload(message)
                )
        );
    }

    // ========================================================
    // J. ISO control character validation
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
    void shouldRejectEveryIsoControlCharacter(
            String message
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validate(
                                messagePayload(message)
                        )
                );

        assertEquals(
                "NO_OP message contains control characters",
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\tHello",
            "Hello\t",
            "\nHello",
            "Hello\n",
            "\rHello",
            "Hello\r",
            "Hello\r\nWorld"
    })
    void shouldRejectControlCharactersAtMessageBoundaries(
            String message
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(
                        messagePayload(message)
                )
        );
    }

    // ========================================================
    // K. Unicode integrity validation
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

                "A" + (char) 0xDFFF + "B",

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
                }),

                "\uD83D\uDE00" + (char) 0xD800,

                (char) 0xDC00 + "\uD83D\uDE00"
        );
    }

    @ParameterizedTest
    @MethodSource("malformedUnicodeMessages")
    void shouldRejectMalformedUnicode(
            String message
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validate(
                                messagePayload(message)
                        )
                );

        assertEquals(
                "NO_OP message contains invalid Unicode",
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\uD800\uDC00",
            "\uDBFF\uDFFF",
            "\uD83D\uDE00",
            "\uD83D\uDE00\uD83D\uDE80",
            "A\uD83D\uDE00B",
            "\u00E9\u4E2D\uD83D\uDE00",
            "\uD83D\uDE00 CloudForge"
    })
    void shouldAcceptValidUnicodeSurrogatePairs(
            String message
    ) {

        assertDoesNotThrow(
                () -> validate(
                        messagePayload(message)
                )
        );
    }

    // ========================================================
    // L. Serialized JSON size contract
    // ========================================================

    @Test
    void shouldAcceptEmptyObjectWithinPayloadByteLimit()
            throws Exception {

        ObjectNode payload =
                MAPPER.createObjectNode();

        byte[] bytes =
                MAPPER.writeValueAsBytes(payload);

        assertTrue(
                CommandLimits.isValidPayloadSize(
                        bytes.length
                )
        );

        assertDoesNotThrow(
                () -> validate(payload)
        );
    }

    @Test
    void shouldAcceptMaximumLengthEscapedMessage()
            throws Exception {

        String message =
                "\"".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH
                );

        ObjectNode payload =
                messagePayload(message);

        byte[] bytes =
                MAPPER.writeValueAsBytes(payload);

        assertTrue(
                bytes.length > message.length()
        );

        assertTrue(
                CommandLimits.isValidPayloadSize(
                        bytes.length
                )
        );

        assertDoesNotThrow(
                () -> validate(payload)
        );
    }

    @Test
    void shouldAcceptMaximumLengthBackslashMessage()
            throws Exception {

        String message =
                "\\".repeat(
                        CommandLimits.MAX_NO_OP_MESSAGE_LENGTH
                );

        ObjectNode payload =
                messagePayload(message);

        assertTrue(
                CommandLimits.isValidPayloadSize(
                        MAPPER.writeValueAsBytes(payload).length
                )
        );

        assertDoesNotThrow(
                () -> validate(payload)
        );
    }

    @Test
    void shouldRejectOversizedPayload() throws Exception {

        ObjectNode payload =
                messagePayload(
                        "A".repeat(
                                CommandLimits.MAX_PAYLOAD_BYTES
                        )
                );

        assertFalse(
                CommandLimits.isValidPayloadSize(
                        MAPPER.writeValueAsBytes(payload).length
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(payload)
        );
    }

    // ========================================================
    // M. Assignment-level validation
    // ========================================================

    @Test
    void shouldAcceptAssignmentWithEmptyPayload() {

        AgentCommandAssignment assignment =
                assignment(
                        MAPPER.createObjectNode()
                );

        assertDoesNotThrow(
                () -> validator.validate(assignment)
        );
    }

    @Test
    void shouldAcceptAssignmentWithValidMessage() {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload("CloudForge")
                );

        assertDoesNotThrow(
                () -> validator.validate(assignment)
        );
    }

    @Test
    void shouldRejectAssignmentWithUnknownPayloadField() {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put("unexpected", true);

        AgentCommandAssignment assignment =
                assignment(payload);

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(assignment)
        );
    }

    @Test
    void shouldRejectAssignmentWithBlankMessage() {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload("   ")
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(assignment)
        );
    }

    @Test
    void shouldRejectAssignmentWithNonTextualMessage() {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put("message", 123);

        AgentCommandAssignment assignment =
                assignment(payload);

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(assignment)
        );
    }

    @Test
    void shouldRejectAssignmentWithOversizedMessage() {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload(
                                "A".repeat(
                                        CommandLimits
                                                .MAX_NO_OP_MESSAGE_LENGTH + 1
                                )
                        )
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(assignment)
        );
    }

    @Test
    void shouldRejectAssignmentWithInvalidUnicode() {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload(
                                String.valueOf(
                                        (char) 0xD800
                                )
                        )
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(assignment)
        );
    }

    @Test
    void shouldKeepPayloadValidationIndependentOfLeaseExpiry() {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload("Valid payload")
                );

        assertTrue(
                assignment.isLeaseExpiredAt(
                        CLAIMED_AT.plusSeconds(31)
                )
        );

        // Payload validation deliberately does not
        // establish temporal execution eligibility.

        assertDoesNotThrow(
                () -> validator.validate(assignment)
        );
    }

    // ========================================================
    // N. Payload mutation protection
    // ========================================================

    @Test
    void shouldNotModifyValidPayload() {

        ObjectNode payload =
                messagePayload("CloudForge");

        JsonNode original =
                payload.deepCopy();

        validate(payload);

        assertEquals(
                original,
                payload
        );
    }

    @Test
    void shouldNotTrimMessageDuringValidation() {

        String message =
                "  CloudForge  ";

        ObjectNode payload =
                messagePayload(message);

        validate(payload);

        assertEquals(
                message,
                payload.get("message").textValue()
        );
    }

    @Test
    void shouldNotModifyInvalidPayload() {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put("unexpected", "value");

        JsonNode original =
                payload.deepCopy();

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(payload)
        );

        assertEquals(
                original,
                payload
        );
    }

    @Test
    void shouldNotModifyAssignmentPayload() {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload("CloudForge")
                );

        JsonNode original =
                assignment.payload();

        validator.validate(assignment);

        assertEquals(
                original,
                assignment.payload()
        );
    }

    // ========================================================
    // O. Diagnostic security
    // ========================================================

    @Test
    void shouldNotExposeUnknownFieldInException() {

        ObjectNode payload =
                MAPPER.createObjectNode();

        payload.put(
                "CONFIDENTIAL_FIELD",
                "CONFIDENTIAL_VALUE"
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validate(payload)
                );

        assertFalse(
                exception.getMessage()
                        .contains("CONFIDENTIAL_FIELD")
        );

        assertFalse(
                exception.getMessage()
                        .contains("CONFIDENTIAL_VALUE")
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldNotExposeInvalidMessageInException() {

        ObjectNode payload =
                messagePayload(
                        "CONFIDENTIAL_MESSAGE\n"
                );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validate(payload)
                );

        assertFalse(
                exception.getMessage()
                        .contains("CONFIDENTIAL_MESSAGE")
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldNotExposeAssignmentLeaseTokenInException() {

        AgentCommandAssignment assignment =
                assignment(
                        messagePayload(
                                "CONFIDENTIAL_MESSAGE\n"
                        )
                );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(assignment)
                );

        assertFalse(
                exception.getMessage()
                        .contains(LEASE_TOKEN)
        );

        assertFalse(
                exception.getMessage()
                        .contains(COMMAND_ID.toString())
        );

        assertFalse(
                exception.getMessage()
                        .contains(ATTEMPT_ID.toString())
        );

        assertFalse(
                exception.getMessage()
                        .contains("CONFIDENTIAL_MESSAGE")
        );

        assertNull(exception.getCause());
    }

    // ========================================================
    // P. Independent repeated validation
    // ========================================================

    @Test
    void shouldSupportRepeatedValidPayloadValidation() {

        for (int index = 0; index < 100; index++) {

            ObjectNode payload =
                    messagePayload(
                            "Message " + index
                    );

            assertDoesNotThrow(
                    () -> validate(payload)
            );
        }
    }

    @Test
    void shouldAcceptValidPayloadAfterInvalidPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(
                        messagePayload("")
                )
        );

        assertDoesNotThrow(
                () -> validate(
                        messagePayload("CloudForge")
                )
        );
    }

    @Test
    void shouldRejectInvalidPayloadAfterValidPayload() {

        assertDoesNotThrow(
                () -> validate(
                        messagePayload("CloudForge")
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(
                        messagePayload("")
                )
        );
    }

    @Test
    void shouldIndependentlyValidateAlternatingPayloads() {

        for (int index = 0; index < 25; index++) {

            assertDoesNotThrow(
                    () -> validate(
                            messagePayload("Valid")
                    )
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> validate(
                            messagePayload("")
                    )
            );
        }
    }
}