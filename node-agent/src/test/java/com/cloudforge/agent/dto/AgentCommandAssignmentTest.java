package com.cloudforge.agent.dto;

import com.cloudforge.agent.json.AgentJson;

import com.cloudforge.common.enums.CommandType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AgentCommandAssignmentTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID COMMAND_ID =
            UUID.randomUUID();

    private static final UUID ATTEMPT_ID =
            UUID.randomUUID();

    private static final UUID NODE_ID =
            UUID.randomUUID();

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

    private final ObjectMapper mapper =
            AgentJson.createMapper();

    // ========================================================
    // B. Assignment construction helpers
    // ========================================================

    private ObjectNode validPayload() {

        return mapper.createObjectNode()
                .put("message", "Test command");
    }

    private AgentCommandAssignment validAssignment() {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                1,
                validPayload(),
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private AgentCommandAssignment withEpoch(
            long epoch
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                epoch,
                CommandType.NO_OP,
                1,
                validPayload(),
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private AgentCommandAssignment withPayload(
            JsonNode payload
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                1,
                payload,
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private AgentCommandAssignment withVersion(
            int version
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                version,
                validPayload(),
                1,
                3,
                LEASE_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private AgentCommandAssignment withAttempts(
            int attempt,
            int maximum
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                1,
                validPayload(),
                attempt,
                maximum,
                LEASE_TOKEN,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private AgentCommandAssignment withToken(
            String token
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                1,
                validPayload(),
                1,
                3,
                token,
                CLAIMED_AT,
                LEASE_EXPIRES_AT,
                COMMAND_EXPIRES_AT
        );
    }

    private AgentCommandAssignment withTimestamps(
            Instant claimedAt,
            Instant leaseExpiresAt,
            Instant commandExpiresAt
    ) {

        return new AgentCommandAssignment(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                1L,
                CommandType.NO_OP,
                1,
                validPayload(),
                1,
                3,
                LEASE_TOKEN,
                claimedAt,
                leaseExpiresAt,
                commandExpiresAt
        );
    }

    // ========================================================
    // C. Successful assignment construction
    // ========================================================

    @Test
    void shouldConstructValidAssignment() {

        AgentCommandAssignment assignment =
                validAssignment();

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
                validPayload(),
                assignment.payload()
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

    // ========================================================
    // D. Registration epoch validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            2L,
            Long.MAX_VALUE
    })
    void shouldAcceptPositiveEpoch(long epoch) {

        assertEquals(
                epoch,
                withEpoch(epoch).registrationEpoch()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            -1L,
            Long.MIN_VALUE
    })
    void shouldRejectInvalidEpoch(long epoch) {

        assertThrows(
                IllegalArgumentException.class,
                () -> withEpoch(epoch)
        );
    }

    // ========================================================
    // E. Payload contract validation
    // ========================================================

    @Test
    void shouldAcceptEmptyObjectPayload() {

        assertTrue(
                withPayload(mapper.createObjectNode())
                        .payload()
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectNullPayload() {

        assertThrows(
                IllegalArgumentException.class,
                () -> withPayload(null)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "null",
            "[]",
            "1",
            "1.5",
            "true",
            "\"message\""
    })
    void shouldRejectNonObjectPayload(
            String json
    ) throws Exception {

        JsonNode payload =
                mapper.readTree(json);

        assertThrows(
                IllegalArgumentException.class,
                () -> withPayload(payload)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            -1,
            0,
            2,
            100,
            Integer.MAX_VALUE
    })
    void shouldRejectUnsupportedPayloadVersion(
            int version
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> withVersion(version)
        );
    }

    @Test
    void shouldAcceptSupportedPayloadVersion() {

        assertEquals(
                1,
                withVersion(1).payloadVersion()
        );
    }

    // ========================================================
    // F. Execution attempt boundaries
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "1,1",
            "1,3",
            "2,3",
            "3,3",
            "1,10",
            "10,10"
    })
    void shouldAcceptValidAttemptBoundaries(
            int attempt,
            int maximum
    ) {

        AgentCommandAssignment assignment =
                withAttempts(attempt, maximum);

        assertEquals(
                attempt,
                assignment.attemptNumber()
        );

        assertEquals(
                maximum,
                assignment.maxAttempts()
        );
    }

    @ParameterizedTest
    @CsvSource({
            "0,3",
            "-1,3",
            "4,3",
            "1,0",
            "1,-1",
            "1,11",
            "11,10",
            "1,2147483647"
    })
    void shouldRejectInvalidAttemptBoundaries(
            int attempt,
            int maximum
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> withAttempts(attempt, maximum)
        );
    }

    // ========================================================
    // G. Lease token validation
    // ========================================================

    @Test
    void shouldAcceptCanonicalLeaseToken() {

        assertTrue(
                LEASE_TOKEN.equals(
                        withToken(LEASE_TOKEN).leaseToken()
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            "+++++++++++++++++++++++++++++++++++++++++++"
    })
    void shouldRejectInvalidLeaseToken(
            String token
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> withToken(token)
        );
    }

    // ========================================================
    // H. Timestamp validation
    // ========================================================

    @Test
    void shouldAllowLeaseDeadlineEqualToCommandDeadline() {

        AgentCommandAssignment assignment =
                withTimestamps(
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        LEASE_EXPIRES_AT
                );

        assertEquals(
                assignment.leaseExpiresAt(),
                assignment.commandExpiresAt()
        );
    }

    @Test
    void shouldRejectLeaseDeadlineEqualToClaimTime() {

        assertThrows(
                IllegalArgumentException.class,
                () -> withTimestamps(
                        CLAIMED_AT,
                        CLAIMED_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectLeaseDeadlineBeforeClaimTime() {

        assertThrows(
                IllegalArgumentException.class,
                () -> withTimestamps(
                        CLAIMED_AT,
                        CLAIMED_AT.minusSeconds(1),
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectLeaseBeyondCommandDeadline() {

        assertThrows(
                IllegalArgumentException.class,
                () -> withTimestamps(
                        CLAIMED_AT,
                        COMMAND_EXPIRES_AT.plusSeconds(1),
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectSubMicrosecondClaimTimestamp() {

        assertThrows(
                IllegalArgumentException.class,
                () -> withTimestamps(
                        CLAIMED_AT.plusNanos(1),
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectSubMicrosecondLeaseTimestamp() {

        assertThrows(
                IllegalArgumentException.class,
                () -> withTimestamps(
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT.plusNanos(1),
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectSubMicrosecondCommandTimestamp() {

        assertThrows(
                IllegalArgumentException.class,
                () -> withTimestamps(
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT.plusNanos(1)
                )
        );
    }

    @Test
    void shouldPreserveMicrosecondPrecision() {

        Instant preciseClaim =
                CLAIMED_AT.plusNanos(123000);

        Instant preciseLease =
                LEASE_EXPIRES_AT.plusNanos(456000);

        Instant preciseDeadline =
                COMMAND_EXPIRES_AT.plusNanos(789000);

        AgentCommandAssignment assignment =
                withTimestamps(
                        preciseClaim,
                        preciseLease,
                        preciseDeadline
                );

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
    void shouldRejectMissingClaimTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> withTimestamps(
                        null,
                        LEASE_EXPIRES_AT,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectMissingLeaseTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> withTimestamps(
                        CLAIMED_AT,
                        null,
                        COMMAND_EXPIRES_AT
                )
        );
    }

    @Test
    void shouldRejectMissingCommandDeadline() {

        assertThrows(
                NullPointerException.class,
                () -> withTimestamps(
                        CLAIMED_AT,
                        LEASE_EXPIRES_AT,
                        null
                )
        );
    }

    // ========================================================
    // I. Defensive payload copying
    // ========================================================

    @Test
    void shouldDefensivelyCopyConstructorPayload() {

        ObjectNode original = validPayload();

        AgentCommandAssignment assignment =
                withPayload(original);

        original.put(
                "message",
                "Modified after construction"
        );

        assertEquals(
                "Test command",
                assignment.payload()
                        .get("message")
                        .asText()
        );
    }

    @Test
    void shouldDefensivelyCopyAccessorPayload() {

        AgentCommandAssignment assignment =
                validAssignment();

        ObjectNode returned =
                (ObjectNode) assignment.payload();

        returned.put(
                "message",
                "Modified accessor payload"
        );

        assertEquals(
                "Test command",
                assignment.payload()
                        .get("message")
                        .asText()
        );
    }

    @Test
    void shouldDefensivelyCopyNestedPayloadObjects() {

        ObjectNode payload =
                mapper.createObjectNode();

        payload.putObject("nested")
                .put("value", "original");

        AgentCommandAssignment assignment =
                withPayload(payload);

        ((ObjectNode) payload.get("nested"))
                .put("value", "modified");

        assertEquals(
                "original",
                assignment.payload()
                        .path("nested")
                        .path("value")
                        .asText()
        );
    }

    @Test
    void shouldReturnIndependentPayloadCopies() {

        AgentCommandAssignment assignment =
                validAssignment();

        JsonNode first = assignment.payload();

        JsonNode second = assignment.payload();

        assertNotSame(first, second);

        assertEquals(first, second);
    }

    // ========================================================
    // J. Assignment identity matching
    // ========================================================

    @Test
    void shouldMatchCorrectNodeAndEpoch() {

        assertTrue(
                validAssignment()
                        .matchesIdentity(NODE_ID, 1L)
        );
    }

    @Test
    void shouldRejectDifferentNodeIdentity() {

        assertFalse(
                validAssignment()
                        .matchesIdentity(
                                UUID.randomUUID(),
                                1L
                        )
        );
    }

    @Test
    void shouldRejectDifferentRegistrationEpoch() {

        assertFalse(
                validAssignment()
                        .matchesIdentity(NODE_ID, 2L)
        );
    }

    @Test
    void shouldRejectNullExpectedNodeIdentity() {

        assertFalse(
                validAssignment()
                        .matchesIdentity(null, 1L)
        );
    }

    @Test
    void shouldRejectNonPositiveExpectedEpoch() {

        assertFalse(
                validAssignment()
                        .matchesIdentity(NODE_ID, 0L)
        );
    }

    // ========================================================
    // K. Execution lease time boundaries
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "-1,false",
            "0,true",
            "1,true",
            "15,true",
            "29,true",
            "30,false",
            "31,false",
            "300,false"
    })
    void shouldEvaluateLeaseWindowCorrectly(
            long secondsAfterClaim,
            boolean expected
    ) {

        Instant timestamp =
                CLAIMED_AT.plusSeconds(
                        secondsAfterClaim
                );

        assertEquals(
                expected,
                validAssignment()
                        .hasValidLeaseAt(timestamp)
        );
    }

    @Test
    void shouldAcceptOneNanosecondBeforeLeaseExpiration() {

        assertTrue(
                validAssignment()
                        .hasValidLeaseAt(
                                LEASE_EXPIRES_AT.minusNanos(1)
                        )
        );
    }

    @Test
    void shouldRejectOneNanosecondBeforeClaim() {

        assertFalse(
                validAssignment()
                        .hasValidLeaseAt(
                                CLAIMED_AT.minusNanos(1)
                        )
        );
    }

    @ParameterizedTest
    @CsvSource({
            "0,false",
            "29,false",
            "30,true",
            "31,true",
            "300,true"
    })
    void shouldEvaluateLeaseExpirationCorrectly(
            long secondsAfterClaim,
            boolean expected
    ) {

        assertEquals(
                expected,
                validAssignment()
                        .isLeaseExpiredAt(
                                CLAIMED_AT.plusSeconds(
                                        secondsAfterClaim
                                )
                        )
        );
    }

    @ParameterizedTest
    @CsvSource({
            "0,false",
            "30,false",
            "299,false",
            "300,true",
            "301,true"
    })
    void shouldEvaluateCommandExpirationCorrectly(
            long secondsAfterClaim,
            boolean expected
    ) {

        assertEquals(
                expected,
                validAssignment()
                        .isCommandExpiredAt(
                                CLAIMED_AT.plusSeconds(
                                        secondsAfterClaim
                                )
                        )
        );
    }

    @Test
    void shouldRejectNullLeaseValidationTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> validAssignment()
                        .hasValidLeaseAt(null)
        );
    }

    @Test
    void shouldRejectNullLeaseExpirationTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> validAssignment()
                        .isLeaseExpiredAt(null)
        );
    }

    @Test
    void shouldRejectNullCommandExpirationTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> validAssignment()
                        .isCommandExpiredAt(null)
        );
    }

    // ========================================================
    // L. Sensitive diagnostic output
    // ========================================================

    @Test
    void shouldRedactLeaseTokenFromDiagnosticOutput() {

        String diagnostic =
                validAssignment().toString();

        assertFalse(
                diagnostic.contains(LEASE_TOKEN)
        );

        assertTrue(
                diagnostic.contains(
                        "leaseToken=[REDACTED]"
                )
        );
    }

    @Test
    void shouldRedactPayloadFromDiagnosticOutput() {

        String diagnostic =
                validAssignment().toString();

        assertFalse(
                diagnostic.contains("Test command")
        );

        assertTrue(
                diagnostic.contains(
                        "payload=[REDACTED]"
                )
        );
    }

    @Test
    void shouldPreserveSafeDiagnosticIdentifiers() {

        String diagnostic =
                validAssignment().toString();

        assertTrue(
                diagnostic.contains(
                        COMMAND_ID.toString()
                )
        );

        assertTrue(
                diagnostic.contains(
                        ATTEMPT_ID.toString()
                )
        );

        assertTrue(
                diagnostic.contains(
                        NODE_ID.toString()
                )
        );

        assertTrue(
                diagnostic.contains("NO_OP")
        );
    }
}