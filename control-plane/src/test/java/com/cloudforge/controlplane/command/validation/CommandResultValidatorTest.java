package com.cloudforge.controlplane.command.validation;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CommandResultValidatorTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String ERROR_CODE =
            "EXECUTION_FAILED";

    private static final String ERROR_MESSAGE =
            "Command execution failed";

    private static final int MAX_RESULT_BYTES =
            CommandLimits.MAX_RESULT_BYTES;

    private final CommandResultValidator validator =
            new CommandResultValidator(MAPPER);

    private static ObjectNode validResult() {

        return MAPPER.createObjectNode()
                .put("acknowledged", true);
    }

    private static CommandResultRequest succeeded(
            JsonNode result
    ) {

        return new CommandResultRequest(
                ATTEMPT_ID,
                1L,
                LEASE_TOKEN,
                CommandAttemptStatus.SUCCEEDED,
                result,
                null,
                null
        );
    }

    private static CommandResultRequest failed(
            String code,
            String message,
            JsonNode result
    ) {

        return new CommandResultRequest(
                ATTEMPT_ID,
                1L,
                LEASE_TOKEN,
                CommandAttemptStatus.FAILED,
                result,
                code,
                message
        );
    }

    private static int serializedSize(JsonNode node)
            throws JsonProcessingException {

        return MAPPER.writer()
                .without(SerializationFeature.INDENT_OUTPUT)
                .writeValueAsBytes(node)
                .length;
    }

    /**
     * Creates a JSON object with an exact compact
     * serialized UTF-8 byte size using ASCII padding.
     */
    private static ObjectNode resultWithExactSize(
            int targetSize
    ) throws JsonProcessingException {

        ObjectNode result =
                MAPPER.createObjectNode()
                        .put("data", "");

        int overhead = serializedSize(result);

        if (targetSize < overhead) {
            throw new IllegalArgumentException(
                    "Target size is too small"
            );
        }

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
    // B. Constructor and required arguments — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullObjectMapper() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandResultValidator(null)
        );
    }

    @Test
    void shouldRejectNullCommandType() {

        assertThrows(
                NullPointerException.class,
                () -> validator.validate(
                        null,
                        succeeded(validResult())
                )
        );
    }

    @Test
    void shouldRejectNullResultRequest() {

        assertThrows(
                NullPointerException.class,
                () -> validator.validate(
                        CommandType.NO_OP,
                        null
                )
        );
    }

    // ========================================================
    // C. Valid NO_OP success results — 3 tests
    // ========================================================

    @Test
    void shouldAcceptExactSuccessfulNoOpResult() {

        assertDoesNotThrow(
                () -> validator.validate(
                        CommandType.NO_OP,
                        succeeded(validResult())
                )
        );
    }

    @Test
    void shouldAcceptParsedSuccessfulResult()
            throws Exception {

        JsonNode result =
                MAPPER.readTree(
                        "{\"acknowledged\":true}"
                );

        assertDoesNotThrow(
                () -> validator.validate(
                        CommandType.NO_OP,
                        succeeded(result)
                )
        );
    }

    @Test
    void shouldAcceptResultParsedFromFormattedJson()
            throws Exception {

        JsonNode result = MAPPER.readTree("""
                {
                    "acknowledged": true
                }
                """);

        assertDoesNotThrow(
                () -> validator.validate(
                        CommandType.NO_OP,
                        succeeded(result)
                )
        );
    }

    // ========================================================
    // D. Missing or unexpected fields — 8 tests
    // ========================================================

    static Stream<String> invalidResultStructures() {

        return Stream.of(
                "{}",
                "{\"ack\":true}",
                "{\"Acknowledged\":true}",
                "{\"ACKNOWLEDGED\":true}",
                "{\"acknowledged \":true}",
                "{\" acknowledged\":true}",
                "{\"acknowledged\":true,\"extra\":null}",
                "{\"acknowledged\":true,\"output\":\"data\"}"
        );
    }

    @ParameterizedTest
    @MethodSource("invalidResultStructures")
    void shouldRejectInvalidNoOpResultFields(
            String json
    ) throws Exception {

        CommandResultRequest request =
                succeeded(MAPPER.readTree(json));

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                request
                        )
                );

        assertEquals(
                "NO_OP result contains invalid fields",
                exception.getMessage()
        );
    }

    // ========================================================
    // E. Invalid acknowledgement types — 9 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "\"true\"",
            "\"false\"",
            "\"\"",
            "1",
            "0",
            "1.0",
            "[]",
            "{}"
    })
    void shouldRejectNonBooleanAcknowledgement(
            String acknowledgement
    ) throws Exception {

        JsonNode result =
                MAPPER.readTree(
                        "{\"acknowledged\":"
                                + acknowledgement
                                + "}"
                );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                succeeded(result)
                        )
                );

        assertEquals(
                "NO_OP acknowledgement must be a boolean",
                exception.getMessage()
        );
    }

    // ========================================================
    // F. False acknowledgement — 1 test
    // ========================================================

    @Test
    void shouldRejectFalseAcknowledgement() {

        ObjectNode result =
                MAPPER.createObjectNode()
                        .put("acknowledged", false);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                succeeded(result)
                        )
                );

        assertEquals(
                "NO_OP acknowledgement must be true",
                exception.getMessage()
        );
    }

    // ========================================================
    // G. Valid failed execution results — 4 tests
    // ========================================================

    @Test
    void shouldAcceptFailedResultWithoutResultObject() {

        assertDoesNotThrow(
                () -> validator.validate(
                        CommandType.NO_OP,
                        failed(
                                ERROR_CODE,
                                ERROR_MESSAGE,
                                null
                        )
                )
        );
    }

    @Test
    void shouldAcceptFailureWithoutErrorMessage() {

        assertDoesNotThrow(
                () -> validator.validate(
                        CommandType.NO_OP,
                        failed(ERROR_CODE, null, null)
                )
        );
    }

    @Test
    void shouldAcceptInvalidPayloadExecutionFailure() {

        assertDoesNotThrow(
                () -> validator.validate(
                        CommandType.NO_OP,
                        failed(
                                "INVALID_PAYLOAD",
                                "Command payload rejected",
                                null
                        )
                )
        );
    }

    @Test
    void shouldAcceptValidMaximumLengthErrorFields() {

        assertDoesNotThrow(
                () -> validator.validate(
                        CommandType.NO_OP,
                        failed(
                                "A".repeat(
                                        CommandLimits
                                                .MAX_ERROR_CODE_LENGTH
                                ),
                                "B".repeat(
                                        CommandLimits
                                                .MAX_ERROR_MESSAGE_LENGTH
                                ),
                                null
                        )
                )
        );
    }

    // ========================================================
    // H. Invalid failed execution results — 8 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"acknowledged\":true}",
            "{\"acknowledged\":false}",
            "{\"output\":\"data\"}",
            "{\"error\":\"failure\"}",
            "{\"details\":{}}",
            "{\"items\":[]}",
            "{\"value\":null}"
    })
    void shouldRejectFailureWithResultObject(
            String json
    ) throws Exception {

        CommandResultRequest request =
                failed(
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        MAPPER.readTree(json)
                );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                request
                        )
                );

        assertEquals(
                "Failed NO_OP cannot contain a result object",
                exception.getMessage()
        );
    }

    // ========================================================
    // I. Serialized result size boundaries — 6 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            16383,
            16384
    })
    void shouldApplySemanticValidationWithinSizeLimit(
            int size
    ) throws Exception {

        ObjectNode result =
                resultWithExactSize(size);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                succeeded(result)
                        )
                );

        // The size check passes, but the object does not
        // satisfy the NO_OP-specific field contract.

        assertEquals(
                "NO_OP result contains invalid fields",
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            32768
    })
    void shouldRejectOversizedSuccessfulResult(
            int size
    ) throws Exception {

        ObjectNode result =
                resultWithExactSize(size);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                succeeded(result)
                        )
                );

        assertEquals(
                "Execution result exceeds maximum size",
                exception.getMessage()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16384,
            16385
    })
    void shouldEnforceFailureResultSizeBoundary(
            int size
    ) throws Exception {

        ObjectNode result =
                resultWithExactSize(size);

        CommandResultRequest request =
                failed(ERROR_CODE, null, result);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                request
                        )
                );

        String expectedMessage =
                size <= MAX_RESULT_BYTES

                        ? "Failed NO_OP cannot contain a result object"

                        : "Execution result exceeds maximum size";

        assertEquals(
                expectedMessage,
                exception.getMessage()
        );
    }

    // ========================================================
    // J. Multibyte and escaped JSON — 4 tests
    // ========================================================

    static Stream<String> serializedExpansionValues() {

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
    @MethodSource("serializedExpansionValues")
    void shouldMeasureSerializedUtf8InsteadOfStringLength(
            String value
    ) throws Exception {

        ObjectNode result =
                MAPPER.createObjectNode()
                        .put("data", value);

        assertTrue(
                result.toString().length() > 0
        );

        assertTrue(
                value.length() < MAX_RESULT_BYTES
        );

        assertTrue(
                serializedSize(result) > MAX_RESULT_BYTES
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                succeeded(result)
                        )
                );

        assertEquals(
                "Execution result exceeds maximum size",
                exception.getMessage()
        );
    }

    // ========================================================
    // K. Serialization exception sanitization — 2 tests
    // ========================================================

    @Test
    void shouldSanitizeSerializationException()
            throws Exception {

        ObjectMapper mapper =
                mock(ObjectMapper.class);

        ObjectWriter writer =
                mock(ObjectWriter.class);

        when(mapper.writer()).thenReturn(writer);

        when(writer.without(
                SerializationFeature.INDENT_OUTPUT
        )).thenReturn(writer);

        JsonProcessingException originalException =
                new JsonProcessingException(
                        "PRIVATE_SERIALIZATION_MARKER"
                ) {};

        when(writer.writeValueAsBytes(any()))
                .thenThrow(originalException);

        CommandResultValidator failingValidator =
                new CommandResultValidator(mapper);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> failingValidator.validate(
                                CommandType.NO_OP,
                                succeeded(validResult())
                        )
                );

        assertAll(
                () -> assertEquals(
                        "Execution result cannot be serialized",
                        exception.getMessage()
                ),
                () -> assertNull(exception.getCause()),
                () -> assertFalse(
                        exception.toString().contains(
                                "PRIVATE_SERIALIZATION_MARKER"
                        )
                )
        );
    }

    @Test
    void shouldNotSerializeAbsentFailureResult() {

        ObjectMapper mapper =
                mock(ObjectMapper.class);

        CommandResultValidator localValidator =
                new CommandResultValidator(mapper);

        assertDoesNotThrow(
                () -> localValidator.validate(
                        CommandType.NO_OP,
                        failed(ERROR_CODE, null, null)
                )
        );

        verifyNoInteractions(mapper);
    }

    // ========================================================
    // L. Validation order — 3 tests
    // ========================================================

    @Test
    void shouldCheckSizeBeforeSuccessfulResultFields()
            throws Exception {

        ObjectNode result =
                resultWithExactSize(
                        MAX_RESULT_BYTES + 1
                );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                succeeded(result)
                        )
                );

        assertEquals(
                "Execution result exceeds maximum size",
                exception.getMessage()
        );
    }

    @Test
    void shouldCheckSizeBeforeFailedResultSemantics()
            throws Exception {

        ObjectNode result =
                resultWithExactSize(
                        MAX_RESULT_BYTES + 1
                );

        CommandResultRequest request =
                failed(ERROR_CODE, null, result);

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> validator.validate(
                                CommandType.NO_OP,
                                request
                        )
                );

        assertEquals(
                "Execution result exceeds maximum size",
                exception.getMessage()
        );
    }

    @Test
    void shouldCheckRequiredArgumentsBeforeSerialization() {

        ObjectMapper mapper =
                mock(ObjectMapper.class);

        CommandResultValidator localValidator =
                new CommandResultValidator(mapper);

        assertThrows(
                NullPointerException.class,
                () -> localValidator.validate(
                        null,
                        succeeded(validResult())
                )
        );

        verifyNoInteractions(mapper);
    }

    // ========================================================
    // M. Statelessness and defensive behavior — 4 tests
    // ========================================================

    @Test
    void shouldNotMutateSuccessfulRequestResult() {

        CommandResultRequest request =
                succeeded(validResult());

        JsonNode before = request.result();

        validator.validate(
                CommandType.NO_OP,
                request
        );

        assertEquals(
                before,
                request.result()
        );
    }

    @Test
    void shouldNotMutateRejectedRequestResult() {

        CommandResultRequest request =
                succeeded(
                        MAPPER.createObjectNode()
                                .put("unexpected", true)
                );

        JsonNode before = request.result();

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(
                        CommandType.NO_OP,
                        request
                )
        );

        assertEquals(
                before,
                request.result()
        );
    }

    @Test
    void shouldRemainUsableAfterRejectedResult() {

        assertThrows(
                IllegalArgumentException.class,
                () -> validator.validate(
                        CommandType.NO_OP,
                        succeeded(MAPPER.createObjectNode())
                )
        );

        assertDoesNotThrow(
                () -> validator.validate(
                        CommandType.NO_OP,
                        succeeded(validResult())
                )
        );
    }

    @Test
    void shouldSupportRepeatedIndependentValidation() {

        CommandResultRequest success =
                succeeded(validResult());

        CommandResultRequest failure =
                failed(ERROR_CODE, null, null);

        for (int index = 0; index < 20; index++) {

            assertDoesNotThrow(
                    () -> validator.validate(
                            CommandType.NO_OP,
                            success
                    )
            );

            assertDoesNotThrow(
                    () -> validator.validate(
                            CommandType.NO_OP,
                            failure
                    )
            );
        }
    }

    // ========================================================
    // N. JSON serialization configuration — 2 tests
    // ========================================================

    @Test
    void shouldUseCompactSerializationForSizeValidation()
            throws Exception {

        ObjectMapper prettyMapper =
                new ObjectMapper()
                        .enable(
                                SerializationFeature.INDENT_OUTPUT
                        );

        CommandResultValidator prettyValidator =
                new CommandResultValidator(prettyMapper);

        ObjectNode result =
                resultWithExactSize(MAX_RESULT_BYTES);

        assertTrue(
                prettyMapper.writeValueAsBytes(result).length
                        > MAX_RESULT_BYTES
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> prettyValidator.validate(
                                CommandType.NO_OP,
                                succeeded(result)
                        )
                );

        // Compact serialization fits the size limit.
        // Only command-specific validation should fail.

        assertEquals(
                "NO_OP result contains invalid fields",
                exception.getMessage()
        );
    }

    @Test
    void shouldNotModifyInjectedMapperConfiguration() {

        ObjectMapper prettyMapper =
                new ObjectMapper()
                        .enable(
                                SerializationFeature.INDENT_OUTPUT
                        );

        CommandResultValidator prettyValidator =
                new CommandResultValidator(prettyMapper);

        prettyValidator.validate(
                CommandType.NO_OP,
                succeeded(validResult())
        );

        assertTrue(
                prettyMapper.isEnabled(
                        SerializationFeature.INDENT_OUTPUT
                )
        );
    }

    // ========================================================
    // Workload results
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "WORKLOAD_START, RUNNING, true",
            "WORKLOAD_START, EXITED, false",
            "WORKLOAD_RESTART, RUNNING, true",
            "WORKLOAD_RESTART, ABSENT, false",
            "WORKLOAD_STOP, EXITED, true",
            "WORKLOAD_STOP, CREATED, true",
            "WORKLOAD_STOP, ABSENT, true",
            "WORKLOAD_STOP, RUNNING, false",
            "WORKLOAD_START, UNKNOWN, false"
    })
    void shouldCompareObservedStateWithWorkloadCommand(
            CommandType type,
            String state,
            boolean valid
    ) {

        CommandResultRequest request = workloadResult(
                JsonNodeFactory.instance.objectNode()
                        .put("state", state)
        );

        if (valid) {

            assertDoesNotThrow(
                    () -> validator.validate(type, request)
            );

        } else {

            assertThrows(
                    CommandResultValidationException.class,
                    () -> validator.validate(type, request)
            );
        }
    }

    @Test
    void shouldRejectIncompleteWorkloadResult() {

        for (ObjectNode result : List.of(
                JsonNodeFactory.instance.objectNode(),
                JsonNodeFactory.instance.objectNode()
                        .put("state", "RUNNING")
                        .put("extra", true)
        )) {

            assertThrows(
                    CommandResultValidationException.class,
                    () -> validator.validate(
                            CommandType.WORKLOAD_START,
                            workloadResult(result)
                    )
            );
        }
    }

    private static CommandResultRequest workloadResult(
            ObjectNode result
    ) {

        return new CommandResultRequest(
                UUID.randomUUID(),
                1L,
                "A".repeat(43),
                CommandAttemptStatus.SUCCEEDED,
                result,
                null,
                null
        );
    }
}
