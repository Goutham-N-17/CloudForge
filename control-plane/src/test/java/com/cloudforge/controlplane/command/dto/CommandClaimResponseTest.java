package com.cloudforge.controlplane.command.dto;

import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandClaimResponseTest {

    // ========================================================
    // A. Deterministic test fixtures
    // ========================================================

    private static final UUID COMMAND_ID =
            UUID.fromString(
                    "00000000-0000-0000-0000-000000000001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "00000000-0000-0000-0000-000000000002"
            );

    private static final UUID NODE_ID =
            UUID.fromString(
                    "00000000-0000-0000-0000-000000000003"
            );

    private static final Instant CLAIMED_AT =
            Instant.parse("2026-12-10T10:00:00Z");

    private static final Instant LEASE_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(30);

    private static final Instant COMMAND_EXPIRES_AT =
            CLAIMED_AT.plusSeconds(300);

    // Deterministic test token only.
    // Never use this value in production.

    private static final String VALID_TOKEN =
            Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(new byte[32]);

    private static final String PAYLOAD_MESSAGE =
            "private-test-payload";

    private static ObjectNode validPayload() {

        return JsonNodeFactory.instance
                .objectNode()
                .put("message", PAYLOAD_MESSAGE);
    }

    private CommandClaimResponse validResponse() {

        return response(
                1L,
                1,
                validPayload(),
                1,
                3,
                VALID_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private CommandClaimResponse response(
            long epoch,
            int payloadVersion,
            JsonNode payload,
            int attemptNumber,
            int maxAttempts,
            String token,
            Instant claimedAt,
            Instant leaseExpiresAt,
            Instant commandExpiresAt
    ) {

        return new CommandClaimResponse(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                epoch,
                CommandType.NO_OP,
                payloadVersion,
                payload,
                attemptNumber,
                maxAttempts,
                token,
                claimedAt,
                leaseExpiresAt,
                commandExpiresAt
        );
    }

    // ========================================================
    // B. Valid response construction
    // ========================================================

    @Test
    void shouldConstructValidResponse() {

        CommandClaimResponse result = validResponse();

        assertAll(
                () -> assertEquals(
                        COMMAND_ID, result.commandId()),

                () -> assertEquals(
                        ATTEMPT_ID, result.attemptId()),

                () -> assertEquals(
                        NODE_ID, result.nodeId()),

                () -> assertEquals(
                        1L, result.registrationEpoch()),

                () -> assertEquals(
                        CommandType.NO_OP,
                        result.commandType()),

                () -> assertEquals(
                        1, result.payloadVersion()),

                () -> assertEquals(
                        validPayload(), result.payload()),

                () -> assertEquals(
                        1, result.attemptNumber()),

                () -> assertEquals(
                        3, result.maxAttempts()),

                () -> assertEquals(
                        VALID_TOKEN, result.leaseToken()),

                () -> assertEquals(
                        CLAIMED_AT, result.claimedAt()),

                () -> assertEquals(
                        LEASE_EXPIRES_AT,
                        result.leaseExpiresAt()),

                () -> assertEquals(
                        COMMAND_EXPIRES_AT,
                        result.commandExpiresAt())
        );
    }

    @Test
    void shouldAcceptFinalAllowedAttempt() {

        CommandClaimResponse result = response(
                1L, 1, validPayload(), 3, 3,
                VALID_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );

        assertEquals(3, result.attemptNumber());
    }

    @Test
    void shouldAcceptLeaseEndingAtCommandDeadline() {

        CommandClaimResponse result = response(
                1L, 1, validPayload(), 1, 3,
                VALID_TOKEN,
                CLAIMED_AT,
                COMMAND_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );

        assertEquals(
                result.commandExpiresAt(),
                result.leaseExpiresAt()
        );
    }

    @Test
    void shouldAcceptEmptyObjectPayload() {

        CommandClaimResponse result = response(
                1L, 1,
                JsonNodeFactory.instance.objectNode(),
                1, 3, VALID_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );

        assertTrue(result.payload().isEmpty());
    }

    // ========================================================
    // C. Registration epoch validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            -1L,
            Long.MIN_VALUE
    })
    void shouldRejectInvalidEpoch(long epoch) {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        epoch, 1, validPayload(), 1, 3,
                        VALID_TOKEN,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    // ========================================================
    // D. Payload validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            -1,
            0,
            2,
            Integer.MAX_VALUE
    })
    void shouldRejectUnsupportedPayloadVersion(
            int version
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        1L, version, validPayload(), 1, 3,
                        VALID_TOKEN,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectNullPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        1L, 1, null, 1, 3,
                        VALID_TOKEN,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectArrayPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        1L, 1,
                        JsonNodeFactory.instance.arrayNode(),
                        1, 3, VALID_TOKEN,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectScalarPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        1L, 1,
                        JsonNodeFactory.instance.textNode("value"),
                        1, 3, VALID_TOKEN,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectJsonNullPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        1L, 1,
                        JsonNodeFactory.instance.nullNode(),
                        1, 3, VALID_TOKEN,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    // ========================================================
    // E. Attempt budget validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            -1,
            0,
            11,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidMaximumAttempts(
            int maxAttempts
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        1L, 1, validPayload(),
                        1, maxAttempts, VALID_TOKEN,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            -1,
            0,
            4,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidAttemptNumber(
            int attemptNumber
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        1L, 1, validPayload(),
                        attemptNumber, 3, VALID_TOKEN,
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    // ========================================================
    // F. Lease token validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "invalid-token",
            "+++++++++++++++++++++++++++++++++++++++++++",
            "///////////////////////////////////////////"
    })
    void shouldRejectMalformedLeaseToken(
            String token
    ) {

        assertInvalidToken(token);
    }

    @Test
    void shouldRejectNullLeaseToken() {

        assertInvalidToken(null);
    }

    @Test
    void shouldRejectPaddedLeaseToken() {

        assertInvalidToken(VALID_TOKEN + "=");
    }

    @Test
    void shouldRejectShortLeaseToken() {

        assertInvalidToken(
                VALID_TOKEN.substring(1)
        );
    }

    @Test
    void shouldRejectLongLeaseToken() {

        assertInvalidToken(VALID_TOKEN + "A");
    }

    @Test
    void shouldRejectNonCanonicalLeaseToken() {

        // A 32-byte Base64URL value has unused bits
        // in its final encoded character.

        String nonCanonical =
                VALID_TOKEN.substring(
                        0,
                        VALID_TOKEN.length() - 1
                ) + "B";

        assertArrayEquals(
                Base64.getUrlDecoder().decode(VALID_TOKEN),
                Base64.getUrlDecoder().decode(nonCanonical)
        );

        assertInvalidToken(nonCanonical);
    }

    private void assertInvalidToken(String token) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> response(
                                1L, 1, validPayload(),
                                1, 3, token,
                                CLAIMED_AT,
                                LEASE_EXPIRES_AT,
                                COMMAND_EXPIRES_AT
                        )
                );

        assertEquals(
                "Invalid execution lease token format",
                exception.getMessage()
        );
    }

    // ========================================================
    // G. Timestamp validation
    // ========================================================

    @Test
    void shouldRejectLeaseEqualToClaimTime() {

        assertInvalidTimestamps(
                CLAIMED_AT,
                CLAIMED_AT,
                COMMAND_EXPIRES_AT
        );
    }

    @Test
    void shouldRejectLeaseBeforeClaimTime() {

        assertInvalidTimestamps(
                CLAIMED_AT,
                CLAIMED_AT.minusSeconds(1),
                COMMAND_EXPIRES_AT
        );
    }

    @Test
    void shouldRejectLeaseBeyondCommandDeadline() {

        assertInvalidTimestamps(
                CLAIMED_AT,
                COMMAND_EXPIRES_AT.plusSeconds(1),
                COMMAND_EXPIRES_AT
        );
    }

    @Test
    void shouldRejectCommandDeadlineBeforeClaimTime() {

        assertInvalidTimestamps(
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                CLAIMED_AT.minusSeconds(1)
        );
    }

    @Test
    void shouldRejectSubMicrosecondClaimTimestamp() {

        assertInvalidTimestamps(
                CLAIMED_AT.plusNanos(1),
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    @Test
    void shouldRejectSubMicrosecondLeaseTimestamp() {

        assertInvalidTimestamps(
                CLAIMED_AT,
                LEASE_EXPIRES_AT.plusNanos(1),
                COMMAND_EXPIRES_AT
        );
    }

    @Test
    void shouldRejectSubMicrosecondCommandDeadline() {

        assertInvalidTimestamps(
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT.plusNanos(1)
        );
    }

    @Test
    void shouldAcceptMicrosecondPrecision() {

        Instant claimedAt =
                CLAIMED_AT.plusNanos(1000);

        CommandClaimResponse result = response(
                1L, 1, validPayload(), 1, 3,
                VALID_TOKEN,
                claimedAt,
                LEASE_EXPIRES_AT.plusNanos(1000),
                COMMAND_EXPIRES_AT.plusNanos(1000)
        );

        assertEquals(
                claimedAt,
                result.claimedAt()
        );
    }

    private void assertInvalidTimestamps(
            Instant claimedAt,
            Instant leaseExpiresAt,
            Instant commandExpiresAt
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> response(
                        1L, 1, validPayload(), 1, 3,
                        VALID_TOKEN,
                        claimedAt,
                        leaseExpiresAt,
                        commandExpiresAt
                )
        );
    }

    // ========================================================
    // H. Required field validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            0, 1, 2, 3, 4, 5, 6
    })
    void shouldRejectNullRequiredField(
            int field
    ) {

        assertThrows(
                NullPointerException.class,
                () -> new CommandClaimResponse(
                        field == 0 ? null : COMMAND_ID,
                        field == 1 ? null : ATTEMPT_ID,
                        field == 2 ? null : NODE_ID,
                        1L,
                        field == 3 ? null : CommandType.NO_OP,
                        1,
                        validPayload(),
                        1,
                        3,
                        VALID_TOKEN,
                        field == 4 ? null : CLAIMED_AT,
                        field == 5 ? null : LEASE_EXPIRES_AT,
                        field == 6 ? null : COMMAND_EXPIRES_AT
                )
        );
    }

    // ========================================================
    // I. Defensive payload copying
    // ========================================================

    @Test
    void shouldProtectAgainstInputPayloadMutation() {

        ObjectNode original = validPayload();

        CommandClaimResponse result = response(
                1L, 1, original, 1, 3,
                VALID_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );

        original.put("message", "modified");

        assertEquals(
                PAYLOAD_MESSAGE,
                result.payload().get("message").asText()
        );
    }

    @Test
    void shouldProtectAgainstAccessorPayloadMutation() {

        CommandClaimResponse result = validResponse();

        ObjectNode returned =
                (ObjectNode) result.payload();

        returned.put("message", "modified");

        assertEquals(
                PAYLOAD_MESSAGE,
                result.payload().get("message").asText()
        );
    }

    @Test
    void shouldReturnIndependentPayloadCopies() {

        CommandClaimResponse result = validResponse();

        assertNotSame(
                result.payload(),
                result.payload()
        );

        assertEquals(
                result.payload(),
                result.payload()
        );
    }

    @Test
    void shouldDeepCopyNestedPayloadObjects() {

        ObjectNode original = validPayload();

        ObjectNode nested =
                original.putObject("nested");

        nested.put("value", 10);

        CommandClaimResponse result = response(
                1L, 1, original, 1, 3,
                VALID_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );

        nested.put("value", 20);

        assertEquals(
                10,
                result.payload()
                        .get("nested")
                        .get("value")
                        .asInt()
        );
    }

    // ========================================================
    // J. Secret handling
    // ========================================================

    @Test
    void shouldRedactTokenFromStringRepresentation() {

        String representation =
                validResponse().toString();

        assertFalse(
                representation.contains(VALID_TOKEN)
        );

        assertTrue(
                representation.contains(
                        "leaseToken=[REDACTED]"
                )
        );
    }

    @Test
    void shouldRedactPayloadFromStringRepresentation() {

        String representation =
                validResponse().toString();

        assertFalse(
                representation.contains(PAYLOAD_MESSAGE)
        );

        assertTrue(
                representation.contains(
                        "payload=[REDACTED]"
                )
        );
    }

    @Test
    void shouldRetainNonSensitiveDiagnosticIdentifiers() {

        String representation =
                validResponse().toString();

        assertTrue(
                representation.contains(COMMAND_ID.toString())
        );

        assertTrue(
                representation.contains(ATTEMPT_ID.toString())
        );

        assertTrue(
                representation.contains(NODE_ID.toString())
        );
    }

    @Test
    void shouldSerializeLeaseTokenForAuthenticatedDelivery()
            throws Exception {

        ObjectMapper mapper =
                new ObjectMapper()
                        .registerModule(new JavaTimeModule());

        JsonNode json =
                mapper.readTree(
                        mapper.writeValueAsString(
                                validResponse()
                        )
                );

        assertEquals(
                VALID_TOKEN,
                json.get("leaseToken").asText()
        );

        assertEquals(
                PAYLOAD_MESSAGE,
                json.get("payload")
                        .get("message")
                        .asText()
        );

        assertEquals(
                COMMAND_ID.toString(),
                json.get("commandId").asText()
        );

        assertEquals(13, json.size());

        assertFalse(json.has("leaseTokenHash"));
    }

    @Test
    void shouldNotExposeMalformedTokenInException() {

        String malformedToken =
                "private-invalid-test-secret";

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> response(
                                1L, 1, validPayload(),
                                1, 3, malformedToken,
                                CLAIMED_AT,
                                LEASE_EXPIRES_AT,
                                COMMAND_EXPIRES_AT
                        )
                );

        assertFalse(
                exception.getMessage()
                        .contains(malformedToken)
        );

        assertFalse(
                exception.toString()
                        .contains(malformedToken)
        );
    }
}