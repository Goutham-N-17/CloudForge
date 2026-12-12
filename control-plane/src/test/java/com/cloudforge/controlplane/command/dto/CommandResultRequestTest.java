package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class CommandResultRequestTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final long EPOCH = 1L;

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String ERROR_CODE =
            "EXECUTION_FAILED";

    private static final String ERROR_MESSAGE =
            "Command execution failed";

    private static ObjectNode validResult() {

        return MAPPER.createObjectNode()
                .put("acknowledged", true);
    }

    private static CommandResultRequest succeeded(
            JsonNode result
    ) {

        return new CommandResultRequest(
                ATTEMPT_ID,
                EPOCH,
                LEASE_TOKEN,
                CommandAttemptStatus.SUCCEEDED,
                result,
                null,
                null
        );
    }

    private static CommandResultRequest failed(
            String errorCode,
            String errorMessage,
            JsonNode result
    ) {

        return new CommandResultRequest(
                ATTEMPT_ID,
                EPOCH,
                LEASE_TOKEN,
                CommandAttemptStatus.FAILED,
                result,
                errorCode,
                errorMessage
        );
    }

    // ========================================================
    // B. Valid request construction — 6 tests
    // ========================================================

    @Test
    void shouldConstructSuccessfulRequest() {

        CommandResultRequest request =
                succeeded(validResult());

        assertAll(
                () -> assertEquals(
                        ATTEMPT_ID,
                        request.attemptId()
                ),
                () -> assertEquals(
                        EPOCH,
                        request.registrationEpoch()
                ),
                () -> assertEquals(
                        LEASE_TOKEN,
                        request.leaseToken()
                ),
                () -> assertEquals(
                        CommandAttemptStatus.SUCCEEDED,
                        request.status()
                ),
                () -> assertEquals(
                        validResult(),
                        request.result()
                ),
                () -> assertNull(request.errorCode()),
                () -> assertNull(request.errorMessage())
        );
    }

    @Test
    void shouldConstructFailedRequest() {

        CommandResultRequest request =
                failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        null
                );

        assertAll(
                () -> assertEquals(
                        CommandAttemptStatus.FAILED,
                        request.status()
                ),
                () -> assertEquals(
                        ERROR_CODE,
                        request.errorCode()
                ),
                () -> assertEquals(
                        ERROR_MESSAGE,
                        request.errorMessage()
                ),
                () -> assertNull(request.result())
        );
    }

    @Test
    void shouldAcceptFailureWithoutErrorMessage() {

        assertDoesNotThrow(
                () -> failed(ERROR_CODE, null, null)
        );
    }

    @Test
    void shouldAcceptGenericFailureWithResultObject() {

        CommandResultRequest request =
                failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        validResult()
                );

        assertEquals(
                validResult(),
                request.result()
        );
    }

    @Test
    void shouldAcceptEmptySuccessResultObject() {

        assertDoesNotThrow(
                () -> succeeded(
                        MAPPER.createObjectNode()
                )
        );
    }

    @Test
    void shouldAcceptNestedGenericResultObject() {

        ObjectNode result =
                MAPPER.createObjectNode();

        result.putObject("details")
                .put("completed", true);

        result.putArray("items")
                .add("first")
                .add("second");

        assertEquals(
                result,
                succeeded(result).result()
        );
    }

    // ========================================================
    // C. Attempt identity and epoch — 8 tests
    // ========================================================

    @Test
    void shouldRejectNullAttemptId() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandResultRequest(
                        null,
                        EPOCH,
                        LEASE_TOKEN,
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        null,
                        null
                )
        );
    }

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
                () -> new CommandResultRequest(
                        ATTEMPT_ID,
                        epoch,
                        LEASE_TOKEN,
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        null,
                        null
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            Long.MAX_VALUE
    })
    void shouldAcceptPositiveEpoch(long epoch) {

        CommandResultRequest request =
                new CommandResultRequest(
                        ATTEMPT_ID,
                        epoch,
                        LEASE_TOKEN,
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        null,
                        null
                );

        assertEquals(
                epoch,
                request.registrationEpoch()
        );
    }

    // ========================================================
    // D. Lease token validation — 22 tests
    // ========================================================

    static Stream<String> invalidLeaseTokens() {

        return Stream.of(
                null,
                "",
                " ",
                "\t",
                "invalid",
                "A".repeat(42),
                "A".repeat(44),
                "A".repeat(43) + "=",
                " " + LEASE_TOKEN,
                LEASE_TOKEN + " ",
                LEASE_TOKEN + "\n",
                "+" + "A".repeat(42),
                "/" + "A".repeat(42),
                "*" + "A".repeat(42),
                "é" + "A".repeat(42),
                "A".repeat(42) + "B",
                "A".repeat(42) + "C",
                "A".repeat(42) + "D"
        );
    }

    @ParameterizedTest
    @MethodSource("invalidLeaseTokens")
    void shouldRejectInvalidLeaseToken(String token) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new CommandResultRequest(
                                ATTEMPT_ID,
                                EPOCH,
                                token,
                                CommandAttemptStatus.SUCCEEDED,
                                validResult(),
                                null,
                                null
                        )
                );

        assertAll(
                () -> assertEquals(
                        "Invalid execution lease token format",
                        exception.getMessage()
                ),
                () -> assertNull(exception.getCause())
        );
    }

    static Stream<String> validLeaseTokens() {

        return Stream.of(
                "A".repeat(43),
                LEASE_TOKEN,
                "_".repeat(42) + "8",
                "-".repeat(42) + "Q"
        );
    }

    @ParameterizedTest
    @MethodSource("validLeaseTokens")
    void shouldAcceptCanonicalLeaseToken(String token) {

        CommandResultRequest request =
                new CommandResultRequest(
                        ATTEMPT_ID,
                        EPOCH,
                        token,
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        null,
                        null
                );

        assertEquals(
                token,
                request.leaseToken()
        );
    }

    // ========================================================
    // E. Execution status validation — 5 tests
    // ========================================================

    @Test
    void shouldRejectNullStatus() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandResultRequest(
                        ATTEMPT_ID,
                        EPOCH,
                        LEASE_TOKEN,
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
    void shouldRejectUnsupportedStatus(
            CommandAttemptStatus status
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandResultRequest(
                        ATTEMPT_ID,
                        EPOCH,
                        LEASE_TOKEN,
                        status,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldSupportBothReportableStatuses() {

        assertAll(
                () -> assertTrue(
                        succeeded(validResult()).isSucceeded()
                ),
                () -> assertTrue(
                        failed(ERROR_CODE, null, null).isFailed()
                )
        );
    }

    // ========================================================
    // F. Successful result validation — 10 tests
    // ========================================================

    @Test
    void shouldRejectMissingSuccessResult() {

        assertThrows(
                IllegalArgumentException.class,
                () -> succeeded(null)
        );
    }

    static Stream<JsonNode> invalidResultNodes() {

        return Stream.of(
                MAPPER.nullNode(),
                MAPPER.createArrayNode(),
                MAPPER.createArrayNode().add("item"),
                MAPPER.getNodeFactory().textNode("result"),
                MAPPER.getNodeFactory().numberNode(10),
                MAPPER.getNodeFactory().booleanNode(true)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidResultNodes")
    void shouldRejectNonObjectSuccessResult(
            JsonNode result
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> succeeded(result)
        );
    }

    @Test
    void shouldRejectErrorCodeOnSuccess() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandResultRequest(
                        ATTEMPT_ID,
                        EPOCH,
                        LEASE_TOKEN,
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        ERROR_CODE,
                        null
                )
        );
    }

    @Test
    void shouldRejectErrorMessageOnSuccess() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandResultRequest(
                        ATTEMPT_ID,
                        EPOCH,
                        LEASE_TOKEN,
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        null,
                        ERROR_MESSAGE
                )
        );
    }

    @Test
    void shouldRejectBothErrorFieldsOnSuccess() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CommandResultRequest(
                        ATTEMPT_ID,
                        EPOCH,
                        LEASE_TOKEN,
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        ERROR_CODE,
                        ERROR_MESSAGE
                )
        );
    }

    // ========================================================
    // G. Failed result validation — 9 tests
    // ========================================================

    @Test
    void shouldRejectFailureWithoutErrorCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> failed(null, null, null)
        );
    }

    @Test
    void shouldRejectMessageWithoutErrorCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> failed(null, ERROR_MESSAGE, null)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidResultNodes")
    void shouldRejectNonObjectFailureResult(
            JsonNode result
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        result
                )
        );
    }

    @Test
    void shouldAcceptEmptyGenericFailureResult() {

        assertDoesNotThrow(
                () -> failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        MAPPER.createObjectNode()
                )
        );
    }

    // ========================================================
    // H. Error code validation — 16 tests
    // ========================================================

    static Stream<String> invalidErrorCodes() {

        return Stream.of(
                null,
                "",
                " ",
                "\t",
                "\n",
                " FAILED",
                "FAILED ",
                "\tFAILED",
                "FAILED\n",
                "FAIL\nED",
                "FAIL\tED",
                "FAIL\rED",
                "FAIL" + (char) 0 + "ED",
                "FAIL" + (char) 127 + "ED",
                "A".repeat(
                        CommandLimits.MAX_ERROR_CODE_LENGTH + 1
                ),
                String.valueOf((char) 0xD800)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidErrorCodes")
    void shouldRejectInvalidErrorCode(String code) {

        assertThrows(
                IllegalArgumentException.class,
                () -> failed(code, ERROR_MESSAGE, null)
        );
    }

    // ========================================================
    // I. Error message validation — 16 tests
    // ========================================================

    static Stream<String> invalidErrorMessages() {

        return Stream.of(
                "",
                " ",
                "\t",
                "\n",
                " Failed",
                "Failed ",
                "\tFailed",
                "Failed\n",
                "Fail\ned",
                "Fail\ted",
                "Fail\red",
                "Fail" + (char) 0 + "ed",
                "Fail" + (char) 127 + "ed",
                "A".repeat(
                        CommandLimits.MAX_ERROR_MESSAGE_LENGTH + 1
                ),
                String.valueOf((char) 0xD800),
                String.valueOf((char) 0xDC00)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidErrorMessages")
    void shouldRejectInvalidErrorMessage(
            String message
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> failed(
                        ERROR_CODE,
                        message,
                        null
                )
        );
    }

    // ========================================================
    // J. Unicode and length boundaries — 8 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {1, 99, 100})
    void shouldAcceptValidErrorCodeLength(int length) {

        String code = "A".repeat(length);

        assertEquals(
                code,
                failed(code, null, null).errorCode()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 1023, 1024})
    void shouldAcceptValidErrorMessageLength(
            int length
    ) {

        String message = "A".repeat(length);

        assertEquals(
                message,
                failed(ERROR_CODE, message, null)
                        .errorMessage()
        );
    }

    @Test
    void shouldAcceptValidSupplementaryUnicode() {

        String unicode =
                new String(Character.toChars(0x1F600));

        assertAll(
                () -> assertEquals(
                        unicode,
                        failed(unicode, null, null).errorCode()
                ),
                () -> assertEquals(
                        unicode,
                        failed(ERROR_CODE, unicode, null)
                                .errorMessage()
                )
        );
    }

    @Test
    void shouldMeasureSupplementaryUnicodeInUtf16Units() {

        String unicode =
                new String(Character.toChars(0x1F600));

        String validCode = unicode.repeat(50);

        String invalidCode = unicode.repeat(51);

        assertAll(
                () -> assertEquals(100, validCode.length()),
                () -> assertDoesNotThrow(
                        () -> failed(validCode, null, null)
                ),
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> failed(invalidCode, null, null)
                )
        );
    }

    // ========================================================
    // K. Defensive copying — 4 tests
    // ========================================================

    @Test
    void shouldDefensivelyCopyConstructorResult() {

        ObjectNode original = validResult();

        CommandResultRequest request =
                succeeded(original);

        original.put("acknowledged", false);

        assertTrue(
                request.result()
                        .get("acknowledged")
                        .booleanValue()
        );
    }

    @Test
    void shouldDefensivelyCopyAccessorResult() {

        CommandResultRequest request =
                succeeded(validResult());

        ObjectNode returned =
                (ObjectNode) request.result();

        returned.put("acknowledged", false);

        assertTrue(
                request.result()
                        .get("acknowledged")
                        .booleanValue()
        );
    }

    @Test
    void shouldDefensivelyCopyNestedObjects() {

        ObjectNode result =
                MAPPER.createObjectNode();

        ObjectNode nested =
                result.putObject("details");

        nested.put("value", "original");

        CommandResultRequest request =
                succeeded(result);

        nested.put("value", "modified");

        assertEquals(
                "original",
                request.result()
                        .get("details")
                        .get("value")
                        .textValue()
        );
    }

    @Test
    void shouldReturnIndependentCopies() {

        CommandResultRequest request =
                succeeded(validResult());

        JsonNode first = request.result();

        JsonNode second = request.result();

        assertAll(
                () -> assertNotSame(first, second),
                () -> assertEquals(first, second)
        );
    }

    // ========================================================
    // L. Diagnostic redaction — 3 tests
    // ========================================================

    @Test
    void shouldRedactSuccessfulRequestSecrets() {

        ObjectNode result =
                MAPPER.createObjectNode()
                        .put(
                                "secret",
                                "PRIVATE_RESULT_MARKER"
                        );

        String diagnostic =
                succeeded(result).toString();

        assertAll(
                () -> assertFalse(
                        diagnostic.contains(LEASE_TOKEN)
                ),
                () -> assertFalse(
                        diagnostic.contains(
                                "PRIVATE_RESULT_MARKER"
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "leaseToken=[REDACTED]"
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "result=[REDACTED]"
                        )
                )
        );
    }

    @Test
    void shouldRedactFailureDetails() {

        String diagnostic =
                failed(
                        "PRIVATE_ERROR_CODE",
                        "PRIVATE_ERROR_MESSAGE",
                        null
                ).toString();

        assertAll(
                () -> assertFalse(
                        diagnostic.contains(LEASE_TOKEN)
                ),
                () -> assertFalse(
                        diagnostic.contains("PRIVATE_ERROR_CODE")
                ),
                () -> assertFalse(
                        diagnostic.contains("PRIVATE_ERROR_MESSAGE")
                ),
                () -> assertTrue(
                        diagnostic.contains("errorCode=[REDACTED]")
                ),
                () -> assertTrue(
                        diagnostic.contains("errorMessage=[REDACTED]")
                )
        );
    }

    @Test
    void shouldRetainNonSensitiveDiagnosticMetadata() {

        String diagnostic =
                succeeded(validResult()).toString();

        assertAll(
                () -> assertTrue(
                        diagnostic.contains(
                                ATTEMPT_ID.toString()
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "registrationEpoch=1"
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "status=SUCCEEDED"
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "errorCode=null"
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "errorMessage=null"
                        )
                )
        );
    }

    // ========================================================
    // M. Record equality and helpers — 3 tests
    // ========================================================

    @Test
    void shouldExposeSuccessfulStatusHelpers() {

        CommandResultRequest request =
                succeeded(validResult());

        assertAll(
                () -> assertTrue(request.isSucceeded()),
                () -> assertFalse(request.isFailed())
        );
    }

    @Test
    void shouldExposeFailedStatusHelpers() {

        CommandResultRequest request =
                failed(ERROR_CODE, null, null);

        assertAll(
                () -> assertFalse(request.isSucceeded()),
                () -> assertTrue(request.isFailed())
        );
    }

    @Test
    void shouldPreserveRecordEqualityAndHashCode() {

        CommandResultRequest first =
                succeeded(validResult());

        CommandResultRequest second =
                succeeded(validResult());

        CommandResultRequest different =
                failed(ERROR_CODE, null, null);

        assertAll(
                () -> assertEquals(first, second),
                () -> assertEquals(
                        first.hashCode(),
                        second.hashCode()
                ),
                () -> assertNotEquals(first, different)
        );
    }
}