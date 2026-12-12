package com.cloudforge.controlplane.command.web;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import java.nio.charset.StandardCharsets;

import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandResultRequestReaderTest {

    // ========================================================
    // A. Test constants
    // ========================================================

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final String VALID_TOKEN =
            "A".repeat(43);

    private static final String INVALID_REQUEST_MESSAGE =
            "Invalid command result request";

    private static final int MAX_BYTES =
            CommandLimits.MAX_RESULT_REQUEST_BYTES;

    private ObjectMapper mapper;

    private CommandResultRequestReader reader;

    // ========================================================
    // B. Test setup
    // ========================================================

    @BeforeEach
    void setUp() {

        mapper = new ObjectMapper();

        reader =
                new CommandResultRequestReader(mapper);
    }

    // ========================================================
    // C. Request fixtures
    // ========================================================

    private ObjectNode successfulBody() {

        ObjectNode body =
                mapper.createObjectNode();

        body.put(
                "attemptId",
                ATTEMPT_ID.toString()
        );

        body.put("registrationEpoch", 1L);

        body.put("leaseToken", VALID_TOKEN);

        body.put("status", "SUCCEEDED");

        body.putObject("result")
                .put("acknowledged", true);

        body.putNull("errorCode");

        body.putNull("errorMessage");

        return body;
    }

    private ObjectNode failedBody() {

        ObjectNode body =
                successfulBody();

        body.put("status", "FAILED");

        body.putNull("result");

        body.put(
                "errorCode",
                "EXECUTION_FAILED"
        );

        body.put(
                "errorMessage",
                "Command execution failed"
        );

        return body;
    }

    private byte[] bytes(String value) {

        return value.getBytes(
                StandardCharsets.UTF_8
        );
    }

    private CommandResultRequest read(
            String json
    ) {

        byte[] body = bytes(json);

        return reader.read(
                new ByteArrayInputStream(body),
                body.length
        );
    }

    private CommandResultRequest read(
            ObjectNode body
    ) {

        return read(body.toString());
    }

    private void assertInvalid(
            String json
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> read(json)
                );

        assertEquals(
                INVALID_REQUEST_MESSAGE,
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }

    private void assertInvalid(
            ObjectNode body
    ) {

        assertInvalid(body.toString());
    }

    private void assertInvalidBytes(
            byte[] body
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> reader.read(
                                new ByteArrayInputStream(body),
                                body.length
                        )
                );

        assertEquals(
                INVALID_REQUEST_MESSAGE,
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }

    private String replaceField(
            ObjectNode body,
            String field,
            String rawJsonValue
    ) {

        String original =
                "\"" + field + "\":"
                        + body.get(field).toString();

        String replacement =
                "\"" + field + "\":"
                        + rawJsonValue;

        return body.toString()
                .replace(original, replacement);
    }

    private byte[] paddedBody(
            int targetSize
    ) {

        byte[] original =
                bytes(successfulBody().toString());

        assertTrue(targetSize >= original.length);

        byte[] padded =
                Arrays.copyOf(
                        original,
                        targetSize
                );

        Arrays.fill(
                padded,
                original.length,
                padded.length,
                (byte) ' '
        );

        return padded;
    }

    // ========================================================
    // D. Valid request parsing — 8 tests
    // ========================================================

    @Test
    void shouldReadSuccessfulResult() {

        CommandResultRequest request =
                read(successfulBody());

        assertAll(
                () -> assertEquals(
                        ATTEMPT_ID,
                        request.attemptId()
                ),

                () -> assertEquals(
                        1L,
                        request.registrationEpoch()
                ),

                () -> assertEquals(
                        VALID_TOKEN,
                        request.leaseToken()
                ),

                () -> assertEquals(
                        CommandAttemptStatus.SUCCEEDED,
                        request.status()
                ),

                () -> assertTrue(
                        request.result()
                                .get("acknowledged")
                                .booleanValue()
                ),

                () -> assertNull(request.errorCode()),

                () -> assertNull(request.errorMessage())
        );
    }

    @Test
    void shouldReadFailedResult() {

        CommandResultRequest request =
                read(failedBody());

        assertAll(
                () -> assertTrue(request.isFailed()),

                () -> assertNull(request.result()),

                () -> assertEquals(
                        "EXECUTION_FAILED",
                        request.errorCode()
                ),

                () -> assertEquals(
                        "Command execution failed",
                        request.errorMessage()
                )
        );
    }

    @Test
    void shouldAcceptNullOptionalErrorMessage() {

        ObjectNode body = failedBody();

        body.putNull("errorMessage");

        assertNull(read(body).errorMessage());
    }

    @Test
    void shouldAcceptStructuralFailedResultObject() {

        ObjectNode body = failedBody();

        body.putObject("result")
                .put("detail", "Execution failed");

        assertNotNull(read(body).result());
    }

    @Test
    void shouldAcceptMaximumRegistrationEpoch() {

        ObjectNode body = successfulBody();

        body.put(
                "registrationEpoch",
                Long.MAX_VALUE
        );

        assertEquals(
                Long.MAX_VALUE,
                read(body).registrationEpoch()
        );
    }

    @Test
    void shouldAcceptWhitespaceAroundJson() {

        String json =
                " \r\n\t"
                        + successfulBody()
                        + "\r\n ";

        assertTrue(read(json).isSucceeded());
    }

    @Test
    void shouldAcceptDifferentFieldOrdering() {

        ObjectNode original = successfulBody();

        ObjectNode reversed =
                mapper.createObjectNode();

        reversed.set(
                "errorMessage",
                original.get("errorMessage")
        );

        reversed.set(
                "errorCode",
                original.get("errorCode")
        );

        reversed.set(
                "result",
                original.get("result")
        );

        reversed.set(
                "status",
                original.get("status")
        );

        reversed.set(
                "leaseToken",
                original.get("leaseToken")
        );

        reversed.set(
                "registrationEpoch",
                original.get("registrationEpoch")
        );

        reversed.set(
                "attemptId",
                original.get("attemptId")
        );

        assertEquals(
                ATTEMPT_ID,
                read(reversed).attemptId()
        );
    }

    @Test
    void shouldPreserveUnicodeErrorMessage() {

        ObjectNode body = failedBody();

        String message =
                "Execution failed — 操作失败";

        body.put("errorMessage", message);

        assertEquals(
                message,
                read(body).errorMessage()
        );
    }

    // ========================================================
    // E. Content-Length validation — 8 tests
    // ========================================================

    @Test
    void shouldAcceptExactDeclaredLength() {

        byte[] body =
                bytes(successfulBody().toString());

        assertTrue(
                reader.read(
                        new ByteArrayInputStream(body),
                        body.length
                ).isSucceeded()
        );
    }

    @Test
    void shouldAcceptUnknownDeclaredLength() {

        byte[] body =
                bytes(successfulBody().toString());

        assertTrue(
                reader.read(
                        new ByteArrayInputStream(body),
                        -1
                ).isSucceeded()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {-2, -100, Long.MIN_VALUE})
    void shouldRejectInvalidNegativeContentLength(
            long contentLength
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> reader.read(
                        new ByteArrayInputStream(
                                bytes(successfulBody().toString())
                        ),
                        contentLength
                )
        );
    }

    @Test
    void shouldRejectDeclaredLengthSmallerThanActual() {

        byte[] body =
                bytes(successfulBody().toString());

        assertThrows(
                IllegalArgumentException.class,

                () -> reader.read(
                        new ByteArrayInputStream(body),
                        body.length - 1L
                )
        );
    }

    @Test
    void shouldRejectDeclaredLengthLargerThanActual() {

        byte[] body =
                bytes(successfulBody().toString());

        assertThrows(
                IllegalArgumentException.class,

                () -> reader.read(
                        new ByteArrayInputStream(body),
                        body.length + 1L
                )
        );
    }

    @Test
    void shouldRejectZeroDeclaredLengthWithActualBody() {

        assertThrows(
                IllegalArgumentException.class,

                () -> reader.read(
                        new ByteArrayInputStream(
                                bytes(successfulBody().toString())
                        ),
                        0
                )
        );
    }

    // ========================================================
    // F. Request size boundaries — 7 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {32767, 32768})
    void shouldAcceptBodyWithinSizeLimit(
            int size
    ) {

        byte[] body = paddedBody(size);

        assertTrue(
                reader.read(
                        new ByteArrayInputStream(body),
                        body.length
                ).isSucceeded()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {32769, 65536})
    void shouldRejectOversizedDeclaredBody(
            int size
    ) {

        assertThrows(
                CommandResultRequestReader
                        .RequestTooLargeException.class,

                () -> reader.read(
                        new ByteArrayInputStream(
                                paddedBody(size)
                        ),
                        size
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {32769, 65536})
    void shouldRejectOversizedStreamingBody(
            int size
    ) {

        assertThrows(
                CommandResultRequestReader
                        .RequestTooLargeException.class,

                () -> reader.read(
                        new ByteArrayInputStream(
                                paddedBody(size)
                        ),
                        -1
                )
        );
    }

    @Test
    void shouldRejectMaximumLongDeclaredLength() {

        assertThrows(
                CommandResultRequestReader
                        .RequestTooLargeException.class,

                () -> reader.read(
                        InputStream.nullInputStream(),
                        Long.MAX_VALUE
                )
        );
    }

    // ========================================================
    // G. Invalid JSON structure — 12 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "null",
            "[]",
            "true",
            "false",
            "123",
            "\"text\"",
            "{",
            "}",
            "{}",
            "{\"attemptId\":}"
    })
    void shouldRejectInvalidJsonStructure(
            String json
    ) {

        assertInvalid(json);
    }

    // ========================================================
    // H. Duplicate JSON fields — 8 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "attemptId",
            "registrationEpoch",
            "leaseToken",
            "status",
            "result",
            "errorCode",
            "errorMessage"
    })
    void shouldRejectDuplicateTopLevelField(
            String field
    ) {

        ObjectNode body = successfulBody();

        String original = body.toString();

        String duplicate =
                original.substring(
                        0,
                        original.length() - 1
                )

                + ",\""
                + field
                + "\":"
                + body.get(field)
                + "}";

        assertInvalid(duplicate);
    }

    @Test
    void shouldRejectDuplicateNestedResultField() {

        String json = replaceField(
                successfulBody(),
                "result",
                "{\"acknowledged\":true,"
                        + "\"acknowledged\":false}"
        );

        assertInvalid(json);
    }

    // ========================================================
    // I. Missing required fields — 7 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "attemptId",
            "registrationEpoch",
            "leaseToken",
            "status",
            "result",
            "errorCode",
            "errorMessage"
    })
    void shouldRejectMissingRequiredField(
            String field
    ) {

        ObjectNode body = successfulBody();

        body.remove(field);

        assertInvalid(body);
    }

    // ========================================================
    // J. Unexpected fields — 3 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "commandId",
            "finishedAt"
    })
    void shouldRejectUnexpectedField(
            String field
    ) {

        ObjectNode body = successfulBody();

        body.put(field, "unexpected");

        assertInvalid(body);
    }

    // ========================================================
    // K. Attempt UUID validation — 8 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "123",
            "true",
            "\"\"",
            "\"invalid-uuid\"",
            "\"1-1-1-1-1\"",
            "\"550E8400-E29B-41D4-A716-446655440002\"",
            "\" 550e8400-e29b-41d4-a716-446655440002\""
    })
    void shouldRejectInvalidAttemptId(
            String rawValue
    ) {

        assertInvalid(
                replaceField(
                        successfulBody(),
                        "attemptId",
                        rawValue
                )
        );
    }

    // ========================================================
    // L. Registration epoch validation — 12 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "0",
            "-1",
            "-9223372036854775808",
            "9223372036854775808",
            "1.0",
            "1.5",
            "1e0",
            "\"1\"",
            "true",
            "[]",
            "{}"
    })
    void shouldRejectInvalidRegistrationEpoch(
            String rawValue
    ) {

        assertInvalid(
                replaceField(
                        successfulBody(),
                        "registrationEpoch",
                        rawValue
                )
        );
    }

    // ========================================================
    // M. Lease token validation — 10 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "123",
            "true",
            "\"\"",
            "\" \"",
            "\"invalid-token\""
    })
    void shouldRejectInvalidLeaseTokenTypeOrValue(
            String rawValue
    ) {

        assertInvalid(
                replaceField(
                        successfulBody(),
                        "leaseToken",
                        rawValue
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {42, 44})
    void shouldRejectIncorrectTokenLength(
            int length
    ) {

        ObjectNode body = successfulBody();

        body.put(
                "leaseToken",
                "A".repeat(length)
        );

        assertInvalid(body);
    }

    @Test
    void shouldRejectNonCanonicalToken() {

        ObjectNode body = successfulBody();

        body.put(
                "leaseToken",
                "A".repeat(42) + "B"
        );

        assertInvalid(body);
    }

    @Test
    void shouldRejectInvalidTokenAlphabet() {

        ObjectNode body = successfulBody();

        body.put(
                "leaseToken",
                "A".repeat(42) + "+"
        );

        assertInvalid(body);
    }

    // ========================================================
    // N. Execution status validation — 9 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "1",
            "true",
            "\"\"",
            "\"succeeded\"",
            "\"CLAIMED\"",
            "\"CANCELLED\"",
            "\"LEASE_EXPIRED\"",
            "\"UNKNOWN\""
    })
    void shouldRejectUnsupportedStatus(
            String rawValue
    ) {

        assertInvalid(
                replaceField(
                        successfulBody(),
                        "status",
                        rawValue
                )
        );
    }

    // ========================================================
    // O. Result object validation — 6 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "[]",
            "123",
            "1.5",
            "true",
            "false",
            "\"result\""
    })
    void shouldRejectNonObjectResult(
            String rawValue
    ) {

        assertInvalid(
                replaceField(
                        successfulBody(),
                        "result",
                        rawValue
                )
        );
    }

    // ========================================================
    // P. Error code validation — 8 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "123",
            "true",
            "[]",
            "{}",
            "\"\"",
            "\" \""
    })
    void shouldRejectInvalidFailureErrorCode(
            String rawValue
    ) {

        assertInvalid(
                replaceField(
                        failedBody(),
                        "errorCode",
                        rawValue
                )
        );
    }

    @Test
    void shouldRejectOversizedErrorCode() {

        ObjectNode body = failedBody();

        body.put(
                "errorCode",
                "A".repeat(
                        CommandLimits.MAX_ERROR_CODE_LENGTH + 1
                )
        );

        assertInvalid(body);
    }

    // ========================================================
    // Q. Error message validation — 8 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "123",
            "true",
            "[]",
            "{}",
            "\"\"",
            "\" \""
    })
    void shouldRejectInvalidErrorMessage(
            String rawValue
    ) {

        assertInvalid(
                replaceField(
                        failedBody(),
                        "errorMessage",
                        rawValue
                )
        );
    }

    @Test
    void shouldRejectOversizedErrorMessage() {

        ObjectNode body = failedBody();

        body.put(
                "errorMessage",
                "A".repeat(
                        CommandLimits.MAX_ERROR_MESSAGE_LENGTH + 1
                )
        );

        assertInvalid(body);
    }

    @Test
    void shouldRejectControlCharacterInErrorMessage() {

        ObjectNode body = failedBody();

        body.put(
                "errorMessage",
                "Invalid\nmessage"
        );

        assertInvalid(body);
    }

    // ========================================================
    // R. Execution contract invariants — 6 tests
    // ========================================================

    @Test
    void shouldRejectSuccessfulResultWithoutObject() {

        ObjectNode body = successfulBody();

        body.putNull("result");

        assertInvalid(body);
    }

    @Test
    void shouldRejectSuccessfulResultWithErrorCode() {

        ObjectNode body = successfulBody();

        body.put(
                "errorCode",
                "UNEXPECTED_ERROR"
        );

        assertInvalid(body);
    }

    @Test
    void shouldRejectSuccessfulResultWithErrorMessage() {

        ObjectNode body = successfulBody();

        body.put(
                "errorMessage",
                "Unexpected error"
        );

        assertInvalid(body);
    }

    @Test
    void shouldRejectSurroundingWhitespaceInErrorCode() {

        ObjectNode body = failedBody();

        body.put(
                "errorCode",
                " EXECUTION_FAILED "
        );

        assertInvalid(body);
    }

    @Test
    void shouldRejectSurroundingWhitespaceInErrorMessage() {

        ObjectNode body = failedBody();

        body.put(
                "errorMessage",
                " Execution failed "
        );

        assertInvalid(body);
    }

    @Test
    void shouldRejectUnpairedUnicodeSurrogate() {

        assertInvalid(
                replaceField(
                        failedBody(),
                        "errorMessage",
                        "\"\\uD800\""
                )
        );
    }

    // ========================================================
    // S. UTF-8 validation — 6 tests
    // ========================================================

    @Test
    void shouldRejectUtf8ByteOrderMark() {

        byte[] body =
                bytes(
                        "\uFEFF"
                                + successfulBody()
                );

        assertInvalidBytes(body);
    }

    @Test
    void shouldRejectUtf16LittleEndianRequest() {

        byte[] body =
                successfulBody()
                        .toString()
                        .getBytes(
                                StandardCharsets.UTF_16LE
                        );

        assertInvalidBytes(body);
    }

    @Test
    void shouldRejectUtf16BigEndianRequest() {

        byte[] body =
                successfulBody()
                        .toString()
                        .getBytes(
                                StandardCharsets.UTF_16BE
                        );

        assertInvalidBytes(body);
    }

    @Test
    void shouldRejectMalformedUtf8Sequence() {

        assertInvalidBytes(
                new byte[]{
                        (byte) 0xC3,
                        (byte) 0x28
                }
        );
    }

    @Test
    void shouldRejectTruncatedUtf8Sequence() {

        assertInvalidBytes(
                new byte[]{
                        (byte) 0xE2,
                        (byte) 0x82
                }
        );
    }

    @Test
    void shouldRejectOverlongUtf8Encoding() {

        assertInvalidBytes(
                new byte[]{
                        (byte) 0xC0,
                        (byte) 0xAF
                }
        );
    }

    // ========================================================
    // T. Stream handling and sanitization — 5 tests
    // ========================================================

    @Test
    void shouldRejectNullInputStream() {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> reader.read(null, -1)
                );

        assertEquals(
                INVALID_REQUEST_MESSAGE,
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectTrailingJsonTokens() {

        assertInvalid(
                successfulBody() + " {}"
        );
    }

    @Test
    void shouldSanitizeInputStreamFailure() {

        String sensitiveMessage =
                "PRIVATE_STREAM_DIAGNOSTIC";

        InputStream brokenStream =
                new InputStream() {

                    @Override
                    public int read()
                            throws IOException {

                        throw new IOException(
                                sensitiveMessage
                        );
                    }
                };

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,

                        () -> reader.read(
                                brokenStream,
                                -1
                        )
                );

        assertEquals(
                INVALID_REQUEST_MESSAGE,
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertFalse(
                exception.toString()
                        .contains(sensitiveMessage)
        );
    }

    @Test
    void shouldRejectOversizedLengthWithoutReadingStream() {

        InputStream unreadableStream =
                new InputStream() {

                    @Override
                    public int read() {

                        fail(
                                "Oversized declared request "
                                        + "must not be read"
                        );

                        return -1;
                    }
                };

        assertThrows(
                CommandResultRequestReader
                        .RequestTooLargeException.class,

                () -> reader.read(
                        unreadableStream,
                        MAX_BYTES + 1L
                )
        );
    }

    @Test
    void shouldLimitActualStreamConsumption() {

        ByteArrayInputStream inputStream =
                new ByteArrayInputStream(
                        paddedBody(MAX_BYTES * 2)
                );

        int originalSize =
                inputStream.available();

        assertThrows(
                CommandResultRequestReader
                        .RequestTooLargeException.class,

                () -> reader.read(
                        inputStream,
                        -1
                )
        );

        int consumed =
                originalSize
                        - inputStream.available();

        assertEquals(
                MAX_BYTES + 1,
                consumed
        );
    }

    // ========================================================
    // U. Shared ObjectMapper isolation — 2 tests
    // ========================================================

    @Test
    void shouldNotModifySharedDuplicateDetection() {

        ObjectMapper shared =
                new ObjectMapper();

        shared.disable(
                JsonParser.Feature
                        .STRICT_DUPLICATE_DETECTION
        );

        new CommandResultRequestReader(shared);

        assertFalse(
                shared.isEnabled(
                        JsonParser.Feature
                                .STRICT_DUPLICATE_DETECTION
                )
        );
    }

    @Test
    void shouldNotModifySharedTrailingTokenConfiguration()
            throws Exception {

        ObjectMapper shared =
                new ObjectMapper();

        shared.disable(
                DeserializationFeature
                        .FAIL_ON_TRAILING_TOKENS
        );

        new CommandResultRequestReader(shared);

        assertFalse(
                shared.isEnabled(
                        DeserializationFeature
                                .FAIL_ON_TRAILING_TOKENS
                )
        );

        JsonNode parsed =
                shared.readTree("{} {}");

        assertTrue(parsed.isObject());
    }
}