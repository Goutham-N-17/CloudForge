package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentCommandAssignment;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;

import java.io.IOException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class CommandAssignmentReaderTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID COMMAND_ID =
            UUID.fromString(
                    "10000000-0000-4000-8000-000000000001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "20000000-0000-4000-8000-000000000001"
            );

    private static final UUID NODE_ID =
            UUID.fromString(
                    "30000000-0000-4000-8000-000000000001"
            );

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-11T12:00:00Z");

    private static final Instant LEASE_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(30);

    private static final Instant COMMAND_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(300);

    private static final String LEASE_TOKEN =
            Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(new byte[32]);

    private static final String INVALID_RESPONSE_MESSAGE =
            "Invalid command assignment response JSON";

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    private final CommandAssignmentReader reader =
            new CommandAssignmentReader();

    // ========================================================
    // B. JSON construction helpers
    // ========================================================

    private ObjectNode validResponse() {

        ObjectNode root = mapper.createObjectNode();

        root.put("commandId", COMMAND_ID.toString());

        root.put("attemptId", ATTEMPT_ID.toString());

        root.put("nodeId", NODE_ID.toString());

        root.put("registrationEpoch", 1L);

        root.put("commandType", "NO_OP");

        root.put("payloadVersion", 1);

        root.putObject("payload")
                .put("message", "Test command");

        root.put("attemptNumber", 1);

        root.put("maxAttempts", 3);

        root.put("leaseToken", LEASE_TOKEN);

        root.put("claimedAt", CLAIMED_AT.toString());

        root.put(
                "leaseExpiresAt",
                LEASE_EXPIRES_AT.toString()
        );

        root.put(
                "commandExpiresAt",
                COMMAND_EXPIRES_AT.toString()
        );

        return root;
    }

    private AgentCommandAssignment read(
            ObjectNode response
    ) throws IOException {

        return reader.read(
                mapper.writeValueAsString(response)
        );
    }

    private void assertInvalid(
            String json
    ) {

        IOException exception = assertThrows(
                IOException.class,
                () -> reader.read(json)
        );

        assertEquals(
                INVALID_RESPONSE_MESSAGE,
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertFalse(
                exception.toString().contains(LEASE_TOKEN)
        );

        assertFalse(
                exception.toString().contains("Test command")
        );
    }

    private void assertInvalid(
            ObjectNode response
    ) throws IOException {

        assertInvalid(
                mapper.writeValueAsString(response)
        );
    }

    // ========================================================
    // C. Successful response parsing
    // ========================================================

    @Test
    void shouldReadCompleteValidAssignment()
            throws Exception {

        AgentCommandAssignment assignment =
                read(validResponse());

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
                CommandType.NO_OP,
                assignment.commandType()
        );

        assertEquals(
                1,
                assignment.payloadVersion()
        );

        assertEquals(
                "Test command",
                assignment.payload()
                        .path("message")
                        .textValue()
        );

        assertEquals(
                1,
                assignment.attemptNumber()
        );

        assertEquals(
                3,
                assignment.maxAttempts()
        );

        assertTrue(
                LEASE_TOKEN.equals(
                        assignment.leaseToken()
                )
        );

        assertEquals(
                CLAIMED_AT,
                assignment.claimedAt()
        );

        assertEquals(
                LEASE_EXPIRES_AT,
                assignment.leaseExpiresAt()
        );

        assertEquals(
                COMMAND_EXPIRES_AT,
                assignment.commandExpiresAt()
        );
    }

    @Test
    void shouldAcceptEmptyObjectPayload()
            throws Exception {

        ObjectNode root = validResponse();

        root.putObject("payload");

        assertTrue(
                read(root).payload().isEmpty()
        );
    }

    @Test
    void shouldAcceptMaximumRegistrationEpoch()
            throws Exception {

        ObjectNode root = validResponse();

        root.put(
                "registrationEpoch",
                Long.MAX_VALUE
        );

        assertEquals(
                Long.MAX_VALUE,
                read(root).registrationEpoch()
        );
    }

    @Test
    void shouldAcceptMaximumAttemptBoundary()
            throws Exception {

        ObjectNode root = validResponse();

        root.put("attemptNumber", 10);

        root.put("maxAttempts", 10);

        AgentCommandAssignment assignment =
                read(root);

        assertEquals(
                10,
                assignment.attemptNumber()
        );

        assertEquals(
                10,
                assignment.maxAttempts()
        );
    }

    @Test
    void shouldAcceptLeaseCappedByCommandDeadline()
            throws Exception {

        ObjectNode root = validResponse();

        root.put(
                "commandExpiresAt",
                LEASE_EXPIRES_AT.toString()
        );

        AgentCommandAssignment assignment =
                read(root);

        assertEquals(
                assignment.commandExpiresAt(),
                assignment.leaseExpiresAt()
        );
    }

    @Test
    void shouldPreserveMicrosecondTimestamps()
            throws Exception {

        ObjectNode root = validResponse();

        Instant preciseClaim =
                CLAIMED_AT.plusNanos(123000);

        Instant preciseLease =
                LEASE_EXPIRES_AT.plusNanos(456000);

        Instant preciseDeadline =
                COMMAND_EXPIRES_AT.plusNanos(789000);

        root.put(
                "claimedAt",
                preciseClaim.toString()
        );

        root.put(
                "leaseExpiresAt",
                preciseLease.toString()
        );

        root.put(
                "commandExpiresAt",
                preciseDeadline.toString()
        );

        AgentCommandAssignment assignment =
                read(root);

        assertEquals(
                preciseClaim,
                assignment.claimedAt()
        );

        assertEquals(
                preciseLease,
                assignment.leaseExpiresAt()
        );

        assertEquals(
                preciseDeadline,
                assignment.commandExpiresAt()
        );
    }

    @Test
    void shouldPreserveUnicodePayload()
            throws Exception {

        ObjectNode root = validResponse();

        String message =
                "CloudForge \u00E9 \u4E2D \uD83D\uDE00";

        root.putObject("payload")
                .put("message", message);

        assertEquals(
                message,
                read(root).payload()
                        .path("message")
                        .textValue()
        );
    }

    @Test
    void shouldAcceptSurroundingJsonWhitespace()
            throws Exception {

        String json =
                mapper.writeValueAsString(validResponse());

        AgentCommandAssignment assignment =
                reader.read(" \n\t" + json + "\r\n ");

        assertEquals(
                COMMAND_ID,
                assignment.commandId()
        );
    }

    @Test
    void shouldAcceptDifferentFieldOrder()
            throws Exception {

        ObjectNode original = validResponse();

        ObjectNode reordered =
                mapper.createObjectNode();

        reordered.set(
                "payload",
                original.get("payload")
        );

        reordered.set(
                "leaseToken",
                original.get("leaseToken")
        );

        original.properties().forEach(entry -> {

            if (!reordered.has(entry.getKey())) {

                reordered.set(
                        entry.getKey(),
                        entry.getValue()
                );
            }
        });

        assertEquals(
                read(original),
                read(reordered)
        );
    }

    @Test
    void shouldPreserveNestedPayloadStructures()
            throws Exception {

        ObjectNode root = validResponse();

        ObjectNode payload =
                root.putObject("payload");

        payload.putObject("nested")
                .put("value", "example");

        payload.putArray("items")
                .add(1)
                .add(true);

        AgentCommandAssignment assignment =
                read(root);

        assertEquals(
                payload,
                assignment.payload()
        );
    }

    // ========================================================
    // D. Invalid JSON documents
    // ========================================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\n\t",
            "null",
            "true",
            "false",
            "123",
            "\"assignment\"",
            "[]",
            "{}",
            "{",
            "[",
            "{\"commandId\":",
            "{\"commandId\":}"
    })
    void shouldRejectInvalidJsonDocuments(
            String json
    ) {

        assertInvalid(json);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "[]",
            "null",
            "true",
            "123",
            "\"trailing\""
    })
    void shouldRejectTrailingJsonTokens(
            String trailing
    ) throws Exception {

        String json =
                mapper.writeValueAsString(validResponse());

        assertInvalid(
                json + " " + trailing
        );
    }

    // ========================================================
    // E. Required field validation
    // ========================================================

    static Stream<String> requiredFields() {

        return Stream.of(
                "commandId",
                "attemptId",
                "nodeId",
                "registrationEpoch",
                "commandType",
                "payloadVersion",
                "payload",
                "attemptNumber",
                "maxAttempts",
                "leaseToken",
                "claimedAt",
                "leaseExpiresAt",
                "commandExpiresAt"
        );
    }

    @ParameterizedTest
    @MethodSource("requiredFields")
    void shouldRejectMissingRequiredFields(
            String field
    ) throws Exception {

        ObjectNode root = validResponse();

        root.remove(field);

        assertInvalid(root);
    }

    @ParameterizedTest
    @MethodSource("requiredFields")
    void shouldRejectNullRequiredFields(
            String field
    ) throws Exception {

        ObjectNode root = validResponse();

        root.putNull(field);

        assertInvalid(root);
    }

    @ParameterizedTest
    @MethodSource("requiredFields")
    void shouldRejectDuplicateRequiredFields(
            String field
    ) throws Exception {

        ObjectNode root = validResponse();

        String json =
                mapper.writeValueAsString(root);

        String duplicated =
                json.substring(0, json.length() - 1)

                        + ",\""

                        + field

                        + "\":"

                        + root.get(field)

                        + "}";

        assertInvalid(duplicated);
    }

    @ParameterizedTest
    @MethodSource("requiredFields")
    void shouldRejectUnknownReplacementFields(
            String field
    ) throws Exception {

        ObjectNode root = validResponse();

        root.remove(field);

        root.put("unexpectedField", 1);

        // Preserve the expected field count.
        assertEquals(13, root.size());

        assertInvalid(root);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "credential",
            "leaseTokenHash",
            "unknownField",
            "status",
            "registration_epoch"
    })
    void shouldRejectAdditionalUnknownFields(
            String field
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put(field, "unexpected");

        assertInvalid(root);
    }

    @Test
    void shouldRejectDuplicateNestedPayloadFields()
            throws Exception {

        String json = mapper.writeValueAsString(
                validResponse()
        );

        String duplicated = json.replace(
                "\"message\":\"Test command\"",
                "\"message\":\"first\",\"message\":\"second\""
        );

        assertNotEquals(json, duplicated);

        assertInvalid(duplicated);
    }

    // ========================================================
    // F. UUID validation
    // ========================================================

    static Stream<Arguments> invalidUuidValues() {

        return Stream.of(
                "commandId",
                "attemptId",
                "nodeId"
        ).flatMap(field -> Stream.of(
                "",
                " ",
                "invalid-uuid",
                "1-1-1-1-1",
                "10000000-0000-4000-8000-00000000000",
                "ABCDEF00-0000-4000-8000-000000000001",
                " 10000000-0000-4000-8000-000000000001",
                "10000000-0000-4000-8000-000000000001 "
        ).map(value -> Arguments.of(field, value)));
    }

    @ParameterizedTest
    @MethodSource("invalidUuidValues")
    void shouldRejectInvalidUuidRepresentations(
            String field,
            String value
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put(field, value);

        assertInvalid(root);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "commandId",
            "attemptId",
            "nodeId"
    })
    void shouldRejectNumericUuidValues(
            String field
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put(field, 123);

        assertInvalid(root);
    }

    // ========================================================
    // G. Numeric field validation
    // ========================================================

    static Stream<Arguments> invalidNumericValues() {

        return Stream.of(
                "registrationEpoch",
                "payloadVersion",
                "attemptNumber",
                "maxAttempts"
        ).flatMap(field -> Stream.of(
                "0",
                "-1",
                "-9223372036854775808",
                "9223372036854775808",
                "1.0",
                "1.5",
                "1e0",
                "\"1\"",
                "\"\"",
                "true",
                "false",
                "[]",
                "{}"
        ).map(value -> Arguments.of(field, value)));
    }

    @ParameterizedTest
    @MethodSource("invalidNumericValues")
    void shouldRejectInvalidNumericRepresentations(
            String field,
            String rawJson
    ) throws Exception {

        ObjectNode root = validResponse();

        root.set(
                field,
                mapper.readTree(rawJson)
        );

        assertInvalid(root);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "payloadVersion",
            "attemptNumber",
            "maxAttempts"
    })
    void shouldRejectIntegerOverflow(
            String field
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put(
                field,
                (long) Integer.MAX_VALUE + 1L
        );

        assertInvalid(root);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            2,
            3,
            100,
            Integer.MAX_VALUE
    })
    void shouldRejectUnsupportedPayloadVersions(
            int version
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put("payloadVersion", version);

        assertInvalid(root);
    }

    @Test
    void shouldRejectAttemptExceedingMaximum()
            throws Exception {

        ObjectNode root = validResponse();

        root.put("attemptNumber", 4);

        root.put("maxAttempts", 3);

        assertInvalid(root);
    }

    @Test
    void shouldRejectMaximumAttemptsAboveLimit()
            throws Exception {

        ObjectNode root = validResponse();

        root.put("maxAttempts", 11);

        assertInvalid(root);
    }

    // ========================================================
    // H. Command type validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "no_op",
            "No_Op",
            "NO_OP ",
            " NO_OP",
            "UNKNOWN",
            "EXECUTE_SHELL",
            "DEPLOY_CONTAINER"
    })
    void shouldRejectUnsupportedCommandTypes(
            String type
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put("commandType", type);

        assertInvalid(root);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "0",
            "1",
            "true",
            "false",
            "[]",
            "{}"
    })
    void shouldRejectNonTextualCommandTypes(
            String rawJson
    ) throws Exception {

        ObjectNode root = validResponse();

        root.set(
                "commandType",
                mapper.readTree(rawJson)
        );

        assertInvalid(root);
    }

    // ========================================================
    // I. Payload validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "[]",
            "[1,2]",
            "123",
            "1.5",
            "true",
            "false",
            "\"payload\""
    })
    void shouldRejectNonObjectPayloads(
            String rawJson
    ) throws Exception {

        ObjectNode root = validResponse();

        root.set(
                "payload",
                mapper.readTree(rawJson)
        );

        assertInvalid(root);
    }

    private ObjectNode payloadWithExactAsciiSize(
            int targetBytes
    ) throws IOException {

        ObjectNode payload =
                mapper.createObjectNode();

        payload.put("data", "");

        int overhead =
                mapper.writeValueAsBytes(payload).length;

        payload.put(
                "data",
                "a".repeat(targetBytes - overhead)
        );

        assertEquals(
                targetBytes,
                mapper.writeValueAsBytes(payload).length
        );

        return payload;
    }

    @ParameterizedTest
    @ValueSource(ints = {
            32,
            1024,
            4096,
            16383,
            16384
    })
    void shouldAcceptPayloadWithinByteLimit(
            int targetBytes
    ) throws Exception {

        ObjectNode root = validResponse();

        ObjectNode payload =
                payloadWithExactAsciiSize(targetBytes);

        root.set("payload", payload);

        AgentCommandAssignment assignment =
                read(root);

        assertEquals(
                targetBytes,
                mapper.writeValueAsBytes(
                        assignment.payload()
                ).length
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            16385,
            17000,
            32768
    })
    void shouldRejectPayloadAboveByteLimit(
            int targetBytes
    ) throws Exception {

        ObjectNode root = validResponse();

        root.set(
                "payload",
                payloadWithExactAsciiSize(targetBytes)
        );

        assertInvalid(root);
    }

    @Test
    void shouldMeasureUnicodePayloadUsingUtf8Bytes()
            throws Exception {

        ObjectNode root = validResponse();

        ObjectNode payload =
                mapper.createObjectNode();

        payload.put(
                "message",
                "\u00E9".repeat(9000)
        );

        assertTrue(
                payload.toString().length()
                        < CommandLimits.MAX_PAYLOAD_BYTES
        );

        assertTrue(
                mapper.writeValueAsBytes(payload).length
                        > CommandLimits.MAX_PAYLOAD_BYTES
        );

        root.set("payload", payload);

        assertInvalid(root);
    }

    // ========================================================
    // J. Execution lease token validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "invalid-token",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "+++++++++++++++++++++++++++++++++++++++++++"
    })
    void shouldRejectMalformedLeaseTokens(
            String token
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put("leaseToken", token);

        assertInvalid(root);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "123",
            "true",
            "[]",
            "{}"
    })
    void shouldRejectNonTextualLeaseTokens(
            String rawJson
    ) throws Exception {

        ObjectNode root = validResponse();

        root.set(
                "leaseToken",
                mapper.readTree(rawJson)
        );

        assertInvalid(root);
    }

    // ========================================================
    // K. Timestamp validation
    // ========================================================

    static Stream<Arguments> invalidTimestampValues() {

        return Stream.of(
                "claimedAt",
                "leaseExpiresAt",
                "commandExpiresAt"
        ).flatMap(field -> Stream.of(
                "",
                " ",
                "invalid-time",
                "2026-12-11",
                "2026-12-11T12:00:00",
                "2026-12-11T12:00:00+00:00",
                "2026-12-11T17:30:00+05:30",
                "2026-13-11T12:00:00Z",
                "2026-12-11T25:00:00Z",
                "2026-12-11T12:00:00.000000001Z"
        ).map(value -> Arguments.of(field, value)));
    }

    @ParameterizedTest
    @MethodSource("invalidTimestampValues")
    void shouldRejectInvalidTimestampRepresentations(
            String field,
            String timestamp
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put(field, timestamp);

        assertInvalid(root);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "claimedAt",
            "leaseExpiresAt",
            "commandExpiresAt"
    })
    void shouldRejectNumericTimestamps(
            String field
    ) throws Exception {

        ObjectNode root = validResponse();

        root.put(field, 1796990400L);

        assertInvalid(root);
    }

    @Test
    void shouldRejectLeaseEqualToClaimTimestamp()
            throws Exception {

        ObjectNode root = validResponse();

        root.put(
                "leaseExpiresAt",
                CLAIMED_AT.toString()
        );

        assertInvalid(root);
    }

    @Test
    void shouldRejectLeaseBeforeClaimTimestamp()
            throws Exception {

        ObjectNode root = validResponse();

        root.put(
                "leaseExpiresAt",
                CLAIMED_AT.minusSeconds(1).toString()
        );

        assertInvalid(root);
    }

    @Test
    void shouldRejectLeaseBeyondCommandDeadline()
            throws Exception {

        ObjectNode root = validResponse();

        root.put(
                "leaseExpiresAt",
                COMMAND_EXPIRES_AT
                        .plusSeconds(1)
                        .toString()
        );

        assertInvalid(root);
    }

    // ========================================================
    // L. Defensive copying and security
    // ========================================================

    @Test
    void shouldReturnDefensivelyCopiedPayload()
            throws Exception {

        AgentCommandAssignment assignment =
                read(validResponse());

        ObjectNode returned =
                (ObjectNode) assignment.payload();

        returned.put(
                "message",
                "Modified payload"
        );

        assertEquals(
                "Test command",
                assignment.payload()
                        .path("message")
                        .textValue()
        );
    }

    @Test
    void shouldSanitizeParserExceptions()
            throws Exception {

        String json =
                mapper.writeValueAsString(validResponse());

        // Deliberately remove the closing JSON delimiter.

        assertInvalid(
                json.substring(0, json.length() - 1)
        );
    }

    @Test
    void shouldSanitizeDomainValidationExceptions()
            throws Exception {

        ObjectNode root = validResponse();

        root.put("attemptNumber", 100);

        assertInvalid(root);
    }

    @Test
    void shouldNotExposeUnsupportedCommandType()
            throws Exception {

        String sensitiveValue =
                "PRIVATE_UNSUPPORTED_COMMAND";

        ObjectNode root = validResponse();

        root.put(
                "commandType",
                sensitiveValue
        );

        String json =
                mapper.writeValueAsString(root);

        IOException exception = assertThrows(
                IOException.class,
                () -> reader.read(json)
        );

        assertFalse(
                exception.toString()
                        .contains(sensitiveValue)
        );

        assertNull(exception.getCause());

        assertEquals(
                INVALID_RESPONSE_MESSAGE,
                exception.getMessage()
        );
    }

    @Test
    void shouldRedactSensitiveAssignmentDiagnostics()
            throws Exception {

        AgentCommandAssignment assignment =
                read(validResponse());

        String diagnostic =
                assignment.toString();

        assertFalse(
                diagnostic.contains(LEASE_TOKEN)
        );

        assertFalse(
                diagnostic.contains("Test command")
        );

        assertTrue(
                diagnostic.contains("leaseToken=[REDACTED]")
        );

        assertTrue(
                diagnostic.contains("payload=[REDACTED]")
        );
    }

    @Test
    void shouldAllowReaderReuseAfterInvalidResponse()
            throws Exception {

        assertInvalid("{invalid-json");

        AgentCommandAssignment assignment =
                read(validResponse());

        assertEquals(
                COMMAND_ID,
                assignment.commandId()
        );
    }
}