package com.cloudforge.controlplane.command.validation;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandPayloadValidatorTest {

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private final CommandPayloadValidator validator =
            new CommandPayloadValidator(MAPPER);

    private ObjectNode messagePayload(String message) {

        return MAPPER.createObjectNode()
                .put("message", message);
    }

    private void validate(JsonNode payload) {

        validator.validate(
                CommandType.NO_OP,
                1,
                payload
        );
    }

    // ========================================================
    // A. Accepted payloads
    // ========================================================

    @Test
    void shouldAcceptEmptyPayload() {

        assertDoesNotThrow(
                () -> validate(
                        MAPPER.createObjectNode()
                )
        );
    }

    @Test
    void shouldAcceptValidMessage() {

        assertDoesNotThrow(
                () -> validate(
                        messagePayload("Hello CloudForge")
                )
        );
    }

    @Test
    void shouldPreserveMessageWhitespace() {

        String message = "  Hello CloudForge  ";

        ObjectNode payload = messagePayload(message);

        validate(payload);

        assertEquals(
                message,
                payload.get("message").textValue()
        );
    }

    @Test
    void shouldAcceptMaximumMessageLength() {

        assertDoesNotThrow(
                () -> validate(
                        messagePayload(
                                "a".repeat(
                                        CommandLimits
                                                .MAX_NO_OP_MESSAGE_LENGTH
                                )
                        )
                )
        );
    }

    @Test
    void shouldAcceptValidUnicode() {

        assertDoesNotThrow(
                () -> validate(
                        messagePayload(
                                "\u0CA8\u0CAE\u0CB8\u0CCD"
                                + "\u0C95\u0CBE\u0CB0"
                                + " \uD83D\uDE80"
                        )
                )
        );
    }

    @Test
    void shouldAcceptMaximumSupplementaryCharacterLength() {

        String message = "\uD83D\uDE80".repeat(512);

        assertEquals(1024, message.length());

        assertDoesNotThrow(
                () -> validate(messagePayload(message))
        );
    }

    @Test
    void shouldValidateRequestDirectly() {

        CommandCreationRequest request =
                CommandCreationRequest.withDefaults(
                        UUID.randomUUID(),
                        CommandType.NO_OP,
                        messagePayload("Hello"),
                        UUID.randomUUID()
                );

        assertDoesNotThrow(
                () -> validator.validate(request)
        );
    }

    // ========================================================
    // B. Required parameters and structure
    // ========================================================

    @Test
    void shouldRejectNullObjectMapper() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandPayloadValidator(null)
        );
    }

    @Test
    void shouldRejectNullRequest() {

        assertThrows(
                NullPointerException.class,
                () -> validator.validate(null)
        );
    }

    @Test
    void shouldRejectNullCommandType() {

        assertThrows(
                NullPointerException.class,
                () -> validator.validate(
                        null,
                        1,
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

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 2, 100})
    void shouldRejectUnsupportedPayloadVersion(int version) {

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(
                        CommandType.NO_OP,
                        version,
                        MAPPER.createObjectNode()
                )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[]",
            "\"text\"",
            "123",
            "true",
            "null"
    })
    void shouldRejectNonObjectRoot(String json)
            throws Exception {

        JsonNode payload = MAPPER.readTree(json);

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(payload)
        );
    }

    // ========================================================
    // C. Unsupported fields
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "unknown",
            "Message",
            "shellCommand",
            "arguments",
            "script"
    })
    void shouldRejectUnknownFields(String field) {

        ObjectNode payload =
                MAPPER.createObjectNode()
                        .put(field, "value");

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(payload)
        );
    }

    @Test
    void shouldRejectAdditionalFieldAlongsideMessage() {

        ObjectNode payload =
                messagePayload("Hello");

        payload.put("additional", true);

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(payload)
        );
    }

    // ========================================================
    // D. Message types and content
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"message\":null}",
            "{\"message\":123}",
            "{\"message\":true}",
            "{\"message\":[]}",
            "{\"message\":{}}"
    })
    void shouldRejectNonTextualMessage(String json)
            throws Exception {

        JsonNode payload = MAPPER.readTree(json);

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(payload)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "   ",
            "\t",
            "\n",
            "\u2003"
    })
    void shouldRejectBlankMessages(String message) {

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(messagePayload(message))
        );
    }

    @Test
    void shouldRejectOversizedMessage() {

        String message = "a".repeat(
                CommandLimits.MAX_NO_OP_MESSAGE_LENGTH + 1
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(messagePayload(message))
        );
    }

    @Test
    void shouldRejectOversizedSupplementaryMessage() {

        String message = "\uD83D\uDE80".repeat(513);

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(messagePayload(message))
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Hello\nWorld",
            "Hello\rWorld",
            "Hello\tWorld",
            "Hello\0World",
            "Hello\u007FWorld",
            "Hello\u0085World"
    })
    void shouldRejectControlCharacters(String message) {

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(messagePayload(message))
        );
    }

    // ========================================================
    // E. Unicode integrity
    // ========================================================

    @Test
    void shouldRejectUnpairedHighSurrogate() {

        String message = String.valueOf(
                (char) 0xD800
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(messagePayload(message))
        );
    }

    @Test
    void shouldRejectUnpairedLowSurrogate() {

        String message = String.valueOf(
                (char) 0xDC00
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(messagePayload(message))
        );
    }

    @Test
    void shouldRejectMalformedSurrogatePair() {

        String message = new String(
                new char[] {
                        (char) 0xD800,
                        'A'
                }
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> validate(messagePayload(message))
        );
    }

    // ========================================================
    // F. Serialization boundaries
    // ========================================================

    @Test
    void shouldAcceptMaximumSerializedPayloadSize()
            throws Exception {

        ObjectMapper mapper = mock(ObjectMapper.class);

        ObjectNode payload =
                messagePayload("Hello");

        when(mapper.writeValueAsBytes(payload))
                .thenReturn(
                        new byte[
                                CommandLimits.MAX_PAYLOAD_BYTES
                        ]
                );

        CommandPayloadValidator boundedValidator =
                new CommandPayloadValidator(mapper);

        assertDoesNotThrow(
                () -> boundedValidator.validate(
                        CommandType.NO_OP,
                        1,
                        payload
                )
        );

        verify(mapper).writeValueAsBytes(payload);
    }

    @Test
    void shouldRejectOversizedSerializedPayload()
            throws Exception {

        ObjectMapper mapper = mock(ObjectMapper.class);

        ObjectNode payload =
                messagePayload("Hello");

        when(mapper.writeValueAsBytes(payload))
                .thenReturn(
                        new byte[
                                CommandLimits.MAX_PAYLOAD_BYTES + 1
                        ]
                );

        CommandPayloadValidator boundedValidator =
                new CommandPayloadValidator(mapper);

        assertThrows(
                IllegalArgumentException.class,
                () -> boundedValidator.validate(
                        CommandType.NO_OP,
                        1,
                        payload
                )
        );
    }

    @Test
    void shouldRejectEmptySerializedPayload()
            throws Exception {

        ObjectMapper mapper = mock(ObjectMapper.class);

        ObjectNode payload =
                messagePayload("Hello");

        when(mapper.writeValueAsBytes(payload))
                .thenReturn(new byte[0]);

        CommandPayloadValidator boundedValidator =
                new CommandPayloadValidator(mapper);

        assertThrows(
                IllegalArgumentException.class,
                () -> boundedValidator.validate(
                        CommandType.NO_OP,
                        1,
                        payload
                )
        );
    }

    @Test
    void shouldSanitizeSerializationFailure()
            throws Exception {

        ObjectMapper mapper = mock(ObjectMapper.class);

        ObjectNode payload =
                messagePayload("Hello");

        when(mapper.writeValueAsBytes(payload))
                .thenThrow(
                        new JsonProcessingException(
                                "sensitive-internal-details"
                        ) {
                        }
                );

        CommandPayloadValidator boundedValidator =
                new CommandPayloadValidator(mapper);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> boundedValidator.validate(
                                CommandType.NO_OP,
                                1,
                                payload
                        )
                );

        assertEquals(
                "Command payload cannot be serialized",
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertFalse(
                exception.getMessage().contains(
                        "sensitive-internal-details"
                )
        );
    }

    @Test
    void shouldRejectInvalidStructureBeforeSerialization()
            throws Exception {

        ObjectMapper mapper = mock(ObjectMapper.class);

        CommandPayloadValidator boundedValidator =
                new CommandPayloadValidator(mapper);

        ObjectNode invalidPayload =
                MAPPER.createObjectNode()
                        .put("unknown", "value");

        assertThrows(
                IllegalArgumentException.class,
                () -> boundedValidator.validate(
                        CommandType.NO_OP,
                        1,
                        invalidPayload
                )
        );

        verifyNoInteractions(mapper);
    }
}