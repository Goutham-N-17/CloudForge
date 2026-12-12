package com.cloudforge.controlplane.command.database;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;

import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectionReason;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(CommandResultTestClock.TestClockConfiguration.class)
class CommandResultAuthorizationIntegrationTest
        extends CommandResultDatabaseTestSupport {

    // ========================================================
    // A. Request helpers
    // ========================================================

    private CommandResultRequest modifiedRequest(
            ClaimedFixture fixture,
            UUID attemptId,
            long registrationEpoch,
            String leaseToken) {

        return new CommandResultRequest(
                attemptId,
                registrationEpoch,
                leaseToken,
                CommandAttemptStatus.SUCCEEDED,
                objectMapper.createObjectNode()
                        .put("acknowledged", true),
                null,
                null);
    }

    private void assertRejected(
            CommandResultRejectionReason reason,
            Runnable operation) {

        var exception = assertThrows(
                CommandResultRejectedException.class,
                operation::run);

        assertEquals(
                reason,
                exception.reason());
    }

    private void assertAuthenticationRejected(
            Runnable operation) {

        assertThrows(
                AuthenticationException.class,
                operation::run);
    }

    // ========================================================
    // B. Persisted state protection
    // ========================================================

    private void assertUnchanged(
            ClaimedFixture fixture,
            long commandVersion,
            long attemptVersion) {

        var command = loadCommand(fixture.commandId());

        var attempt = loadAttempt(fixture.attemptId());

        assertAll(
                () -> assertEquals(
                        CommandStatus.CLAIMED,
                        command.getStatus()),

                () -> assertEquals(
                        CommandAttemptStatus.CLAIMED,
                        attempt.getStatus()),

                () -> assertEquals(
                        commandVersion,
                        command.getVersion()),

                () -> assertEquals(
                        attemptVersion,
                        attempt.getVersion()),

                () -> assertNull(
                        command.getCompletedAt()),

                () -> assertNull(
                        attempt.getFinishedAt()),

                () -> assertNull(
                        attempt.getResult()),

                () -> assertNull(
                        attempt.getErrorCode()),

                () -> assertNull(
                        attempt.getErrorMessage()),

                () -> assertEquals(
                        1L,
                        countAttempts(fixture.commandId())));
    }

    private void rejectWithoutMutation(
            ClaimedFixture fixture,
            Runnable operation) {

        long commandVersion = loadCommand(fixture.commandId())
                .getVersion();

        long attemptVersion = loadAttempt(fixture.attemptId())
                .getVersion();

        operation.run();

        assertUnchanged(
                fixture,
                commandVersion,
                attemptVersion);
    }

    // ========================================================
    // C. Invalid credentials — 5 tests
    // ========================================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t",
            "invalid-credential"
    })
    void shouldRejectMissingOrMalformedCredentials(
            String credential) {

        ClaimedFixture fixture = createClaimedCommand();

        rejectWithoutMutation(
                fixture,
                () -> assertAuthenticationRejected(
                        () -> resultService.reportResult(
                                fixture.node().nodeId(),
                                fixture.commandId(),
                                credential,
                                successRequest(fixture))));
    }

    // ========================================================
    // D. Incorrect credentials — 2 tests
    // ========================================================

    @Test
    void shouldRejectUnknownCredential() {

        ClaimedFixture fixture = createClaimedCommand();

        String unknownCredential = leaseTokenService.generate().rawToken();

        rejectWithoutMutation(
                fixture,
                () -> assertAuthenticationRejected(
                        () -> resultService.reportResult(
                                fixture.node().nodeId(),
                                fixture.commandId(),
                                unknownCredential,
                                successRequest(fixture))));
    }

    @Test
    void shouldRejectCredentialBelongingToAnotherNode() {

        ClaimedFixture fixture = createClaimedCommand();

        NodeFixture secondary = createNode(true);

        rejectWithoutMutation(
                fixture,

                () -> assertThrows(
                        NodeAccessDeniedException.class,

                        () -> resultService.reportResult(
                                fixture.node().nodeId(),
                                fixture.commandId(),
                                secondary.rawCredential(),
                                successRequest(fixture))));
    }

    // ========================================================
    // E. Unknown node — 1 test
    // ========================================================

    @Test
    void shouldRejectUnknownNode() {

        ClaimedFixture fixture = createClaimedCommand();

        rejectWithoutMutation(
                fixture,
                () -> assertAuthenticationRejected(
                        () -> resultService.reportResult(
                                UUID.randomUUID(),
                                fixture.commandId(),
                                fixture.node().rawCredential(),
                                successRequest(fixture))));
    }

    // ========================================================
    // F. Command ownership — 1 test
    // ========================================================

    @Test
    void shouldRejectAuthenticatedForeignNode() {

        ClaimedFixture fixture = createClaimedCommand();

        NodeFixture secondary = createNode(true);

        CommandResultRequest request = modifiedRequest(
                fixture,
                fixture.attemptId(),
                secondary.registrationEpoch(),
                fixture.leaseToken());

        rejectWithoutMutation(
                fixture,
                () -> assertRejected(
                        CommandResultRejectionReason.COMMAND_OWNERSHIP_MISMATCH,

                        () -> resultService.reportResult(
                                secondary.nodeId(),
                                fixture.commandId(),
                                secondary.rawCredential(),
                                request)));
    }

    // ========================================================
    // G. Unknown command — 1 test
    // ========================================================

    @Test
    void shouldRejectUnknownCommand() {

        ClaimedFixture fixture = createClaimedCommand();

        rejectWithoutMutation(
                fixture,
                () -> assertRejected(
                        CommandResultRejectionReason.COMMAND_NOT_FOUND,

                        () -> resultService.reportResult(
                                fixture.node().nodeId(),
                                UUID.randomUUID(),
                                fixture.node().rawCredential(),
                                successRequest(fixture))));
    }

    // ========================================================
    // H. Invalid attempt identity — 2 tests
    // ========================================================

    @Test
    void shouldRejectUnknownAttempt() {

        ClaimedFixture fixture = createClaimedCommand();

        var request = modifiedRequest(
                fixture,
                UUID.randomUUID(),
                fixture.node().registrationEpoch(),
                fixture.leaseToken());

        rejectWithoutMutation(
                fixture,
                () -> assertRejected(
                        CommandResultRejectionReason.ATTEMPT_NOT_FOUND,

                        () -> report(fixture, request)));
    }

    @Test
    void shouldRejectAttemptBelongingToAnotherCommand() {

        ClaimedFixture primary = createClaimedCommand();

        ClaimedFixture secondary = createClaimedCommand(
                createNode(true),
                Duration.ofSeconds(30));

        var request = modifiedRequest(
                primary,
                secondary.attemptId(),
                primary.node().registrationEpoch(),
                secondary.leaseToken());

        rejectWithoutMutation(
                secondary,
                () -> rejectWithoutMutation(
                        primary,
                        () -> assertRejected(
                                CommandResultRejectionReason.ATTEMPT_NOT_FOUND,

                                () -> report(primary, request))));
    }

    // ========================================================
    // I. Invalid execution lease token — 2 tests
    // ========================================================

    @Test
    void shouldRejectIncorrectLeaseToken() {

        ClaimedFixture fixture = createClaimedCommand();

        var request = modifiedRequest(
                fixture,
                fixture.attemptId(),
                fixture.node().registrationEpoch(),
                leaseTokenService.generate().rawToken());

        rejectWithoutMutation(
                fixture,
                () -> assertRejected(
                        CommandResultRejectionReason.INVALID_LEASE_TOKEN,

                        () -> report(fixture, request)));
    }

    @Test
    void shouldRejectLeaseTokenFromAnotherExecution() {

        ClaimedFixture primary = createClaimedCommand();

        ClaimedFixture secondary = createClaimedCommand(
                createNode(true),
                Duration.ofSeconds(30));

        var request = modifiedRequest(
                primary,
                primary.attemptId(),
                primary.node().registrationEpoch(),
                secondary.leaseToken());

        rejectWithoutMutation(
                secondary,
                () -> rejectWithoutMutation(
                        primary,
                        () -> assertRejected(
                                CommandResultRejectionReason.INVALID_LEASE_TOKEN,

                                () -> report(primary, request))));
    }

    // ========================================================
    // J. Registration epoch mismatch — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = { 1L, 10L })
    void shouldRejectFutureRegistrationEpoch(
            long epochDifference) {

        ClaimedFixture fixture = createClaimedCommand();

        var request = modifiedRequest(
                fixture,
                fixture.attemptId(),
                fixture.node().registrationEpoch()
                        + epochDifference,
                fixture.leaseToken());

        rejectWithoutMutation(
                fixture,
                () -> assertRejected(
                        CommandResultRejectionReason.REGISTRATION_EPOCH_MISMATCH,

                        () -> report(fixture, request)));
    }

    // ========================================================
    // K. Replay authorization — 3 tests
    // ========================================================

    @Test
    void shouldRequireValidCredentialForReplay() {

        ClaimedFixture fixture = createClaimedCommand();

        var request = successRequest(fixture);

        var original = report(fixture, request);

        assertAuthenticationRejected(
                () -> resultService.reportResult(
                        fixture.node().nodeId(),
                        fixture.commandId(),
                        "invalid-credential",
                        request));

        var replay = report(fixture, request);

        assertTrue(replay.idempotentReplay());

        assertEquals(
                original.finishedAt(),
                replay.finishedAt());
    }

    @Test
    void shouldRequireValidLeaseTokenForReplay() {

        ClaimedFixture fixture = createClaimedCommand();

        var original = report(
                fixture,
                successRequest(fixture));

        long commandVersion = loadCommand(fixture.commandId())
                .getVersion();

        long attemptVersion = loadAttempt(fixture.attemptId())
                .getVersion();

        var invalidRequest = modifiedRequest(
                fixture,
                fixture.attemptId(),
                fixture.node().registrationEpoch(),
                leaseTokenService.generate().rawToken());

        assertRejected(
                CommandResultRejectionReason.INVALID_LEASE_TOKEN,

                () -> report(fixture, invalidRequest));

        assertEquals(
                commandVersion,
                loadCommand(fixture.commandId())
                        .getVersion());

        assertEquals(
                attemptVersion,
                loadAttempt(fixture.attemptId())
                        .getVersion());

        var replay = report(
                fixture,
                successRequest(fixture));

        assertTrue(replay.idempotentReplay());

        assertEquals(
                original.finishedAt(),
                replay.finishedAt());
    }

    @Test
    void shouldRequireMatchingRegistrationEpochForReplay() {

        ClaimedFixture fixture = createClaimedCommand();

        var original = report(
                fixture,
                successRequest(fixture));

        var invalidRequest = modifiedRequest(
                fixture,
                fixture.attemptId(),
                fixture.node().registrationEpoch() + 1,
                fixture.leaseToken());

        assertRejected(
                CommandResultRejectionReason.REGISTRATION_EPOCH_MISMATCH,

                () -> report(fixture, invalidRequest));

        var replay = report(
                fixture,
                successRequest(fixture));

        assertTrue(replay.idempotentReplay());

        assertEquals(
                original.finishedAt(),
                replay.finishedAt());
    }

    // ========================================================
    // L. Recovery after rejected submission — 1 test
    // ========================================================

    @Test
    void shouldAcceptValidResultAfterUnauthorizedSubmission() {

        ClaimedFixture fixture = createClaimedCommand();

        var invalidRequest = modifiedRequest(
                fixture,
                fixture.attemptId(),
                fixture.node().registrationEpoch(),
                leaseTokenService.generate().rawToken());

        rejectWithoutMutation(
                fixture,
                () -> assertRejected(
                        CommandResultRejectionReason.INVALID_LEASE_TOKEN,

                        () -> report(fixture, invalidRequest)));

        clock.advance(Duration.ofSeconds(5));

        var response = report(
                fixture,
                successRequest(fixture));

        assertAll(
                () -> assertTrue(
                        response.isNewlyAccepted()),

                () -> assertTrue(
                        response.isSucceeded()),

                () -> assertEquals(
                        CommandStatus.SUCCEEDED,
                        loadCommand(fixture.commandId())
                                .getStatus()),

                () -> assertEquals(
                        CommandAttemptStatus.SUCCEEDED,
                        loadAttempt(fixture.attemptId())
                                .getStatus()));
    }
}