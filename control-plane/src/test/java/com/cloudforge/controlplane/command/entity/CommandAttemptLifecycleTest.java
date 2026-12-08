package com.cloudforge.controlplane.command.entity;

import com.cloudforge.common.command.CommandLimits;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandAttemptLifecycleTest {

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final Instant NOW =
            Instant.parse("2026-12-08T09:00:00.123456Z");

    private static final Instant LEASE_EXPIRY =
            NOW.plusSeconds(30);

    private static final String LEASE_HASH =
            "a".repeat(64);

    // ========================================================
    // Test fixtures
    // ========================================================

    private CommandAttempt newAttempt() {

        return CommandAttempt.createClaimed(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                1L,
                LEASE_HASH,
                NOW,
                LEASE_EXPIRY
        );
    }

    private ObjectNode successResult() {

        return MAPPER.createObjectNode()
                .put("acknowledged", true);
    }

    private ObjectNode failureResult() {

        return MAPPER.createObjectNode()
                .put("acknowledged", false);
    }

    // ========================================================
    // A. Successful execution
    // ========================================================

    @Test
    void shouldCompleteAttemptSuccessfully() {

        CommandAttempt attempt = newAttempt();

        Instant finishedAt = NOW.plusSeconds(5);

        ObjectNode result = successResult();

        attempt.markSucceeded(result, finishedAt);

        assertEquals(
                CommandAttemptStatus.SUCCEEDED,
                attempt.getStatus()
        );

        assertEquals(result, attempt.getResult());

        assertEquals(
                finishedAt,
                attempt.getFinishedAt()
        );

        assertEquals(
                finishedAt,
                attempt.getUpdatedAt()
        );

        assertNull(attempt.getErrorCode());

        assertNull(attempt.getErrorMessage());

        assertTrue(attempt.isTerminal());

        assertFalse(attempt.isActive());
    }

    @Test
    void shouldAcceptSuccessAtExactClaimTime() {

        CommandAttempt attempt = newAttempt();

        attempt.markSucceeded(successResult(), NOW);

        assertEquals(
                NOW,
                attempt.getFinishedAt()
        );
    }

    @Test
    void shouldAcceptSuccessImmediatelyBeforeExpiry() {

        CommandAttempt attempt = newAttempt();

        Instant finishedAt =
                LEASE_EXPIRY.minusNanos(1000);

        attempt.markSucceeded(
                successResult(),
                finishedAt
        );

        assertEquals(
                CommandAttemptStatus.SUCCEEDED,
                attempt.getStatus()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {30, 31, 60})
    void shouldRejectSuccessAtOrAfterExpiry(
            long seconds
    ) {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalStateException.class,
                () -> attempt.markSucceeded(
                        successResult(),
                        NOW.plusSeconds(seconds)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldRejectNullSuccessResult() {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markSucceeded(
                        null,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[]",
            "\"text\"",
            "123",
            "true",
            "null"
    })
    void shouldRejectNonObjectSuccessResult(
            String json
    ) throws Exception {

        CommandAttempt attempt = newAttempt();

        JsonNode result = MAPPER.readTree(json);

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markSucceeded(
                        result,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldDefensivelyCopySuccessfulResult() {

        CommandAttempt attempt = newAttempt();

        ObjectNode result = successResult();

        attempt.markSucceeded(
                result,
                NOW.plusSeconds(5)
        );

        result.put("acknowledged", false);

        assertTrue(
                attempt.getResult()
                        .get("acknowledged")
                        .asBoolean()
        );

        ObjectNode returnedResult =
                (ObjectNode) attempt.getResult();

        returnedResult.put("acknowledged", false);

        assertTrue(
                attempt.getResult()
                        .get("acknowledged")
                        .asBoolean()
        );
    }

    // ========================================================
    // B. Definitive execution failure
    // ========================================================

    @Test
    void shouldCompleteAttemptWithFailure() {

        CommandAttempt attempt = newAttempt();

        Instant finishedAt = NOW.plusSeconds(5);

        ObjectNode result = failureResult();

        attempt.markFailed(
                "EXECUTION_FAILED",
                "Execution could not complete",
                result,
                finishedAt
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                attempt.getStatus()
        );

        assertEquals(
                "EXECUTION_FAILED",
                attempt.getErrorCode()
        );

        assertEquals(
                "Execution could not complete",
                attempt.getErrorMessage()
        );

        assertEquals(result, attempt.getResult());

        assertEquals(
                finishedAt,
                attempt.getFinishedAt()
        );

        assertEquals(
                finishedAt,
                attempt.getUpdatedAt()
        );

        assertTrue(attempt.isTerminal());

        assertFalse(attempt.isActive());
    }

    @Test
    void shouldAllowFailureWithoutResult() {

        CommandAttempt attempt = newAttempt();

        attempt.markFailed(
                "EXECUTION_FAILED",
                "Execution failed",
                null,
                NOW.plusSeconds(5)
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                attempt.getStatus()
        );

        assertNull(attempt.getResult());
    }

    @Test
    void shouldAllowFailureWithoutErrorMessage() {

        CommandAttempt attempt = newAttempt();

        attempt.markFailed(
                "EXECUTION_FAILED",
                null,
                null,
                NOW.plusSeconds(5)
        );

        assertEquals(
                CommandAttemptStatus.FAILED,
                attempt.getStatus()
        );

        assertNull(attempt.getErrorMessage());
    }

    @Test
    void shouldTrimErrorCodeAndMessage() {

        CommandAttempt attempt = newAttempt();

        attempt.markFailed(
                "  EXECUTION_FAILED  ",
                "  Execution failed  ",
                null,
                NOW.plusSeconds(5)
        );

        assertEquals(
                "EXECUTION_FAILED",
                attempt.getErrorCode()
        );

        assertEquals(
                "Execution failed",
                attempt.getErrorMessage()
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t"})
    void shouldRejectMissingOrBlankErrorCode(
            String code
    ) {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markFailed(
                        code,
                        "Execution failed",
                        null,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldAcceptMaximumErrorCodeLength() {

        CommandAttempt attempt = newAttempt();

        String code = "E".repeat(
                CommandLimits.MAX_ERROR_CODE_LENGTH
        );

        attempt.markFailed(
                code,
                null,
                null,
                NOW.plusSeconds(5)
        );

        assertEquals(code, attempt.getErrorCode());
    }

    @Test
    void shouldRejectOversizedErrorCode() {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        String code = "E".repeat(
                CommandLimits.MAX_ERROR_CODE_LENGTH + 1
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markFailed(
                        code,
                        null,
                        null,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldAcceptMaximumErrorMessageLength() {

        CommandAttempt attempt = newAttempt();

        String message = "M".repeat(
                CommandLimits.MAX_ERROR_MESSAGE_LENGTH
        );

        attempt.markFailed(
                "EXECUTION_FAILED",
                message,
                null,
                NOW.plusSeconds(5)
        );

        assertEquals(
                message,
                attempt.getErrorMessage()
        );
    }

    @Test
    void shouldRejectOversizedErrorMessage() {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        String message = "M".repeat(
                CommandLimits.MAX_ERROR_MESSAGE_LENGTH + 1
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markFailed(
                        "EXECUTION_FAILED",
                        message,
                        null,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "   ", "\t"})
    void shouldRejectBlankErrorMessage(
            String message
    ) {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markFailed(
                        "EXECUTION_FAILED",
                        message,
                        null,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ERROR\nCODE",
            "ERROR\tCODE",
            "ERROR\rCODE",
            "ERROR\0CODE"
    })
    void shouldRejectEmbeddedControlCharactersInCode(
            String code
    ) {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markFailed(
                        code,
                        null,
                        null,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Execution\nfailed",
            "Execution\tfailed",
            "Execution\rfailed",
            "Execution\0failed"
    })
    void shouldRejectEmbeddedControlCharactersInMessage(
            String message
    ) {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markFailed(
                        "EXECUTION_FAILED",
                        message,
                        null,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[]",
            "\"text\"",
            "123",
            "false",
            "null"
    })
    void shouldRejectNonObjectFailureResult(
            String json
    ) throws Exception {

        CommandAttempt attempt = newAttempt();

        JsonNode result = MAPPER.readTree(json);

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markFailed(
                        "EXECUTION_FAILED",
                        null,
                        result,
                        NOW.plusSeconds(5)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldDefensivelyCopyFailureResult() {

        CommandAttempt attempt = newAttempt();

        ObjectNode result = failureResult();

        attempt.markFailed(
                "EXECUTION_FAILED",
                null,
                result,
                NOW.plusSeconds(5)
        );

        result.put("acknowledged", true);

        assertFalse(
                attempt.getResult()
                        .get("acknowledged")
                        .asBoolean()
        );

        ObjectNode returnedResult =
                (ObjectNode) attempt.getResult();

        returnedResult.put("acknowledged", true);

        assertFalse(
                attempt.getResult()
                        .get("acknowledged")
                        .asBoolean()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {30, 31, 60})
    void shouldRejectFailureAtOrAfterExpiry(
            long seconds
    ) {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalStateException.class,
                () -> attempt.markFailed(
                        "EXECUTION_FAILED",
                        null,
                        null,
                        NOW.plusSeconds(seconds)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    // ========================================================
    // C. Lease expiration
    // ========================================================

    @Test
    void shouldExpireLeaseAtExactDeadline() {

        CommandAttempt attempt = newAttempt();

        attempt.markLeaseExpired(LEASE_EXPIRY);

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                attempt.getStatus()
        );

        assertEquals(
                LEASE_EXPIRY,
                attempt.getFinishedAt()
        );

        assertEquals(
                LEASE_EXPIRY,
                attempt.getUpdatedAt()
        );

        assertEquals(
                "LEASE_EXPIRED",
                attempt.getErrorCode()
        );

        assertEquals(
                "Execution lease deadline reached",
                attempt.getErrorMessage()
        );

        assertNull(attempt.getResult());

        assertTrue(attempt.isTerminal());

        assertFalse(attempt.isActive());
    }

    @Test
    void shouldExpireLeaseAfterDeadline() {

        CommandAttempt attempt = newAttempt();

        Instant time = LEASE_EXPIRY.plusSeconds(10);

        attempt.markLeaseExpired(time);

        assertEquals(
                CommandAttemptStatus.LEASE_EXPIRED,
                attempt.getStatus()
        );

        assertEquals(time, attempt.getFinishedAt());
    }

    @Test
    void shouldRejectPrematureLeaseExpiration() {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalStateException.class,
                () -> attempt.markLeaseExpired(
                        LEASE_EXPIRY.minusNanos(1000)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldRejectRepeatedLeaseExpiration() {

        CommandAttempt attempt = newAttempt();

        attempt.markLeaseExpired(LEASE_EXPIRY);

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalStateException.class,
                () -> attempt.markLeaseExpired(
                        LEASE_EXPIRY.plusSeconds(1)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    // ========================================================
    // D. Cancellation
    // ========================================================

    @Test
    void shouldCancelActiveAttempt() {

        CommandAttempt attempt = newAttempt();

        Instant time = NOW.plusSeconds(5);

        attempt.cancel(time);

        assertEquals(
                CommandAttemptStatus.CANCELLED,
                attempt.getStatus()
        );

        assertEquals(time, attempt.getFinishedAt());

        assertEquals(time, attempt.getUpdatedAt());

        assertEquals(
                "ATTEMPT_CANCELLED",
                attempt.getErrorCode()
        );

        assertNull(attempt.getResult());

        assertNull(attempt.getErrorMessage());

        assertTrue(attempt.isTerminal());

        assertFalse(attempt.isActive());
    }

    @Test
    void shouldCancelImmediatelyBeforeExpiry() {

        CommandAttempt attempt = newAttempt();

        attempt.cancel(
                LEASE_EXPIRY.minusNanos(1000)
        );

        assertEquals(
                CommandAttemptStatus.CANCELLED,
                attempt.getStatus()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {30, 31, 60})
    void shouldRejectCancellationAtOrAfterExpiry(
            long seconds
    ) {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalStateException.class,
                () -> attempt.cancel(
                        NOW.plusSeconds(seconds)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    // ========================================================
    // E. Terminal state immutability
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {
                    "SUCCEEDED",
                    "FAILED",
                    "LEASE_EXPIRED",
                    "CANCELLED"
            }
    )
    void shouldRejectEveryMutationOfTerminalAttempt(
            CommandAttemptStatus terminalStatus
    ) {

        CommandAttempt attempt = newAttempt();

        Instant time = NOW.plusSeconds(5);

        switch (terminalStatus) {

            case SUCCEEDED ->
                    attempt.markSucceeded(
                            successResult(),
                            time
                    );

            case FAILED ->
                    attempt.markFailed(
                            "EXECUTION_FAILED",
                            null,
                            null,
                            time
                    );

            case LEASE_EXPIRED ->
                    attempt.markLeaseExpired(
                            LEASE_EXPIRY
                    );

            case CANCELLED ->
                    attempt.cancel(time);

            default ->
                    throw new IllegalArgumentException(
                            "Expected terminal status"
                    );
        }

        Snapshot before = snapshot(attempt);

        Instant later =
                LEASE_EXPIRY.plusSeconds(10);

        assertThrows(
                IllegalStateException.class,
                () -> attempt.markSucceeded(
                        successResult(),
                        later
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> attempt.markFailed(
                        "ANOTHER_FAILURE",
                        null,
                        null,
                        later
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> attempt.markLeaseExpired(later)
        );

        assertThrows(
                IllegalStateException.class,
                () -> attempt.cancel(later)
        );

        assertEquals(before, snapshot(attempt));
    }

    // ========================================================
    // F. Timestamp validation
    // ========================================================

    @Test
    void shouldRejectSuccessBeforeClaimTime() {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markSucceeded(
                        successResult(),
                        NOW.minusSeconds(1)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldRejectFailureBeforeClaimTime() {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markFailed(
                        "EXECUTION_FAILED",
                        null,
                        null,
                        NOW.minusSeconds(1)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldRejectExpirationBeforeClaimTime() {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.markLeaseExpired(
                        NOW.minusSeconds(1)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldRejectCancellationBeforeClaimTime() {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                IllegalArgumentException.class,
                () -> attempt.cancel(
                        NOW.minusSeconds(1)
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldRejectNullTransitionTimestamp() {

        CommandAttempt attempt = newAttempt();

        Snapshot before = snapshot(attempt);

        assertThrows(
                NullPointerException.class,
                () -> attempt.markSucceeded(
                        successResult(),
                        null
                )
        );

        assertEquals(before, snapshot(attempt));
    }

    @Test
    void shouldNormalizeCompletionToMicroseconds() {

        CommandAttempt attempt = newAttempt();

        attempt.markSucceeded(
                successResult(),
                NOW.plusSeconds(5).plusNanos(999)
        );

        assertEquals(
                NOW.plusSeconds(5),
                attempt.getFinishedAt()
        );

        assertEquals(
                NOW.plusSeconds(5),
                attempt.getUpdatedAt()
        );
    }

    // ========================================================
    // G. Immutable attempt metadata
    // ========================================================

    @Test
    void shouldPreserveAttemptIdentityAndLeaseMetadata() {

        CommandAttempt attempt = newAttempt();

        UUID id = attempt.getId();

        UUID commandId = attempt.getCommandId();

        int attemptNumber =
                attempt.getAttemptNumber();

        long epoch =
                attempt.getRegistrationEpoch();

        String hash =
                attempt.getLeaseTokenHash();

        Instant claimedAt =
                attempt.getClaimedAt();

        Instant expiresAt =
                attempt.getLeaseExpiresAt();

        attempt.markSucceeded(
                successResult(),
                NOW.plusSeconds(5)
        );

        assertEquals(id, attempt.getId());

        assertEquals(
                commandId,
                attempt.getCommandId()
        );

        assertEquals(
                attemptNumber,
                attempt.getAttemptNumber()
        );

        assertEquals(
                epoch,
                attempt.getRegistrationEpoch()
        );

        assertEquals(
                hash,
                attempt.getLeaseTokenHash()
        );

        assertEquals(
                claimedAt,
                attempt.getClaimedAt()
        );

        assertEquals(
                expiresAt,
                attempt.getLeaseExpiresAt()
        );
    }

    @Test
    void shouldNotManuallyIncrementJpaVersion() {

        CommandAttempt attempt = newAttempt();

        long initialVersion = attempt.getVersion();

        attempt.markSucceeded(
                successResult(),
                NOW.plusSeconds(5)
        );

        assertEquals(
                initialVersion,
                attempt.getVersion()
        );
    }

    // ========================================================
    // H. Entity snapshot
    // ========================================================

    private static Snapshot snapshot(
            CommandAttempt attempt
    ) {

        return new Snapshot(
                attempt.getStatus(),
                attempt.getResult(),
                attempt.getErrorCode(),
                attempt.getErrorMessage(),
                attempt.getFinishedAt(),
                attempt.getUpdatedAt(),
                attempt.getVersion()
        );
    }

    private record Snapshot(
            CommandAttemptStatus status,
            JsonNode result,
            String errorCode,
            String errorMessage,
            Instant finishedAt,
            Instant updatedAt,
            long version
    ) {
    }
}