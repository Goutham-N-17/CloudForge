package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentCommandResultResponse;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class CommandResultResponseReaderTest {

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

    private static final Instant FINISHED_AT =
            Instant.parse(
                    "2026-12-12T05:00:05.123456Z"
            );

    private static final String INVALID_MESSAGE =
            "Invalid command result response JSON";

    private static final List<String> REQUIRED_FIELDS =
            List.of(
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

    private final CommandResultResponseReader reader =
            new CommandResultResponseReader();

    private static ObjectNode validResponse() {

        ObjectNode root = MAPPER.createObjectNode();

        root.put("commandId", COMMAND_ID.toString());
        root.put("attemptId", ATTEMPT_ID.toString());
        root.put("nodeId", NODE_ID.toString());
        root.put("registrationEpoch", 1L);
        root.put("commandStatus", "SUCCEEDED");
        root.put("attemptStatus", "SUCCEEDED");
        root.put("attemptNumber", 1);
        root.put("finishedAt", FINISHED_AT.toString());
        root.put("idempotentReplay", false);

        return root;
    }

    private static ObjectNode failedResponse() {

        ObjectNode root = validResponse();

        root.put("commandStatus", "FAILED");
        root.put("attemptStatus", "FAILED");

        return root;
    }

    private static String validJson() {

        return validResponse().toString();
    }

    private static String replaceField(
            String field,
            String replacementJson
    ) throws Exception {

        ObjectNode root = validResponse();

        JsonNode replacement =
                MAPPER.readTree(replacementJson);

        root.set(field, replacement);

        return root.toString();
    }

    private IOException assertInvalid(String json) {

        IOException exception =
                assertThrows(
                        IOException.class,
                        () -> reader.read(json)
                );

        assertAll(
                () -> assertEquals(
                        INVALID_MESSAGE,
                        exception.getMessage()
                ),
                () -> assertNull(exception.getCause())
        );

        return exception;
    }

    // ========================================================
    // B. Valid response parsing — 8 tests
    // ========================================================

    @Test
    void shouldParseSuccessfulResponse() throws Exception {

        AgentCommandResultResponse response =
                reader.read(validJson());

        assertAll(
                () -> assertEquals(
                        COMMAND_ID, response.commandId()
                ),
                () -> assertEquals(
                        ATTEMPT_ID, response.attemptId()
                ),
                () -> assertEquals(
                        NODE_ID, response.nodeId()
                ),
                () -> assertEquals(
                        1L, response.registrationEpoch()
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
                        1, response.attemptNumber()
                ),
                () -> assertEquals(
                        FINISHED_AT, response.finishedAt()
                ),
                () -> assertFalse(
                        response.idempotentReplay()
                )
        );
    }

    @Test
    void shouldParseFailedResponse() throws Exception {

        AgentCommandResultResponse response =
                reader.read(
                        failedResponse().toString()
                );

        assertAll(
                () -> assertTrue(response.isFailed()),
                () -> assertFalse(response.isSucceeded()),
                () -> assertEquals(
                        CommandStatus.FAILED,
                        response.commandStatus()
                )
        );
    }

    @Test
    void shouldParseSuccessfulReplay() throws Exception {

        ObjectNode root = validResponse();

        root.put("idempotentReplay", true);

        AgentCommandResultResponse response =
                reader.read(root.toString());

        assertAll(
                () -> assertTrue(response.isSucceeded()),
                () -> assertTrue(
                        response.idempotentReplay()
                ),
                () -> assertFalse(
                        response.isNewlyAccepted()
                )
        );
    }

    @Test
    void shouldParseFailedReplay() throws Exception {

        ObjectNode root = failedResponse();

        root.put("idempotentReplay", true);

        AgentCommandResultResponse response =
                reader.read(root.toString());

        assertAll(
                () -> assertTrue(response.isFailed()),
                () -> assertTrue(
                        response.idempotentReplay()
                )
        );
    }

    @Test
    void shouldAcceptSurroundingJsonWhitespace()
            throws Exception {

        assertEquals(
                COMMAND_ID,
                reader.read(
                        " \r\n\t" + validJson() + "\n "
                ).commandId()
        );
    }

    @Test
    void shouldAcceptPrettyPrintedJson()
            throws Exception {

        String json =
                MAPPER.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(validResponse());

        assertEquals(
                COMMAND_ID,
                reader.read(json).commandId()
        );
    }

    @Test
    void shouldAcceptDifferentFieldOrder()
            throws Exception {

        ObjectNode original = validResponse();

        ObjectNode reordered =
                MAPPER.createObjectNode();

        for (String field : REQUIRED_FIELDS.reversed()) {

            reordered.set(field, original.get(field));
        }

        assertEquals(
                reader.read(validJson()),
                reader.read(reordered.toString())
        );
    }

    @Test
    void shouldAcceptMaximumEpochAndAttemptNumber()
            throws Exception {

        ObjectNode root = validResponse();

        root.put("registrationEpoch", Long.MAX_VALUE);
        root.put("attemptNumber", 10);

        AgentCommandResultResponse response =
                reader.read(root.toString());

        assertAll(
                () -> assertEquals(
                        Long.MAX_VALUE,
                        response.registrationEpoch()
                ),
                () -> assertEquals(
                        10, response.attemptNumber()
                )
        );
    }

    // ========================================================
    // C. Invalid JSON documents — 16 tests
    // ========================================================

    static Stream<String> invalidDocuments() {

        return Stream.of(
                null,
                "",
                " ",
                "\t\r\n",
                "null",
                "true",
                "false",
                "42",
                "\"response\"",
                "[]",
                "[{}]",
                "{",
                "not-json",
                validJson() + "{}",
                validJson() + " null",
                validJson() + " invalid"
        );
    }

    @ParameterizedTest
    @MethodSource("invalidDocuments")
    void shouldRejectInvalidJsonDocuments(String json) {

        assertInvalid(json);
    }

    // ========================================================
    // D. Missing fields — 9 tests
    // ========================================================

    static Stream<String> requiredFields() {

        return REQUIRED_FIELDS.stream();
    }

    @ParameterizedTest
    @MethodSource("requiredFields")
    void shouldRejectMissingRequiredField(String field) {

        ObjectNode root = validResponse();

        root.remove(field);

        assertInvalid(root.toString());
    }

    // ========================================================
    // E. Explicit null fields — 9 tests
    // ========================================================

    @ParameterizedTest
    @MethodSource("requiredFields")
    void shouldRejectNullRequiredField(String field) {

        ObjectNode root = validResponse();

        root.putNull(field);

        assertInvalid(root.toString());
    }

    // ========================================================
    // F. Unexpected fields — 8 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "credential",
            "leaseToken",
            "leaseTokenHash",
            "result",
            "errorCode",
            "succeeded",
            "failed",
            "newlyAccepted"
    })
    void shouldRejectUnexpectedResponseField(
            String field
    ) {

        ObjectNode root = validResponse();

        root.put(field, "unexpected");

        assertInvalid(root.toString());
    }

    // ========================================================
    // G. Duplicate fields — 9 tests
    // ========================================================

    @ParameterizedTest
    @MethodSource("requiredFields")
    void shouldRejectDuplicateResponseField(
            String field
    ) {

        ObjectNode root = validResponse();

        String originalJson = root.toString();

        String duplicateJson =
                originalJson.substring(
                        0,
                        originalJson.length() - 1
                )
                + ",\""
                + field
                + "\":"
                + root.get(field)
                + "}";

        assertInvalid(duplicateJson);
    }

    // ========================================================
    // H. UUID validation — 30 tests
    // ========================================================

    static Stream<Arguments> invalidUuidFields() {

        List<String> fields = List.of(
                "commandId",
                "attemptId",
                "nodeId"
        );

        List<String> replacements = List.of(
                "\"\"",
                "\" \"",
                "\"invalid-uuid\"",
                "\"1-1-1-1-1\"",
                "\"550E8400-E29B-41D4-A716-446655440000\"",
                "\"550e8400-e29b-41d4-a716-44665544000\"",
                "\" 550e8400-e29b-41d4-a716-446655440000\"",
                "123",
                "true",
                "{}"
        );

        return fields.stream()
                .flatMap(field ->
                        replacements.stream()
                                .map(value ->
                                        Arguments.of(
                                                field,
                                                value
                                        )
                                )
                );
    }

    @ParameterizedTest
    @MethodSource("invalidUuidFields")
    void shouldRejectInvalidUuidRepresentation(
            String field,
            String replacement
    ) throws Exception {

        assertInvalid(
                replaceField(field, replacement)
        );
    }

    // ========================================================
    // I. Registration epoch validation — 18 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "-1",
            "-100",
            "-9223372036854775808",
            "9223372036854775808",
            "999999999999999999999999999999",
            "1.0",
            "1.5",
            "1e0",
            "0.1",
            "\"1\"",
            "\"9223372036854775807\"",
            "\"\"",
            "\" \"",
            "true",
            "false",
            "[]",
            "{}"
    })
    void shouldRejectInvalidRegistrationEpoch(
            String replacement
    ) throws Exception {

        assertInvalid(
                replaceField(
                        "registrationEpoch",
                        replacement
                )
        );
    }

    // ========================================================
    // J. Attempt number validation — 18 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "-1",
            "-100",
            "11",
            "100",
            "2147483647",
            "2147483648",
            "9223372036854775808",
            "-2147483648",
            "1.0",
            "1.5",
            "1e0",
            "\"1\"",
            "\"10\"",
            "\"\"",
            "true",
            "[]",
            "{}"
    })
    void shouldRejectInvalidAttemptNumber(
            String replacement
    ) throws Exception {

        assertInvalid(
                replaceField(
                        "attemptNumber",
                        replacement
                )
        );
    }

    // ========================================================
    // K. Command status validation — 10 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "\"succeeded\"",
            "\"Succeeded\"",
            "\" SUCCEEDED\"",
            "\"SUCCEEDED \"",
            "\"UNKNOWN\"",
            "\"\"",
            "0",
            "true",
            "[]",
            "{}"
    })
    void shouldRejectInvalidCommandStatus(
            String replacement
    ) throws Exception {

        assertInvalid(
                replaceField(
                        "commandStatus",
                        replacement
                )
        );
    }

    // ========================================================
    // L. Attempt status validation — 10 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "\"succeeded\"",
            "\"Succeeded\"",
            "\" SUCCEEDED\"",
            "\"SUCCEEDED \"",
            "\"UNKNOWN\"",
            "\"\"",
            "0",
            "true",
            "[]",
            "{}"
    })
    void shouldRejectInvalidAttemptStatus(
            String replacement
    ) throws Exception {

        assertInvalid(
                replaceField(
                        "attemptStatus",
                        replacement
                )
        );
    }

    // ========================================================
    // M. Lifecycle status combinations — 35 tests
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

    @ParameterizedTest(name = "{0} / {1}")
    @MethodSource("statusCombinations")
    void shouldEnforceLifecycleStatusCombination(
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put(
                "commandStatus",
                commandStatus.name()
        );

        root.put(
                "attemptStatus",
                attemptStatus.name()
        );

        boolean valid =
                (commandStatus == CommandStatus.SUCCEEDED
                        && attemptStatus
                        == CommandAttemptStatus.SUCCEEDED)
                || (commandStatus == CommandStatus.FAILED
                        && attemptStatus
                        == CommandAttemptStatus.FAILED);

        if (valid) {

            AgentCommandResultResponse response =
                    reader.read(root.toString());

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

            assertInvalid(root.toString());
        }
    }

    // ========================================================
    // N. Timestamp validation — 20 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "2026-12-12T05:00:05Z",
            "2026-12-12T05:00:05.001Z",
            "2026-12-12T05:00:05.123Z",
            "2026-12-12T05:00:05.000001Z",
            "2026-12-12T05:00:05.123456Z",
            "2026-12-12T05:00:05.123456000Z"
    })
    void shouldAcceptSupportedTimestampPrecision(
            String timestamp
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put("finishedAt", timestamp);

        assertEquals(
                Instant.parse(timestamp),
                reader.read(root.toString())
                        .finishedAt()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "invalid-timestamp",
            "2026-12-12",
            "2026-12-12T05:00:05",
            "2026-12-12T05:00:05+00:00",
            "2026-12-12T10:30:05+05:30",
            "2026-12-12T05:00:05z",
            "2026-13-12T05:00:05Z",
            "2026-02-30T05:00:05Z",
            "2026-12-12T05:00:05.000000001Z",
            "2026-12-12T05:00:05.123456789Z",
            "2026-12-12T05:00:05Z "
    })
    void shouldRejectInvalidTimestamp(
            String timestamp
    ) {

        ObjectNode root = validResponse();

        root.put("finishedAt", timestamp);

        assertInvalid(root.toString());
    }

    @Test
    void shouldRejectNumericTimestamp() {

        ObjectNode root = validResponse();

        root.put("finishedAt", 1797051605L);

        assertInvalid(root.toString());
    }

    // ========================================================
    // O. Boolean field validation — 9 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "\"true\"",
            "\"false\"",
            "\"TRUE\"",
            "\"\"",
            "0",
            "1",
            "1.0",
            "[]",
            "{}"
    })
    void shouldRejectNonBooleanReplayField(
            String replacement
    ) throws Exception {

        assertInvalid(
                replaceField(
                        "idempotentReplay",
                        replacement
                )
        );
    }

    // ========================================================
    // P. Exception sanitization — 3 tests
    // ========================================================

    @Test
    void shouldSanitizeMalformedJsonException() {

        String marker = "PRIVATE_JSON_MARKER";

        IOException exception =
                assertInvalid(
                        "{\"" + marker + "\":"
                );

        assertFalse(
                exception.toString().contains(marker)
        );
    }

    @Test
    void shouldSanitizeInvalidUuidException() {

        String marker = "PRIVATE_UUID_MARKER";

        ObjectNode root = validResponse();

        root.put("commandId", marker);

        IOException exception =
                assertInvalid(root.toString());

        assertFalse(
                exception.toString().contains(marker)
        );
    }

    @Test
    void shouldSanitizeInvalidEnumException() {

        String marker = "PRIVATE_ENUM_MARKER";

        ObjectNode root = validResponse();

        root.put("attemptStatus", marker);

        IOException exception =
                assertInvalid(root.toString());

        assertFalse(
                exception.toString().contains(marker)
        );
    }

    // ========================================================
    // Q. Reader reusability — 3 tests
    // ========================================================

    @Test
    void shouldRemainUsableAfterMalformedJson()
            throws Exception {

        assertInvalid("{invalid");

        assertTrue(
                reader.read(validJson()).isSucceeded()
        );
    }

    @Test
    void shouldRemainUsableAfterInvalidLifecycleStatus()
            throws Exception {

        ObjectNode root = validResponse();

        root.put("attemptStatus", "CLAIMED");

        assertInvalid(root.toString());

        assertTrue(
                reader.read(validJson()).isSucceeded()
        );
    }

    @Test
    void shouldParseRepeatedIndependentResponses()
            throws Exception {

        for (int index = 0; index < 20; index++) {

            assertTrue(
                    reader.read(validJson()).isSucceeded()
            );

            assertTrue(
                    reader.read(
                            failedResponse().toString()
                    ).isFailed()
            );
        }
    }
}