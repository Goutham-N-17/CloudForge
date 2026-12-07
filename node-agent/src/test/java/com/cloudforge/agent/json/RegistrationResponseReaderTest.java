package com.cloudforge.agent.json;

import com.cloudforge.agent.dto.AgentRegistrationResponse;
import com.cloudforge.common.enums.NodeStatus;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RegistrationResponseReaderTest {

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final String NODE_NAME =
            "cloudforge-node-01";

    // Fictional test credential only.
    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final Instant REGISTERED_AT =
            Instant.parse("2026-12-05T06:00:00Z");

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    private final RegistrationResponseReader reader =
            new RegistrationResponseReader();

    // ==========================================
    // Test fixtures
    // ==========================================

    private ObjectNode validResponse() {

        ObjectNode response =
                mapper.createObjectNode();

        response.put(
                "nodeId",
                NODE_ID.toString()
        );

        response.put(
                "nodeName",
                NODE_NAME
        );

        response.put(
                "status",
                "REGISTERING"
        );

        response.put(
                "registrationEpoch",
                1L
        );

        response.put(
                "credential",
                CREDENTIAL
        );

        response.put(
                "heartbeatIntervalSeconds",
                10
        );

        response.put(
                "registeredAt",
                REGISTERED_AT.toString()
        );

        return response;
    }

    private String validJson() {

        return validResponse().toString();
    }

    private void assertRejected(String responseBody) {

        IOException exception =
                assertThrows(
                        IOException.class,
                        () -> reader.read(responseBody)
                );

        assertEquals(
                "Invalid registration response",
                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertFalse(
                exception.toString()
                        .contains(CREDENTIAL)
        );
    }

    // ==========================================
    // Valid registration responses
    // ==========================================

    @Test
    void shouldReadValidRegistrationResponse()
            throws IOException {

        AgentRegistrationResponse response =
                reader.read(validJson());

        assertAll(
                () -> assertEquals(
                        NODE_ID,
                        response.nodeId()
                ),

                () -> assertEquals(
                        NODE_NAME,
                        response.nodeName()
                ),

                () -> assertEquals(
                        NodeStatus.REGISTERING,
                        response.status()
                ),

                () -> assertEquals(
                        1L,
                        response.registrationEpoch()
                ),

                () -> assertEquals(
                        CREDENTIAL,
                        response.credential()
                ),

                () -> assertEquals(
                        10,
                        response.heartbeatIntervalSeconds()
                ),

                () -> assertEquals(
                        REGISTERED_AT,
                        response.registeredAt()
                )
        );
    }

    @Test
    void shouldAcceptSurroundingJsonWhitespace()
            throws IOException {

        AgentRegistrationResponse response =
                reader.read(
                        " \n\t" + validJson() + "\n "
                );

        assertEquals(
                NODE_ID,
                response.nodeId()
        );
    }

    @Test
    void shouldAcceptDifferentPropertyOrder()
            throws IOException {

        ObjectNode original = validResponse();

        ObjectNode reordered =
                mapper.createObjectNode();

        reordered.set(
                "registeredAt",
                original.get("registeredAt")
        );

        reordered.set(
                "credential",
                original.get("credential")
        );

        reordered.set(
                "heartbeatIntervalSeconds",
                original.get("heartbeatIntervalSeconds")
        );

        reordered.set(
                "registrationEpoch",
                original.get("registrationEpoch")
        );

        reordered.set(
                "status",
                original.get("status")
        );

        reordered.set(
                "nodeName",
                original.get("nodeName")
        );

        reordered.set(
                "nodeId",
                original.get("nodeId")
        );

        assertEquals(
                reader.read(validJson()),
                reader.read(reordered.toString())
        );
    }

    @Test
    void shouldAcceptUppercaseUuid()
            throws IOException {

        ObjectNode response = validResponse();

        response.put(
                "nodeId",
                NODE_ID.toString().toUpperCase(
                        java.util.Locale.ROOT
                )
        );

        assertEquals(
                NODE_ID,
                reader.read(response.toString())
                        .nodeId()
        );
    }

    @Test
    void shouldAcceptFractionalSecondTimestamp()
            throws IOException {

        String timestamp =
                "2026-12-05T06:00:00.123456Z";

        ObjectNode response = validResponse();

        response.put(
                "registeredAt",
                timestamp
        );

        assertEquals(
                Instant.parse(timestamp),
                reader.read(response.toString())
                        .registeredAt()
        );
    }

    // ==========================================
    // Invalid root and malformed JSON
    // ==========================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t",
            "\n",
            "null",
            "[]",
            "{}",
            "true",
            "123",
            "\"response\"",
            "{",
            "not-json"
    })
    void shouldRejectInvalidResponseBodies(
            String body
    ) {

        assertRejected(body);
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
    ) {

        assertRejected(
                validJson() + " " + trailing
        );
    }

    @Test
    void shouldRejectTrailingGarbage() {

        assertRejected(
                validJson() + " invalid"
        );
    }

    @Test
    void shouldRejectMalformedObject() {

        String body =
                validJson();

        assertRejected(
                body.substring(0, body.length() - 1)
        );
    }

    // ==========================================
    // Required properties
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "nodeName",
            "status",
            "registrationEpoch",
            "credential",
            "heartbeatIntervalSeconds",
            "registeredAt"
    })
    void shouldRejectMissingRequiredProperty(
            String property
    ) {

        ObjectNode response = validResponse();

        response.remove(property);

        assertRejected(
                response.toString()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "nodeName",
            "status",
            "registrationEpoch",
            "credential",
            "heartbeatIntervalSeconds",
            "registeredAt"
    })
    void shouldRejectNullRequiredProperty(
            String property
    ) {

        ObjectNode response = validResponse();

        response.putNull(property);

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldRejectUnknownProperty() {

        ObjectNode response = validResponse();

        response.put(
                "unexpectedProperty",
                "unexpected-value"
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldRejectUnknownPropertyReplacingRequiredOne() {

        ObjectNode response = validResponse();

        response.remove("nodeName");

        response.put(
                "unknownName",
                NODE_NAME
        );

        assertEquals(
                7,
                response.size()
        );

        assertRejected(
                response.toString()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "nodeName",
            "status",
            "registrationEpoch",
            "credential",
            "heartbeatIntervalSeconds",
            "registeredAt"
    })
    void shouldRejectDuplicateProperties(
            String property
    ) {

        ObjectNode response = validResponse();

        String body = response.toString();

        String duplicatedBody =
                body.substring(0, body.length() - 1)

                        + ",\""
                        + property
                        + "\":"
                        + response.get(property)
                        + "}";

        assertRejected(duplicatedBody);
    }

    // ==========================================
    // Strict text field validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "nodeName",
            "status",
            "credential",
            "registeredAt"
    })
    void shouldRejectNumericTextProperties(
            String property
    ) {

        ObjectNode response = validResponse();

        response.put(property, 123);

        assertRejected(
                response.toString()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "nodeName",
            "status",
            "credential",
            "registeredAt"
    })
    void shouldRejectBooleanTextProperties(
            String property
    ) {

        ObjectNode response = validResponse();

        response.put(property, true);

        assertRejected(
                response.toString()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "nodeId",
            "nodeName",
            "status",
            "credential",
            "registeredAt"
    })
    void shouldRejectStructuredTextProperties(
            String property
    ) {

        ObjectNode response = validResponse();

        response.putArray(property);

        assertRejected(
                response.toString()
        );

        response.putObject(property);

        assertRejected(
                response.toString()
        );
    }

    // ==========================================
    // UUID validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "invalid-uuid",
            "1-1-1-1-1",
            "550e8400e29b41d4a716446655440000",
            "550e8400-e29b-41d4-a716-44665544000",
            "550e8400-e29b-41d4-a716-44665544000G",
            "{550e8400-e29b-41d4-a716-446655440000}",
            "550e8400-e29b-41d4-a716-446655440000 "
    })
    void shouldRejectInvalidNodeIds(
            String nodeId
    ) {

        ObjectNode response = validResponse();

        response.put(
                "nodeId",
                nodeId
        );

        assertRejected(
                response.toString()
        );
    }

    // ==========================================
    // Node name validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "\t",
            "\n",
            "\u0000",
            "node\u0000name"
    })
    void shouldRejectInvalidNodeNames(
            String nodeName
    ) {

        ObjectNode response = validResponse();

        response.put(
                "nodeName",
                nodeName
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldRejectOversizedNodeName() {

        ObjectNode response = validResponse();

        response.put(
                "nodeName",
                "N".repeat(129)
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldAcceptMaximumLengthNodeName()
            throws IOException {

        String name = "N".repeat(128);

        ObjectNode response = validResponse();

        response.put(
                "nodeName",
                name
        );

        assertEquals(
                name,
                reader.read(response.toString())
                        .nodeName()
        );
    }

    // ==========================================
    // Lifecycle status validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "registering",
            "Registering",
            "REGISTERING ",
            " REGISTERING",
            "READY",
            "SUSPECT",
            "UNREACHABLE",
            "DRAINING",
            "DISABLED",
            "REMOVED",
            "UNKNOWN",
            "0"
    })
    void shouldRejectInvalidInitialStatus(
            String status
    ) {

        ObjectNode response = validResponse();

        response.put(
                "status",
                status
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldRejectRegisteringEnumOrdinal() {

        ObjectNode response = validResponse();

        response.put("status", 0);

        assertRejected(
                response.toString()
        );
    }

    // ==========================================
    // Strict numeric types
    // ==========================================

    @ParameterizedTest
    @CsvSource({
            "registrationEpoch, 1",
            "heartbeatIntervalSeconds, 10"
    })
    void shouldRejectStringEncodedIntegers(
            String property,
            String value
    ) {

        ObjectNode response = validResponse();

        response.put(
                property,
                value
        );

        assertRejected(
                response.toString()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "registrationEpoch",
            "heartbeatIntervalSeconds"
    })
    void shouldRejectFloatingPointNumbers(
            String property
    ) {

        ObjectNode response = validResponse();

        response.put(property, 1.0);

        assertRejected(
                response.toString()
        );

        response.put(property, 1.9);

        assertRejected(
                response.toString()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "registrationEpoch",
            "heartbeatIntervalSeconds"
    })
    void shouldRejectBooleanIntegers(
            String property
    ) {

        ObjectNode response = validResponse();

        response.put(property, true);

        assertRejected(
                response.toString()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "registrationEpoch",
            "heartbeatIntervalSeconds"
    })
    void shouldRejectStructuredIntegers(
            String property
    ) {

        ObjectNode response = validResponse();

        response.putArray(property);

        assertRejected(
                response.toString()
        );

        response.putObject(property);

        assertRejected(
                response.toString()
        );
    }

    // ==========================================
    // Registration epoch validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(longs = {
            -1L,
            0L,
            2L,
            100L,
            Long.MAX_VALUE,
            Long.MIN_VALUE
    })
    void shouldRejectInvalidRegistrationEpoch(
            long epoch
    ) {

        ObjectNode response = validResponse();

        response.put(
                "registrationEpoch",
                epoch
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldRejectRegistrationEpochOverflow() {

        String body =
                validJson().replace(
                        "\"registrationEpoch\":1",
                        "\"registrationEpoch\":"
                                + "9223372036854775808"
                );

        assertRejected(body);
    }

    // ==========================================
    // Credential validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "invalid-credential",
            "short",
            "\u0000"
    })
    void shouldRejectMalformedCredential(
            String credential
    ) {

        ObjectNode response = validResponse();

        response.put(
                "credential",
                credential
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldRejectNoncanonicalCredential() {

        ObjectNode response = validResponse();

        response.put(
                "credential",
                "A".repeat(42) + "B"
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldRejectPaddedCredential() {

        ObjectNode response = validResponse();

        response.put(
                "credential",
                CREDENTIAL + "="
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldRejectCredentialWithWhitespace() {

        ObjectNode response = validResponse();

        response.put(
                "credential",
                CREDENTIAL + " "
        );

        assertRejected(
                response.toString()
        );
    }

    // ==========================================
    // Heartbeat interval validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            -1,
            -100,
            0,
            Integer.MIN_VALUE
    })
    void shouldRejectNonpositiveHeartbeatInterval(
            int interval
    ) {

        ObjectNode response = validResponse();

        response.put(
                "heartbeatIntervalSeconds",
                interval
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldAcceptMinimumHeartbeatInterval()
            throws IOException {

        ObjectNode response = validResponse();

        response.put(
                "heartbeatIntervalSeconds",
                1
        );

        assertEquals(
                1,
                reader.read(response.toString())
                        .heartbeatIntervalSeconds()
        );
    }

    @Test
    void shouldAcceptMaximumIntegerHeartbeatInterval()
            throws IOException {

        ObjectNode response = validResponse();

        response.put(
                "heartbeatIntervalSeconds",
                Integer.MAX_VALUE
        );

        assertEquals(
                Integer.MAX_VALUE,
                reader.read(response.toString())
                        .heartbeatIntervalSeconds()
        );
    }

    @Test
    void shouldRejectHeartbeatIntervalOverflow() {

        ObjectNode response = validResponse();

        response.put(
                "heartbeatIntervalSeconds",
                2147483648L
        );

        assertRejected(
                response.toString()
        );
    }

    // ==========================================
    // Timestamp validation
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "invalid-timestamp",
            "2026-12-05",
            "2026-12-05T06:00:00",
            "2026-12-05T06:00:00+00:00",
            "2026-12-05T11:30:00+05:30",
            "2026-12-05T06:00:00Z ",
            "2026-02-30T06:00:00Z",
            "2026-13-05T06:00:00Z"
    })
    void shouldRejectInvalidTimestamps(
            String timestamp
    ) {

        ObjectNode response = validResponse();

        response.put(
                "registeredAt",
                timestamp
        );

        assertRejected(
                response.toString()
        );
    }

    @Test
    void shouldRejectNumericTimestamp() {

        ObjectNode response = validResponse();

        response.put(
                "registeredAt",
                1796450400L
        );

        assertRejected(
                response.toString()
        );
    }

    // ==========================================
    // Sensitive exception sanitization
    // ==========================================

    @Test
    void shouldSanitizeMalformedCredentialError() {

        String sensitiveValue =
                "fictional-sensitive-credential-value";

        ObjectNode response = validResponse();

        response.put(
                "credential",
                sensitiveValue
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> reader.read(
                                response.toString()
                        )
                );

        assertEquals(
                "Invalid registration response",
                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains(sensitiveValue)
        );

        assertNull(exception.getCause());

        assertEquals(
                0,
                exception.getSuppressed().length
        );
    }

    @Test
    void shouldSanitizeMalformedJsonError() {

        String sensitiveValue =
                "fictional-sensitive-response-value";

        String malformedJson =
                "{\"credential\":\""
                        + sensitiveValue
                        + "\"";

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> reader.read(
                                malformedJson
                        )
                );

        assertEquals(
                "Invalid registration response",
                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains(sensitiveValue)
        );

        assertNull(exception.getCause());
    }

    @Test
    void shouldSanitizeInvalidTimestampError() {

        String sensitiveValue =
                "fictional-sensitive-timestampZ";

        ObjectNode response = validResponse();

        response.put(
                "registeredAt",
                sensitiveValue
        );

        IOException exception =
                assertThrows(
                        IOException.class,

                        () -> reader.read(
                                response.toString()
                        )
                );

        assertEquals(
                "Invalid registration response",
                exception.getMessage()
        );

        assertFalse(
                exception.toString()
                        .contains(sensitiveValue)
        );

        assertNull(exception.getCause());
    }
}