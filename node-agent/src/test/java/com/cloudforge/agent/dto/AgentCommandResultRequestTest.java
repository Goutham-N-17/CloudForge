package com.cloudforge.agent.dto;

import com.cloudforge.agent.command.execution.CommandExecutionOutcome;
import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class AgentCommandResultRequestTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            AgentJson.createMapper();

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

    private static final long EPOCH = 1L;

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String ERROR_CODE =
            "EXECUTION_FAILED";

    private static final String ERROR_MESSAGE =
            "Command execution failed";

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-12T05:00:00Z");

    private static final int MAX_RESULT_BYTES =
            CommandLimits.MAX_RESULT_BYTES;

    private static ObjectNode validResult() {

        return MAPPER.createObjectNode()
                .put("acknowledged", true);
    }

    private static AgentCommandAssignment assignment() {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                EPOCH,
                CommandType.NO_OP,
                CommandLimits.PAYLOAD_VERSION_1,
                MAPPER.createObjectNode(),
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                CLAIMED_AT.plusSeconds(30),
                CLAIMED_AT.plusSeconds(300)
        );
    }

    private static AgentCommandResultRequest request(
            UUID attemptId,
            long epoch,
            String token,
            CommandAttemptStatus status,
            JsonNode result,
            String code,
            String message
    ) {

        return new AgentCommandResultRequest(
                attemptId,
                epoch,
                token,
                status,
                result,
                code,
                message
        );
    }

    private static AgentCommandResultRequest succeeded(
            JsonNode result
    ) {

        return request(
                ATTEMPT_ID,
                EPOCH,
                LEASE_TOKEN,
                CommandAttemptStatus.SUCCEEDED,
                result,
                null,
                null
        );
    }

    private static AgentCommandResultRequest failed(
            String code,
            String message,
            JsonNode result
    ) {

        return request(
                ATTEMPT_ID,
                EPOCH,
                LEASE_TOKEN,
                CommandAttemptStatus.FAILED,
                result,
                code,
                message
        );
    }

    private static int serializedSize(JsonNode result)
            throws Exception {

        return MAPPER.writer()
                .without(SerializationFeature.INDENT_OUTPUT)
                .writeValueAsBytes(result)
                .length;
    }

    private static ObjectNode resultWithExactSize(
            int targetSize
    ) throws Exception {

        ObjectNode result =
                MAPPER.createObjectNode()
                        .put("data", "");

        int overhead = serializedSize(result);

        result.put(
                "data",
                "A".repeat(targetSize - overhead)
        );

        assertEquals(
                targetSize,
                serializedSize(result)
        );

        return result;
    }

    // ========================================================
    // B. Valid request construction — 5 tests
    // ========================================================

    @Test
    void shouldConstructSuccessfulRequest() {

        AgentCommandResultRequest request =
                succeeded(validResult());

        assertAll(
                () -> assertEquals(
                        ATTEMPT_ID, request.attemptId()
                ),
                () -> assertEquals(
                        EPOCH, request.registrationEpoch()
                ),
                () -> assertEquals(
                        LEASE_TOKEN, request.leaseToken()
                ),
                () -> assertEquals(
                        CommandAttemptStatus.SUCCEEDED,
                        request.status()
                ),
                () -> assertEquals(
                        validResult(), request.result()
                ),
                () -> assertNull(request.errorCode()),
                () -> assertNull(request.errorMessage())
        );
    }

    @Test
    void shouldConstructFailedRequest() {

        AgentCommandResultRequest request =
                failed(ERROR_CODE, ERROR_MESSAGE, null);

        assertAll(
                () -> assertEquals(
                        CommandAttemptStatus.FAILED,
                        request.status()
                ),
                () -> assertEquals(
                        ERROR_CODE, request.errorCode()
                ),
                () -> assertEquals(
                        ERROR_MESSAGE, request.errorMessage()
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
    void shouldAcceptGenericFailureResultObject() {

        assertEquals(
                validResult(),
                failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        validResult()
                ).result()
        );
    }

    @Test
    void shouldAcceptEmptyGenericSuccessResult() {

        assertDoesNotThrow(
                () -> succeeded(
                        MAPPER.createObjectNode()
                )
        );
    }

    // ========================================================
    // C. Attempt identity and epoch — 8 tests
    // ========================================================

    @Test
    void shouldRejectNullAttemptId() {

        assertThrows(
                NullPointerException.class,
                () -> request(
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
                () -> request(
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
    @ValueSource(longs = {1L, Long.MAX_VALUE})
    void shouldAcceptPositiveEpoch(long epoch) {

        assertEquals(
                epoch,
                request(
                        ATTEMPT_ID,
                        epoch,
                        LEASE_TOKEN,
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        null,
                        null
                ).registrationEpoch()
        );
    }

    // ========================================================
    // D. Lease token validation — 20 tests
    // ========================================================

    static Stream<String> invalidTokens() {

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
                "A".repeat(42) + "B",
                "A".repeat(42) + "C",
                "A".repeat(42) + "D"
        );
    }

    @ParameterizedTest
    @MethodSource("invalidTokens")
    void shouldRejectInvalidLeaseToken(String token) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> request(
                                ATTEMPT_ID,
                                EPOCH,
                                token,
                                CommandAttemptStatus.SUCCEEDED,
                                validResult(),
                                null,
                                null
                        )
                );

        assertEquals(
                "Invalid CloudForge secret format",
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }

    static Stream<String> validTokens() {

        return Stream.of(
                "A".repeat(43),
                LEASE_TOKEN,
                "_".repeat(42) + "8",
                "-".repeat(42) + "Q"
        );
    }

    @ParameterizedTest
    @MethodSource("validTokens")
    void shouldAcceptCanonicalLeaseToken(String token) {

        assertEquals(
                token,
                request(
                        ATTEMPT_ID,
                        EPOCH,
                        token,
                        CommandAttemptStatus.SUCCEEDED,
                        validResult(),
                        null,
                        null
                ).leaseToken()
        );
    }

    // ========================================================
    // E. Status and result validation — 16 tests
    // ========================================================

    @Test
    void shouldRejectNullStatus() {

        assertThrows(
                NullPointerException.class,
                () -> request(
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
                () -> request(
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
    void shouldRejectMissingSuccessResult() {

        assertThrows(
                IllegalArgumentException.class,
                () -> succeeded(null)
        );
    }

    static Stream<JsonNode> invalidResults() {

        return Stream.of(
                MAPPER.nullNode(),
                MAPPER.createArrayNode(),
                MAPPER.getNodeFactory().textNode("data"),
                MAPPER.getNodeFactory().numberNode(1)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidResults")
    void shouldRejectNonObjectSuccessResult(
            JsonNode result
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> succeeded(result)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidResults")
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
    void shouldRejectErrorCodeOnSuccess() {

        assertThrows(
                IllegalArgumentException.class,
                () -> request(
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
                () -> request(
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
    void shouldRejectFailureWithoutErrorCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> failed(null, null, null)
        );
    }

    // ========================================================
    // F. Error text validation — 20 tests
    // ========================================================

    static Stream<String> invalidErrorCodes() {

        return Stream.of(
                null,
                "",
                " ",
                " FAILED",
                "FAILED ",
                "FAIL\nED",
                "FAIL" + (char) 0 + "ED",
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
                () -> failed(code, null, null)
        );
    }

    static Stream<String> invalidErrorMessages() {

        return Stream.of(
                "",
                " ",
                " Failed",
                "Failed ",
                "Fail\ned",
                "Fail" + (char) 0 + "ed",
                "A".repeat(
                        CommandLimits.MAX_ERROR_MESSAGE_LENGTH + 1
                ),
                String.valueOf((char) 0xDC00),
                String.valueOf((char) 0xD800)
        );
    }

    @ParameterizedTest
    @MethodSource("invalidErrorMessages")
    void shouldRejectInvalidErrorMessage(String message) {

        assertThrows(
                IllegalArgumentException.class,
                () -> failed(
                        ERROR_CODE,
                        message,
                        null
                )
        );
    }

    @Test
    void shouldAcceptMaximumErrorTextLengths() {

        String code = "A".repeat(
                CommandLimits.MAX_ERROR_CODE_LENGTH
        );

        String message = "B".repeat(
                CommandLimits.MAX_ERROR_MESSAGE_LENGTH
        );

        AgentCommandResultRequest request =
                failed(code, message, null);

        assertAll(
                () -> assertEquals(
                        code, request.errorCode()
                ),
                () -> assertEquals(
                        message, request.errorMessage()
                )
        );
    }

    @Test
    void shouldAcceptValidSupplementaryUnicode() {

        String unicode =
                new String(Character.toChars(0x1F600));

        AgentCommandResultRequest request =
                failed(unicode, unicode, null);

        assertAll(
                () -> assertEquals(
                        unicode, request.errorCode()
                ),
                () -> assertEquals(
                        unicode, request.errorMessage()
                )
        );
    }

    // ========================================================
    // G. Serialized result size boundaries — 8 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            16383,
            16384
    })
    void shouldAcceptSuccessResultWithinSizeLimit(
            int size
    ) throws Exception {

        ObjectNode result = resultWithExactSize(size);

        assertEquals(
                result,
                succeeded(result).result()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            32768
    })
    void shouldRejectOversizedSuccessResult(
            int size
    ) throws Exception {

        ObjectNode result = resultWithExactSize(size);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> succeeded(result)
                );

        assertEquals(
                "Execution result exceeds maximum size",
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16383,
            16384
    })
    void shouldAcceptGenericFailureResultWithinLimit(
            int size
    ) throws Exception {

        ObjectNode result = resultWithExactSize(size);

        assertEquals(
                result,
                failed(ERROR_CODE, null, result).result()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            32768
    })
    void shouldRejectOversizedFailureResult(
            int size
    ) throws Exception {

        ObjectNode result = resultWithExactSize(size);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> failed(
                                ERROR_CODE,
                                null,
                                result
                        )
                );

        assertEquals(
                "Execution result exceeds maximum size",
                exception.getMessage()
        );
    }

    // ========================================================
    // H. UTF-8 and escaping — 4 tests
    // ========================================================

    static Stream<String> expandedValues() {

        return Stream.of(
                "\u00E9".repeat(9000),
                "\u4E2D".repeat(6000),
                new String(
                        Character.toChars(0x1F600)
                ).repeat(5000),
                "\"".repeat(9000)
        );
    }

    @ParameterizedTest
    @MethodSource("expandedValues")
    void shouldMeasureActualSerializedBytes(
            String value
    ) throws Exception {

        ObjectNode result =
                MAPPER.createObjectNode()
                        .put("data", value);

        assertTrue(
                value.length() < MAX_RESULT_BYTES
        );

        assertTrue(
                serializedSize(result) > MAX_RESULT_BYTES
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> succeeded(result)
                );

        assertEquals(
                "Execution result exceeds maximum size",
                exception.getMessage()
        );
    }

    // ========================================================
    // I. Static factory method — 7 tests
    // ========================================================

    @Test
    void shouldConstructSuccessfulRequestFromOutcome() {

        AgentCommandAssignment assignment = assignment();

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        validResult()
                );

        AgentCommandResultRequest request =
                AgentCommandResultRequest.from(
                        assignment,
                        outcome
                );

        assertAll(
                () -> assertEquals(
                        assignment.attemptId(),
                        request.attemptId()
                ),
                () -> assertEquals(
                        assignment.registrationEpoch(),
                        request.registrationEpoch()
                ),
                () -> assertEquals(
                        assignment.leaseToken(),
                        request.leaseToken()
                ),
                () -> assertEquals(
                        outcome.status(),
                        request.status()
                ),
                () -> assertEquals(
                        outcome.result(),
                        request.result()
                ),
                () -> assertNull(request.errorCode()),
                () -> assertNull(request.errorMessage())
        );
    }

    @Test
    void shouldConstructFailedRequestFromOutcome() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE
                );

        AgentCommandResultRequest request =
                AgentCommandResultRequest.from(
                        assignment(),
                        outcome
                );

        assertAll(
                () -> assertTrue(request.isFailed()),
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
    void shouldPreserveOptionalFailureResult() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        validResult()
                );

        AgentCommandResultRequest request =
                AgentCommandResultRequest.from(
                        assignment(),
                        outcome
                );

        assertEquals(
                outcome.result(),
                request.result()
        );
    }

    @Test
    void shouldRejectNullAssignment() {

        assertThrows(
                NullPointerException.class,
                () -> AgentCommandResultRequest.from(
                        null,
                        CommandExecutionOutcome.succeeded(
                                validResult()
                        )
                )
        );
    }

    @Test
    void shouldRejectNullOutcome() {

        assertThrows(
                NullPointerException.class,
                () -> AgentCommandResultRequest.from(
                        assignment(),
                        null
                )
        );
    }

    @Test
    void shouldEnforceResultSizeWhenUsingFactory()
            throws Exception {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        resultWithExactSize(
                                MAX_RESULT_BYTES + 1
                        )
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> AgentCommandResultRequest.from(
                        assignment(),
                        outcome
                )
        );
    }

    @Test
    void shouldMatchEquivalentDirectConstruction() {

        AgentCommandResultRequest fromFactory =
                AgentCommandResultRequest.from(
                        assignment(),
                        CommandExecutionOutcome.succeeded(
                                validResult()
                        )
                );

        assertEquals(
                succeeded(validResult()),
                fromFactory
        );
    }

    // ========================================================
    // J. Defensive copying — 4 tests
    // ========================================================

    @Test
    void shouldDefensivelyCopyConstructorResult() {

        ObjectNode original = validResult();

        AgentCommandResultRequest request =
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

        AgentCommandResultRequest request =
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
    void shouldDefensivelyCopyNestedResultObjects() {

        ObjectNode original =
                MAPPER.createObjectNode();

        ObjectNode nested =
                original.putObject("details");

        nested.put("value", "original");

        AgentCommandResultRequest request =
                succeeded(original);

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
    void shouldRemainIndependentOfOutcomeAccessor() {

        CommandExecutionOutcome outcome =
                CommandExecutionOutcome.succeeded(
                        validResult()
                );

        AgentCommandResultRequest request =
                AgentCommandResultRequest.from(
                        assignment(),
                        outcome
                );

        ObjectNode returned =
                (ObjectNode) outcome.result();

        returned.put("acknowledged", false);

        assertAll(
                () -> assertEquals(
                        validResult(), outcome.result()
                ),
                () -> assertEquals(
                        validResult(), request.result()
                ),
                () -> assertNotSame(
                        outcome.result(), request.result()
                )
        );
    }

    // ========================================================
    // K. Diagnostic redaction — 3 tests
    // ========================================================

    @Test
    void shouldRedactSuccessfulRequestSecrets() {

        String diagnostic =
                succeeded(
                        MAPPER.createObjectNode()
                                .put(
                                        "secret",
                                        "PRIVATE_RESULT_MARKER"
                                )
                ).toString();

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
                        diagnostic.contains(
                                "PRIVATE_ERROR_CODE"
                        )
                ),
                () -> assertFalse(
                        diagnostic.contains(
                                "PRIVATE_ERROR_MESSAGE"
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "errorCode=[REDACTED]"
                        )
                ),
                () -> assertTrue(
                        diagnostic.contains(
                                "errorMessage=[REDACTED]"
                        )
                )
        );
    }

    @Test
    void shouldRetainNonSensitiveMetadata() {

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
    // L. Record equality and helpers — 3 tests
    // ========================================================

    @Test
    void shouldExposeSuccessfulStatusHelpers() {

        AgentCommandResultRequest request =
                succeeded(validResult());

        assertAll(
                () -> assertTrue(request.isSucceeded()),
                () -> assertFalse(request.isFailed())
        );
    }

    @Test
    void shouldExposeFailedStatusHelpers() {

        AgentCommandResultRequest request =
                failed(ERROR_CODE, null, null);

        assertAll(
                () -> assertFalse(request.isSucceeded()),
                () -> assertTrue(request.isFailed())
        );
    }

    @Test
    void shouldPreserveRecordEqualityAndHashCode() {

        AgentCommandResultRequest first =
                succeeded(validResult());

        AgentCommandResultRequest second =
                succeeded(validResult());

        assertAll(
                () -> assertEquals(first, second),
                () -> assertEquals(
                        first.hashCode(),
                        second.hashCode()
                ),
                () -> assertNotEquals(
                        first,
                        failed(ERROR_CODE, null, null)
                )
        );
    }
}