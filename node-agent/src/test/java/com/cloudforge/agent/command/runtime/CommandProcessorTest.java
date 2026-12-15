package com.cloudforge.agent.command.runtime;

import com.cloudforge.agent.client.ControlPlaneClient;

import com.cloudforge.agent.command.CommandClaimException;
import com.cloudforge.agent.command.CommandClaimFailureReason;
import com.cloudforge.agent.command.CommandResultException;
import com.cloudforge.agent.command.CommandResultFailureReason;

import com.cloudforge.agent.command.execution.CommandDispatcher;
import com.cloudforge.agent.command.execution.CommandExecutor;
import com.cloudforge.agent.command.execution.CommandExecutionEligibility;
import com.cloudforge.agent.command.execution.CommandExecutionIneligibilityException;
import com.cloudforge.agent.command.execution.CommandExecutionIneligibilityReason;
import com.cloudforge.agent.command.execution.CommandExecutionOutcome;

import com.cloudforge.agent.dto.AgentCommandAssignment;
import com.cloudforge.agent.dto.AgentCommandClaimRequest;
import com.cloudforge.agent.dto.AgentCommandResultRequest;
import com.cloudforge.agent.dto.AgentCommandResultResponse;

import com.cloudforge.agent.identity.AgentIdentity;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.net.URI;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

import static org.mockito.Mockito.*;


class CommandProcessorTest {

    // ========================================================
    // A. Deterministic fixture constants
    // ========================================================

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

    private static final UUID OTHER_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440003"
            );

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final long EPOCH = 1L;

    private static final Instant NOW =
            Instant.parse("2026-12-12T10:00:05Z");

    // ========================================================
    // B. Test dependencies
    // ========================================================

    private ControlPlaneClient client;

    private CommandExecutor executor;

    private CommandExecutionEligibility eligibility;

    private CommandDispatcher dispatcher;

    private CommandPollingLoop.Sleeper sleeper;

    private CommandProcessor processor;

    private AgentIdentity identity;

    private AgentCommandAssignment assignment;

    // ========================================================
    // C. Fixture initialization
    // ========================================================

    @BeforeEach
    void setUp() {

        client = mock(ControlPlaneClient.class);

        executor = mock(CommandExecutor.class);

        when(executor.commandType())
                .thenReturn(CommandType.NO_OP);

        dispatcher =
                new CommandDispatcher(
                        List.of(executor)
                );

        eligibility =
                new CommandExecutionEligibility(

                        Clock.fixed(
                                NOW,
                                ZoneOffset.UTC
                        ),

                        Duration.ofSeconds(2)
                );

        identity =
                new AgentIdentity(

                        1,

                        URI.create(
                                "http://127.0.0.1:8080"
                        ),

                        NODE_ID,

                        "test-node",

                        EPOCH,

                        CREDENTIAL,

                        10,

                        NOW.minusSeconds(60)
                );

        assignment = createAssignment(

                NODE_ID,

                EPOCH,

                NOW.minusSeconds(5),

                NOW.plusSeconds(25),

                NOW.plusSeconds(295)
        );

        sleeper = mock(CommandPollingLoop.Sleeper.class);

        processor =
                new CommandProcessor(
                        client,
                        eligibility,
                        dispatcher,
                        Clock.fixed(
                                NOW,
                                ZoneOffset.UTC
                        ),
                        sleeper
                );

        // Ignore executor registration interactions.

        clearInvocations(executor);
    }

    // ========================================================
    // D. Assignment and outcome fixtures
    // ========================================================

    private AgentCommandAssignment createAssignment(

            UUID nodeId,

            long registrationEpoch,

            Instant claimedAt,

            Instant leaseExpiresAt,

            Instant commandExpiresAt

    ) {

        return new AgentCommandAssignment(

                COMMAND_ID,

                ATTEMPT_ID,

                nodeId,

                registrationEpoch,

                CommandType.NO_OP,

                1,

                JsonNodeFactory.instance
                        .objectNode()
                        .put("message", "Processor test"),

                1,

                3,

                LEASE_TOKEN,

                claimedAt,

                leaseExpiresAt,

                commandExpiresAt
        );
    }

    private CommandExecutionOutcome outcome(
            boolean successful
    ) {

        if (successful) {

            return CommandExecutionOutcome.succeeded(

                    JsonNodeFactory.instance
                            .objectNode()
                            .put("acknowledged", true)
            );
        }

        return CommandExecutionOutcome.failed(

                "EXECUTION_FAILED",

                "Command execution failed"
        );
    }

    private AgentCommandResultResponse acknowledgement(

            boolean successful,

            boolean replay

    ) {

        return new AgentCommandResultResponse(

                COMMAND_ID,

                ATTEMPT_ID,

                NODE_ID,

                EPOCH,

                successful
                        ? CommandStatus.SUCCEEDED
                        : CommandStatus.FAILED,

                successful
                        ? CommandAttemptStatus.SUCCEEDED
                        : CommandAttemptStatus.FAILED,

                1,

                NOW,

                replay
        );
    }

    private void stubAssignment(
            AgentCommandAssignment value
    ) throws Exception {

        when(
                client.claimCommand(
                        same(identity),
                        any(AgentCommandClaimRequest.class)
                )
        ).thenReturn(
                Optional.of(value)
        );
    }

    private void stubCompletedExecution(

            boolean successful,

            boolean replay

    ) throws Exception {

        stubAssignment(assignment);

        when(
                executor.execute(same(assignment))
        ).thenReturn(
                outcome(successful)
        );

        when(
                client.submitCommandResult(

                        same(identity),

                        same(assignment),

                        any(AgentCommandResultRequest.class)
                )
        ).thenReturn(
                acknowledgement(successful, replay)
        );
    }

    private void verifyNoExecutionOrSubmission()
            throws Exception {

        verify(
                executor,
                never()
        ).execute(any());

        verify(
                client,
                never()
        ).submitCommandResult(
                any(),
                any(),
                any()
        );
    }

    // ========================================================
    // E. Constructor validation — 4 tests
    // ========================================================

    @Test
    void shouldRejectNullClient() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandProcessor(
                        null,
                        eligibility,
                        dispatcher
                )
        );
    }

    @Test
    void shouldRejectNullEligibility() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandProcessor(
                        client,
                        null,
                        dispatcher
                )
        );
    }

    @Test
    void shouldRejectNullDispatcher() {

        assertThrowsExactly(

                NullPointerException.class,

                () -> new CommandProcessor(
                        client,
                        eligibility,
                        null
                )
        );
    }

    @Test
    void shouldInitiallyBeIdle() {

        assertFalse(
                processor.isProcessing()
        );
    }

    // ========================================================
    // F. Idle processing — 3 tests
    // ========================================================

    @Test
    void shouldReturnIdleWhenNoCommandIsAvailable()
            throws Exception {

        when(
                client.claimCommand(
                        same(identity),
                        any()
                )
        ).thenReturn(Optional.empty());

        CommandProcessingResult result =
                processor.processNext(identity);

        assertEquals(

                CommandProcessingStatus.IDLE,

                result.status()
        );

        assertTrue(result.isIdle());

        verifyNoExecutionOrSubmission();

        assertFalse(processor.isProcessing());
    }

    @Test
    void shouldForwardRegistrationEpochDuringClaim()
            throws Exception {

        when(
                client.claimCommand(
                        same(identity),
                        any()
                )
        ).thenReturn(Optional.empty());

        processor.processNext(identity);

        ArgumentCaptor<AgentCommandClaimRequest> captor =
                ArgumentCaptor.forClass(
                        AgentCommandClaimRequest.class
                );

        verify(client).claimCommand(
                same(identity),
                captor.capture()
        );

        assertEquals(

                identity.registrationEpoch(),

                captor.getValue().registrationEpoch()
        );
    }

    @Test
    void shouldAllowAnotherCycleAfterIdleResponse()
            throws Exception {

        when(
                client.claimCommand(
                        same(identity),
                        any()
                )
        ).thenReturn(Optional.empty());

        assertTrue(
                processor.processNext(identity)
                        .isIdle()
        );

        assertTrue(
                processor.processNext(identity)
                        .isIdle()
        );

        verify(
                client,
                times(2)
        ).claimCommand(
                same(identity),
                any()
        );

        verifyNoExecutionOrSubmission();
    }

    // ========================================================
    // G. Completed execution — 6 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldProcessSuccessfulAcknowledgement(
            boolean replay
    ) throws Exception {

        stubCompletedExecution(true, replay);

        CommandProcessingResult result =
                processor.processNext(identity);

        assertEquals(

                CommandProcessingStatus.SUCCEEDED,

                result.status()
        );

        assertEquals(

                replay,

                result.acknowledgement()
                        .idempotentReplay()
        );

        assertFalse(processor.isProcessing());

        verify(executor).execute(
                same(assignment)
        );

        verify(client).submitCommandResult(
                same(identity),
                same(assignment),
                any()
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldProcessFailedAcknowledgement(
            boolean replay
    ) throws Exception {

        stubCompletedExecution(false, replay);

        CommandProcessingResult result =
                processor.processNext(identity);

        assertEquals(

                CommandProcessingStatus.FAILED,

                result.status()
        );

        assertEquals(

                replay,

                result.acknowledgement()
                        .idempotentReplay()
        );

        assertTrue(result.isCompleted());

        assertFalse(processor.isProcessing());

        verify(executor).execute(
                same(assignment)
        );

        verify(client).submitCommandResult(
                same(identity),
                same(assignment),
                any()
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldSubmitExactExecutionOutcome(
            boolean successful
    ) throws Exception {

        stubCompletedExecution(
                successful,
                false
        );

        processor.processNext(identity);

        ArgumentCaptor<AgentCommandResultRequest> captor =
                ArgumentCaptor.forClass(
                        AgentCommandResultRequest.class
                );

        verify(client).submitCommandResult(

                same(identity),

                same(assignment),

                captor.capture()
        );

        AgentCommandResultRequest submitted =
                captor.getValue();

        CommandExecutionOutcome expected =
                outcome(successful);

        assertAll(

                () -> assertEquals(
                        ATTEMPT_ID,
                        submitted.attemptId()
                ),

                () -> assertEquals(
                        EPOCH,
                        submitted.registrationEpoch()
                ),

                () -> assertTrue(
                        LEASE_TOKEN.equals(
                                submitted.leaseToken()
                        )
                ),

                () -> assertEquals(
                        expected.status(),
                        submitted.status()
                ),

                () -> assertEquals(
                        expected.result(),
                        submitted.result()
                ),

                () -> assertEquals(
                        expected.errorCode(),
                        submitted.errorCode()
                ),

                () -> assertEquals(
                        expected.errorMessage(),
                        submitted.errorMessage()
                )
        );
    }

    // ========================================================
    // H. Operation ordering — 2 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldClaimExecuteAndReportInCorrectOrder(
            boolean successful
    ) throws Exception {

        stubCompletedExecution(
                successful,
                false
        );

        processor.processNext(identity);

        InOrder order =
                inOrder(client, executor);

        order.verify(client).claimCommand(
                same(identity),
                any()
        );

        order.verify(executor).execute(
                same(assignment)
        );

        order.verify(client).submitCommandResult(
                same(identity),
                same(assignment),
                any()
        );

        order.verifyNoMoreInteractions();

        verify(
                client,
                times(1)
        ).claimCommand(
                same(identity),
                any()
        );

        verify(
                executor,
                times(1)
        ).execute(
                same(assignment)
        );
    }

    // ========================================================
    // I. Claim failure classification
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandClaimFailureReason.class)
    void shouldPropagateClaimFailureWithoutExecution(
            CommandClaimFailureReason reason
    ) throws Exception {

        CommandClaimException failure =
                new CommandClaimException(reason);

        when(
                client.claimCommand(
                        same(identity),
                        any()
                )
        ).thenThrow(failure);

        CommandClaimException observed =
                assertThrowsExactly(

                        CommandClaimException.class,

                        () -> processor.processNext(identity)
                );

        assertSame(failure, observed);

        verify(
                client,
                times(1)
        ).claimCommand(
                same(identity),
                any()
        );

        verifyNoExecutionOrSubmission();

        assertFalse(processor.isProcessing());
    }

    // ========================================================
    // J. Local eligibility rejection — 6 tests
    // ========================================================

    private void assertEligibilityRejected(

            AgentCommandAssignment invalidAssignment,

            CommandExecutionIneligibilityReason reason

    ) throws Exception {

        stubAssignment(invalidAssignment);

        CommandExecutionIneligibilityException observed =
                assertThrowsExactly(

                        CommandExecutionIneligibilityException.class,

                        () -> processor.processNext(identity)
                );

        assertEquals(
                reason,
                observed.reason()
        );

        verifyNoExecutionOrSubmission();

        assertFalse(processor.isProcessing());
    }

    @Test
    void shouldRejectForeignNodeAssignment()
            throws Exception {

        assertEligibilityRejected(

                createAssignment(
                        OTHER_ID,
                        EPOCH,
                        NOW.minusSeconds(5),
                        NOW.plusSeconds(25),
                        NOW.plusSeconds(295)
                ),

                CommandExecutionIneligibilityReason
                        .NODE_ID_MISMATCH
        );
    }

    @Test
    void shouldRejectForeignRegistrationEpoch()
            throws Exception {

        assertEligibilityRejected(

                createAssignment(
                        NODE_ID,
                        EPOCH + 1,
                        NOW.minusSeconds(5),
                        NOW.plusSeconds(25),
                        NOW.plusSeconds(295)
                ),

                CommandExecutionIneligibilityReason
                        .REGISTRATION_EPOCH_MISMATCH
        );
    }

    @Test
    void shouldRejectFutureClaimTimestamp()
            throws Exception {

        assertEligibilityRejected(

                createAssignment(
                        NODE_ID,
                        EPOCH,
                        NOW.plusSeconds(1),
                        NOW.plusSeconds(30),
                        NOW.plusSeconds(295)
                ),

                CommandExecutionIneligibilityReason
                        .CLAIM_TIMESTAMP_IN_FUTURE
        );
    }

    @Test
    void shouldRejectExpiredCommand()
            throws Exception {

        assertEligibilityRejected(

                createAssignment(
                        NODE_ID,
                        EPOCH,
                        NOW.minusSeconds(40),
                        NOW.minusSeconds(10),
                        NOW.minusSeconds(1)
                ),

                CommandExecutionIneligibilityReason
                        .COMMAND_EXPIRED
        );
    }

    @Test
    void shouldRejectExpiredLease()
            throws Exception {

        assertEligibilityRejected(

                createAssignment(
                        NODE_ID,
                        EPOCH,
                        NOW.minusSeconds(30),
                        NOW,
                        NOW.plusSeconds(295)
                ),

                CommandExecutionIneligibilityReason
                        .LEASE_EXPIRED
        );
    }

    @Test
    void shouldRejectInsufficientRemainingLease()
            throws Exception {

        assertEligibilityRejected(

                createAssignment(
                        NODE_ID,
                        EPOCH,
                        NOW.minusSeconds(28),
                        NOW.plusSeconds(1),
                        NOW.plusSeconds(295)
                ),

                CommandExecutionIneligibilityReason
                        .INSUFFICIENT_LEASE_TIME
        );
    }

    // ========================================================
    // K. Unexpected execution failures — 2 tests
    // ========================================================

    @Test
    void shouldPropagateUnexpectedExecutorFailure()
            throws Exception {

        stubAssignment(assignment);

        IllegalStateException failure =
                new IllegalStateException(
                        "Synthetic executor failure"
                );

        when(
                executor.execute(same(assignment))
        ).thenThrow(failure);

        assertSame(

                failure,

                assertThrowsExactly(

                        IllegalStateException.class,

                        () -> processor.processNext(identity)
                )
        );

        verify(executor).execute(
                same(assignment)
        );

        verify(
                client,
                never()
        ).submitCommandResult(
                any(),
                any(),
                any()
        );

        assertFalse(processor.isProcessing());
    }

    @Test
    void shouldRejectNullExecutionOutcome()
            throws Exception {

        stubAssignment(assignment);

        when(
                executor.execute(same(assignment))
        ).thenReturn(null);

        assertThrowsExactly(

                IllegalStateException.class,

                () -> processor.processNext(identity)
        );

        verify(
                client,
                never()
        ).submitCommandResult(
                any(),
                any(),
                any()
        );

        assertFalse(processor.isProcessing());
    }

    // ========================================================
    // L. Result submission failure classification
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandResultFailureReason.class,
            mode = EnumSource.Mode.EXCLUDE,
            names = {
                    "TRANSPORT_FAILURE",
                    "REQUEST_TIMEOUT",
                    "RATE_LIMITED",
                    "SERVER_ERROR"
            }
    )
    void shouldPropagateSubmissionFailureWithoutRetry(
            CommandResultFailureReason reason
    ) throws Exception {

        stubAssignment(assignment);

        when(
                executor.execute(same(assignment))
        ).thenReturn(outcome(true));

        CommandResultException failure =
                new CommandResultException(reason);

        when(
                client.submitCommandResult(
                        same(identity),
                        same(assignment),
                        any()
                )
        ).thenThrow(failure);

        CommandResultException observed =
                assertThrowsExactly(

                        CommandResultException.class,

                        () -> processor.processNext(identity)
                );

        assertSame(failure, observed);

        verify(
                client,
                times(1)
        ).claimCommand(
                same(identity),
                any()
        );

        verify(
                executor,
                times(1)
        ).execute(
                same(assignment)
        );

        verify(
                client,
                times(1)
        ).submitCommandResult(
                same(identity),
                same(assignment),
                any()
        );

        assertFalse(processor.isProcessing());
    }

    // ========================================================
    // M. Acknowledgement validation — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullAcknowledgement()
            throws Exception {

        stubAssignment(assignment);

        when(
                executor.execute(same(assignment))
        ).thenReturn(outcome(true));

        when(
                client.submitCommandResult(
                        same(identity),
                        same(assignment),
                        any()
                )
        ).thenReturn(null);

        assertThrowsExactly(

                NullPointerException.class,

                () -> processor.processNext(identity)
        );

        assertFalse(processor.isProcessing());
    }

    @Test
    void shouldRejectMismatchedAcknowledgementStatus()
            throws Exception {

        stubAssignment(assignment);

        when(
                executor.execute(same(assignment))
        ).thenReturn(outcome(true));

        when(
                client.submitCommandResult(
                        same(identity),
                        same(assignment),
                        any()
                )
        ).thenReturn(
                acknowledgement(false, false)
        );

        assertThrowsExactly(

                IllegalStateException.class,

                () -> processor.processNext(identity)
        );

        assertFalse(processor.isProcessing());
    }

    @Test
    void shouldRejectForeignAcknowledgementIdentity()
            throws Exception {

        stubAssignment(assignment);

        when(
                executor.execute(same(assignment))
        ).thenReturn(outcome(true));

        AgentCommandResultResponse foreign =
                new AgentCommandResultResponse(

                        COMMAND_ID,

                        ATTEMPT_ID,

                        OTHER_ID,

                        EPOCH,

                        CommandStatus.SUCCEEDED,

                        CommandAttemptStatus.SUCCEEDED,

                        1,

                        NOW,

                        false
                );

        when(
                client.submitCommandResult(
                        same(identity),
                        same(assignment),
                        any()
                )
        ).thenReturn(foreign);

        assertThrowsExactly(

                IllegalStateException.class,

                () -> processor.processNext(identity)
        );

        assertFalse(processor.isProcessing());
    }

    // ========================================================
    // N. Invalid processor inputs — 2 tests
    // ========================================================

    @Test
    void shouldRejectNullIdentity()
            throws Exception {

        assertThrowsExactly(

                NullPointerException.class,

                () -> processor.processNext(null)
        );

        verifyNoInteractions(client);

        assertFalse(processor.isProcessing());
    }

    @Test
    void shouldRejectNullAllocationResponse()
            throws Exception {

        when(
                client.claimCommand(
                        same(identity),
                        any()
                )
        ).thenReturn(null);

        assertThrowsExactly(

                NullPointerException.class,

                () -> processor.processNext(identity)
        );

        verifyNoExecutionOrSubmission();

        assertFalse(processor.isProcessing());
    }

    // ========================================================
    // O. Interruption handling — 4 tests
    // ========================================================

    @Test
    void shouldRejectPreInterruptedInvocation()
            throws Exception {

        try {

            Thread.currentThread().interrupt();

            assertThrowsExactly(

                    InterruptedException.class,

                    () -> processor.processNext(identity)
            );

            verifyNoInteractions(client);

            assertFalse(processor.isProcessing());

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldPropagateClaimInterruption()
            throws Exception {

        when(
                client.claimCommand(
                        same(identity),
                        any()
                )
        ).thenThrow(
                new InterruptedException(
                        "Synthetic claim interruption"
                )
        );

        assertThrowsExactly(

                InterruptedException.class,

                () -> processor.processNext(identity)
        );

        verifyNoExecutionOrSubmission();

        assertFalse(processor.isProcessing());
    }

    @Test
    void shouldPropagateExecutionInterruption()
            throws Exception {

        stubAssignment(assignment);

        when(
                executor.execute(same(assignment))
        ).thenThrow(
                new InterruptedException(
                        "Synthetic execution interruption"
                )
        );

        assertThrowsExactly(

                InterruptedException.class,

                () -> processor.processNext(identity)
        );

        verify(
                client,
                never()
        ).submitCommandResult(
                any(),
                any(),
                any()
        );

        assertFalse(processor.isProcessing());
    }

    @Test
    void shouldPropagateSubmissionInterruption()
            throws Exception {

        stubAssignment(assignment);

        when(
                executor.execute(same(assignment))
        ).thenReturn(outcome(true));

        when(
                client.submitCommandResult(
                        same(identity),
                        same(assignment),
                        any()
                )
        ).thenThrow(
                new InterruptedException(
                        "Synthetic submission interruption"
                )
        );

        assertThrowsExactly(

                InterruptedException.class,

                () -> processor.processNext(identity)
        );

        verify(
                executor,
                times(1)
        ).execute(
                same(assignment)
        );

        assertFalse(processor.isProcessing());
    }

    // ========================================================
    // P. Concurrent invocation protection — 2 tests
    // ========================================================

    @Test
    void shouldRejectConcurrentInvocationDuringClaim()
            throws Exception {

        CountDownLatch claimEntered =
                new CountDownLatch(1);

        CountDownLatch releaseClaim =
                new CountDownLatch(1);

        when(
                client.claimCommand(
                        same(identity),
                        any()
                )
        ).thenAnswer(invocation -> {

            claimEntered.countDown();

            if (!releaseClaim.await(
                    10,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "Claim test timed out"
                );
            }

            return Optional.empty();
        });

        ExecutorService workers =
                Executors.newSingleThreadExecutor();

        try {

            Future<CommandProcessingResult> active =
                    workers.submit(

                            () -> processor.processNext(
                                    identity
                            )
                    );

            assertTrue(
                    claimEntered.await(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            assertTrue(processor.isProcessing());

            assertThrowsExactly(

                    IllegalStateException.class,

                    () -> processor.processNext(identity)
            );

            // The rejected invocation must not
            // release the active invocation's guard.

            assertTrue(processor.isProcessing());

            releaseClaim.countDown();

            assertTrue(

                    active.get(
                            10,
                            TimeUnit.SECONDS
                    ).isIdle()
            );

            assertFalse(processor.isProcessing());

            verify(
                    client,
                    times(1)
            ).claimCommand(
                    same(identity),
                    any()
            );

        } finally {

            releaseClaim.countDown();

            workers.shutdownNow();

            assertTrue(
                    workers.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    @Test
    void shouldRejectConcurrentInvocationDuringExecution()
            throws Exception {

        CountDownLatch executionEntered =
                new CountDownLatch(1);

        CountDownLatch releaseExecution =
                new CountDownLatch(1);

        stubAssignment(assignment);

        when(
                executor.execute(same(assignment))
        ).thenAnswer(invocation -> {

            executionEntered.countDown();

            if (!releaseExecution.await(
                    10,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "Execution test timed out"
                );
            }

            return outcome(true);
        });

        when(
                client.submitCommandResult(
                        same(identity),
                        same(assignment),
                        any()
                )
        ).thenReturn(
                acknowledgement(true, false)
        );

        ExecutorService workers =
                Executors.newSingleThreadExecutor();

        try {

            Future<CommandProcessingResult> active =
                    workers.submit(

                            () -> processor.processNext(
                                    identity
                            )
                    );

            assertTrue(
                    executionEntered.await(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            assertTrue(processor.isProcessing());

            assertThrowsExactly(

                    IllegalStateException.class,

                    () -> processor.processNext(identity)
            );

            assertTrue(processor.isProcessing());

            releaseExecution.countDown();

            CommandProcessingResult completed =
                    active.get(
                            10,
                            TimeUnit.SECONDS
                    );

            assertEquals(

                    CommandProcessingStatus.SUCCEEDED,

                    completed.status()
            );

            assertFalse(processor.isProcessing());

            verify(
                    client,
                    times(1)
            ).claimCommand(
                    same(identity),
                    any()
            );

            verify(
                    executor,
                    times(1)
            ).execute(
                    same(assignment)
            );

            verify(
                    client,
                    times(1)
            ).submitCommandResult(
                    same(identity),
                    same(assignment),
                    any()
            );

        } finally {

            releaseExecution.countDown();

            workers.shutdownNow();

            assertTrue(
                    workers.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    // ========================================================
    // Temporary submission failures
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandResultFailureReason.class,
            names = {
                    "TRANSPORT_FAILURE",
                    "REQUEST_TIMEOUT",
                    "RATE_LIMITED",
                    "SERVER_ERROR"
            }
    )
    void shouldResubmitSameResultWithoutExecutingAgain(
            CommandResultFailureReason reason
    ) throws Exception {

        stubAssignment(assignment);

        when(executor.execute(same(assignment)))
                .thenReturn(outcome(true));

        when(client.submitCommandResult(
                same(identity),
                same(assignment),
                any()
        ))
                .thenThrow(new CommandResultException(reason))
                .thenThrow(new CommandResultException(reason))
                .thenReturn(acknowledgement(true, true));

        assertTrue(processor.processNext(identity).isCompleted());

        ArgumentCaptor<AgentCommandResultRequest> requests =
                ArgumentCaptor.forClass(
                        AgentCommandResultRequest.class
                );

        verify(client, times(3)).submitCommandResult(
                any(),
                any(),
                requests.capture()
        );
        assertEquals(
                1,
                new HashSet<>(requests.getAllValues()).size()
        );
        verify(executor, times(1)).execute(same(assignment));
        verify(sleeper).sleep(Duration.ofSeconds(2));
        verify(sleeper).sleep(Duration.ofSeconds(4));
    }

    @Test
    void shouldStopResubmittingBeforeLeaseExpires()
            throws Exception {

        // The lease ends in 25 seconds. The fixed clock allows
        // delays of 2, 4, 8 and 16, but not of 30 seconds.
        CommandResultException failure = new CommandResultException(
                CommandResultFailureReason.TRANSPORT_FAILURE
        );

        stubAssignment(assignment);

        when(executor.execute(same(assignment)))
                .thenReturn(outcome(true));

        when(client.submitCommandResult(any(), any(), any()))
                .thenThrow(failure);

        assertSame(failure, assertThrows(
                CommandResultException.class,
                () -> processor.processNext(identity)
        ));

        verify(client, times(5))
                .submitCommandResult(any(), any(), any());
        verify(sleeper, times(4)).sleep(any());
        assertFalse(processor.isProcessing());
    }
}
