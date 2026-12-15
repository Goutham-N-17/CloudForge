package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;

import com.cloudforge.controlplane.command.domain.CommandLifecycleCoordinator;
import com.cloudforge.controlplane.command.domain.CommandResultAuthorizationPolicy;
import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectionReason;
import com.cloudforge.controlplane.command.domain.CommandResultReplayPolicy;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;

import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.entity.CommandAttempt;

import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.command.repository.CommandAttemptRepository;

import com.cloudforge.controlplane.command.validation.CommandResultValidator;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.workload.service.WorkloadCommandCompletion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.PessimisticLockException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.InOrder;

import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandResultTransactionTest {

    // ========================================================
    // A. Test fixtures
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

    private static final UUID OTHER_NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440099"
            );

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final String ERROR_CODE =
            "EXECUTION_FAILED";

    private static final String ERROR_MESSAGE =
            "Command execution failed";

    private static final long REGISTRATION_EPOCH = 2L;

    private static final int ATTEMPT_NUMBER = 1;

    private static final Instant COMPLETION_TIME =
            Instant.parse(
                    "2026-12-12T10:00:10.123456Z"
            );

    private CommandResultAuthenticator authenticator;

    private CommandRepository commandRepository;

    private CommandAttemptRepository attemptRepository;

    private CommandResultAuthorizationPolicy authorizationPolicy;

    private CommandResultValidator resultValidator;

    private CommandResultReplayPolicy replayPolicy;

    private CommandLifecycleCoordinator lifecycleCoordinator;

    private WorkloadCommandCompletion workloadCompletion;

    private EntityManager entityManager;

    private Clock clock;

    private Node node;

    private Command command;

    private CommandAttempt attempt;

    private CommandResultTransaction transaction;

    // ========================================================
    // B. Test setup
    // ========================================================

    @BeforeEach
    void setUp() {

        authenticator =
                mock(CommandResultAuthenticator.class);

        commandRepository =
                mock(CommandRepository.class);

        attemptRepository =
                mock(CommandAttemptRepository.class);

        authorizationPolicy =
                mock(CommandResultAuthorizationPolicy.class);

        resultValidator =
                mock(CommandResultValidator.class);

        replayPolicy =
                mock(CommandResultReplayPolicy.class);

        lifecycleCoordinator =
                mock(CommandLifecycleCoordinator.class);

        workloadCompletion =
                mock(WorkloadCommandCompletion.class);

        entityManager =
                mock(EntityManager.class);

        clock = mock(Clock.class);

        node = mock(Node.class);

        command = mock(Command.class);

        attempt = mock(CommandAttempt.class);

        transaction = new CommandResultTransaction(
                authenticator,
                commandRepository,
                attemptRepository,
                authorizationPolicy,
                resultValidator,
                replayPolicy,
                lifecycleCoordinator,
                workloadCompletion,
                entityManager,
                clock
        );

        configureIdentity();

        configureSuccessfulInfrastructure();

        configureLifecycleTransitions();
    }

    private void configureIdentity() {

        when(node.getId())
                .thenReturn(NODE_ID);

        when(command.getId())
                .thenReturn(COMMAND_ID);

        when(command.getNodeId())
                .thenReturn(NODE_ID);

        when(command.getCommandType())
                .thenReturn(CommandType.NO_OP);

        when(command.getStatus())
                .thenReturn(CommandStatus.CLAIMED);

        when(attempt.getId())
                .thenReturn(ATTEMPT_ID);

        when(attempt.getRegistrationEpoch())
                .thenReturn(REGISTRATION_EPOCH);

        when(attempt.getAttemptNumber())
                .thenReturn(ATTEMPT_NUMBER);

        when(attempt.getStatus())
                .thenReturn(CommandAttemptStatus.CLAIMED);
    }

    private void configureSuccessfulInfrastructure() {

        when(authenticator.authenticateForResult(
                eq(NODE_ID),
                eq(CREDENTIAL),
                any(CommandResultRequest.class)
        )).thenReturn(node);

        when(commandRepository.findByIdForUpdate(
                COMMAND_ID
        )).thenReturn(Optional.of(command));

        when(attemptRepository.findByIdAndCommandIdForUpdate(
                ATTEMPT_ID,
                COMMAND_ID
        )).thenReturn(Optional.of(attempt));

        when(replayPolicy.evaluateReplay(
                eq(command),
                eq(attempt),
                any(CommandResultRequest.class)
        )).thenReturn(Optional.empty());

        when(clock.instant())
                .thenReturn(COMPLETION_TIME);
    }

    private void configureLifecycleTransitions() {

        doAnswer(invocation -> {

            Instant completionTime =
                    invocation.getArgument(3);

            when(command.getStatus())
                    .thenReturn(CommandStatus.SUCCEEDED);

            when(attempt.getStatus())
                    .thenReturn(
                            CommandAttemptStatus.SUCCEEDED
                    );

            when(attempt.getFinishedAt())
                    .thenReturn(completionTime);

            return null;

        }).when(lifecycleCoordinator).succeed(
                eq(command),
                eq(attempt),
                any(JsonNode.class),
                any(Instant.class)
        );

        doAnswer(invocation -> {

            Instant completionTime =
                    invocation.getArgument(7);

            when(command.getStatus())
                    .thenReturn(CommandStatus.FAILED);

            when(attempt.getStatus())
                    .thenReturn(CommandAttemptStatus.FAILED);

            when(attempt.getFinishedAt())
                    .thenReturn(completionTime);

            return null;

        }).when(lifecycleCoordinator).fail(
                eq(command),
                eq(attempt),
                anyString(),
                nullable(String.class),
                nullable(JsonNode.class),
                anyBoolean(),
                any(Duration.class),
                any(Instant.class)
        );
    }

    // ========================================================
    // C. Request fixtures
    // ========================================================

    private static JsonNode successResult() {

        return JsonNodeFactory.instance
                .objectNode()
                .put("acknowledged", true);
    }

    private static CommandResultRequest successRequest() {

        return new CommandResultRequest(
                ATTEMPT_ID,
                REGISTRATION_EPOCH,
                LEASE_TOKEN,
                CommandAttemptStatus.SUCCEEDED,
                successResult(),
                null,
                null
        );
    }

    private static CommandResultRequest failedRequest() {

        return failedRequest(ERROR_MESSAGE);
    }

    private static CommandResultRequest failedRequest(
            String errorMessage
    ) {

        return new CommandResultRequest(
                ATTEMPT_ID,
                REGISTRATION_EPOCH,
                LEASE_TOKEN,
                CommandAttemptStatus.FAILED,
                null,
                ERROR_CODE,
                errorMessage
        );
    }

    private static CommandResultResponse replayResponse(
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus
    ) {

        return new CommandResultResponse(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                REGISTRATION_EPOCH,
                commandStatus,
                attemptStatus,
                ATTEMPT_NUMBER,
                COMPLETION_TIME,
                true
        );
    }

    // ========================================================
    // D. Assertion helpers
    // ========================================================

    private CommandResultResponse report(
            CommandResultRequest request
    ) {

        return transaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                request
        );
    }

    private void assertRejected(
            CommandResultRequest request,
            CommandResultRejectionReason expectedReason
    ) {

        CommandResultRejectedException exception =
                assertThrows(
                        CommandResultRejectedException.class,
                        () -> report(request)
                );

        assertAll(
                () -> assertSame(
                        expectedReason,
                        exception.reason()
                ),

                () -> assertFalse(
                        exception.toString()
                                .contains(CREDENTIAL)
                ),

                () -> assertFalse(
                        exception.toString()
                                .contains(LEASE_TOKEN)
                ),

                () -> assertNull(
                        exception.getCause()
                )
        );
    }

    private static void assertAcceptedResponse(
            CommandResultResponse response,
            CommandStatus commandStatus,
            CommandAttemptStatus attemptStatus,
            Instant completionTime
    ) {

        assertAll(
                () -> assertEquals(
                        COMMAND_ID,
                        response.commandId()
                ),

                () -> assertEquals(
                        ATTEMPT_ID,
                        response.attemptId()
                ),

                () -> assertEquals(
                        NODE_ID,
                        response.nodeId()
                ),

                () -> assertEquals(
                        REGISTRATION_EPOCH,
                        response.registrationEpoch()
                ),

                () -> assertEquals(
                        ATTEMPT_NUMBER,
                        response.attemptNumber()
                ),

                () -> assertSame(
                        commandStatus,
                        response.commandStatus()
                ),

                () -> assertSame(
                        attemptStatus,
                        response.attemptStatus()
                ),

                () -> assertEquals(
                        completionTime,
                        response.finishedAt()
                ),

                () -> assertFalse(
                        response.idempotentReplay()
                ),

                () -> assertTrue(
                        response.isNewlyAccepted()
                )
        );
    }

    private void assertNoPersistence() {

        verifyNoInteractions(lifecycleCoordinator);

        verify(entityManager, never()).flush();
    }

    private void assertNoInfrastructureOperations() {

        verifyNoInteractions(
                authenticator,
                commandRepository,
                attemptRepository,
                authorizationPolicy,
                resultValidator,
                replayPolicy,
                lifecycleCoordinator,
                entityManager,
                clock
        );
    }

    // ========================================================
    // E. Constructor validation — 9 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            0, 1, 2, 3, 4, 5, 6, 7, 8, 9
    })
    void shouldRejectNullConstructorDependency(
            int missingDependency
    ) {

        assertThrows(
                NullPointerException.class,

                () -> new CommandResultTransaction(

                        missingDependency == 0
                                ? null : authenticator,

                        missingDependency == 1
                                ? null : commandRepository,

                        missingDependency == 2
                                ? null : attemptRepository,

                        missingDependency == 3
                                ? null : authorizationPolicy,

                        missingDependency == 4
                                ? null : resultValidator,

                        missingDependency == 5
                                ? null : replayPolicy,

                        missingDependency == 6
                                ? null : lifecycleCoordinator,

                        missingDependency == 7
                                ? null : workloadCompletion,

                        missingDependency == 8
                                ? null : entityManager,

                        missingDependency == 9
                                ? null : clock
                )
        );
    }

    // ========================================================
    // F. Null input validation — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullNodeId() {

        assertThrows(
                NullPointerException.class,

                () -> transaction.reportResult(
                        null,
                        COMMAND_ID,
                        CREDENTIAL,
                        successRequest()
                )
        );

        assertNoInfrastructureOperations();
    }

    @Test
    void shouldRejectNullCommandId() {

        assertThrows(
                NullPointerException.class,

                () -> transaction.reportResult(
                        NODE_ID,
                        null,
                        CREDENTIAL,
                        successRequest()
                )
        );

        assertNoInfrastructureOperations();
    }

    @Test
    void shouldRejectNullRequest() {

        assertThrows(
                NullPointerException.class,

                () -> transaction.reportResult(
                        NODE_ID,
                        COMMAND_ID,
                        CREDENTIAL,
                        null
                )
        );

        assertNoInfrastructureOperations();
    }

    // ========================================================
    // G. Successful result persistence — 2 tests
    // ========================================================

    @Test
    void shouldPersistSuccessfulResultAndReturnAcknowledgement() {

        CommandResultRequest request =
                successRequest();

        CommandResultResponse response =
                report(request);

        assertAcceptedResponse(
                response,
                CommandStatus.SUCCEEDED,
                CommandAttemptStatus.SUCCEEDED,
                COMPLETION_TIME
        );

        verify(lifecycleCoordinator, times(1))
                .succeed(
                        command,
                        attempt,
                        request.result(),
                        COMPLETION_TIME
                );

        verifyNoMoreInteractions(lifecycleCoordinator);

        verify(entityManager, times(1))
                .flush();

        verify(commandRepository, never())
                .save(any(Command.class));

        verify(attemptRepository, never())
                .save(any(CommandAttempt.class));
    }

    @Test
    void shouldExecuteSuccessfulResultOperationsInRequiredOrder() {

        CommandResultRequest request =
                successRequest();

        report(request);

        InOrder order = inOrder(
                authenticator,
                commandRepository,
                attemptRepository,
                entityManager,
                authorizationPolicy,
                resultValidator,
                replayPolicy,
                lifecycleCoordinator,
                clock
        );

        order.verify(authenticator)
                .authenticateForResult(
                        NODE_ID,
                        CREDENTIAL,
                        request
                );

        order.verify(commandRepository)
                .findByIdForUpdate(
                        COMMAND_ID
                );

        order.verify(entityManager)
                .refresh(
                        command,
                        LockModeType.PESSIMISTIC_WRITE
                );

        order.verify(attemptRepository)
                .findByIdAndCommandIdForUpdate(
                        ATTEMPT_ID,
                        COMMAND_ID
                );

        order.verify(entityManager)
                .refresh(
                        attempt,
                        LockModeType.PESSIMISTIC_WRITE
                );

        order.verify(authorizationPolicy)
                .validateAuthorization(
                        node,
                        command,
                        attempt,
                        request
                );

        order.verify(resultValidator)
                .validate(
                        CommandType.NO_OP,
                        request
                );

        order.verify(replayPolicy)
                .evaluateReplay(
                        command,
                        attempt,
                        request
                );

        order.verify(clock)
                .instant();

        order.verify(authorizationPolicy)
                .validateNewResultEligibility(
                        command,
                        attempt,
                        COMPLETION_TIME
                );

        order.verify(lifecycleCoordinator)
                .succeed(
                        command,
                        attempt,
                        request.result(),
                        COMPLETION_TIME
                );

        order.verify(entityManager)
                .flush();

        order.verifyNoMoreInteractions();
    }

    // ========================================================
    // H. Failed result persistence — 2 tests
    // ========================================================

    @Test
    void shouldPersistFailedResultWithoutSchedulingRetry() {

        CommandResultRequest request =
                failedRequest();

        CommandResultResponse response =
                report(request);

        assertAcceptedResponse(
                response,
                CommandStatus.FAILED,
                CommandAttemptStatus.FAILED,
                COMPLETION_TIME
        );

        verify(lifecycleCoordinator, times(1))
                .fail(
                        command,
                        attempt,
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        null,
                        false,
                        Duration.ZERO,
                        COMPLETION_TIME
                );

        verifyNoMoreInteractions(lifecycleCoordinator);

        verify(entityManager).flush();
    }

    @Test
    void shouldPersistFailureWithNullOptionalErrorMessage() {

        CommandResultResponse response =
                report(failedRequest(null));

        assertAcceptedResponse(
                response,
                CommandStatus.FAILED,
                CommandAttemptStatus.FAILED,
                COMPLETION_TIME
        );

        verify(lifecycleCoordinator)
                .fail(
                        command,
                        attempt,
                        ERROR_CODE,
                        null,
                        null,
                        false,
                        Duration.ZERO,
                        COMPLETION_TIME
                );

        verify(entityManager).flush();
    }

    // ========================================================
    // I. Idempotent replay handling — 2 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {
                    "SUCCEEDED",
                    "FAILED"
            }
    )
    void shouldReturnPersistedReplayWithoutNewTransition(
            CommandAttemptStatus status
    ) {

        CommandResultRequest request =
                status == CommandAttemptStatus.SUCCEEDED

                        ? successRequest()

                        : failedRequest();

        CommandStatus commandStatus =
                status == CommandAttemptStatus.SUCCEEDED

                        ? CommandStatus.SUCCEEDED

                        : CommandStatus.FAILED;

        CommandResultResponse expected =
                replayResponse(
                        commandStatus,
                        status
                );

        when(replayPolicy.evaluateReplay(
                command,
                attempt,
                request
        )).thenReturn(Optional.of(expected));

        CommandResultResponse actual =
                report(request);

        assertSame(expected, actual);

        assertTrue(actual.idempotentReplay());

        verify(authenticator)
                .authenticateForResult(
                        NODE_ID,
                        CREDENTIAL,
                        request
                );

        verify(authorizationPolicy)
                .validateAuthorization(
                        node,
                        command,
                        attempt,
                        request
                );

        verify(resultValidator)
                .validate(
                        CommandType.NO_OP,
                        request
                );

        verify(replayPolicy)
                .evaluateReplay(
                        command,
                        attempt,
                        request
                );

        verify(authorizationPolicy, never())
                .validateNewResultEligibility(
                        any(Command.class),
                        any(CommandAttempt.class),
                        any(Instant.class)
                );

        verifyNoInteractions(clock);

        assertNoPersistence();
    }

    // ========================================================
    // J. Authentication failure — 1 test
    // ========================================================

    @Test
    void shouldStopWhenAuthenticationFails() {

        CommandResultRequest request =
                successRequest();

        AuthenticationException failure =
                new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                );

        when(authenticator.authenticateForResult(
                NODE_ID,
                CREDENTIAL,
                request
        )).thenThrow(failure);

        AuthenticationException actual =
                assertThrows(
                        AuthenticationException.class,
                        () -> report(request)
                );

        assertSame(failure, actual);

        verifyNoInteractions(
                commandRepository,
                attemptRepository,
                authorizationPolicy,
                resultValidator,
                replayPolicy,
                lifecycleCoordinator,
                entityManager,
                clock
        );
    }

    // ========================================================
    // K. Command retrieval and ownership — 3 tests
    // ========================================================

    @Test
    void shouldRejectMissingCommand() {

        when(commandRepository.findByIdForUpdate(
                COMMAND_ID
        )).thenReturn(Optional.empty());

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .COMMAND_NOT_FOUND
        );

        verifyNoInteractions(
                attemptRepository,
                authorizationPolicy,
                resultValidator,
                replayPolicy,
                clock
        );

        assertNoPersistence();
    }

    @Test
    void shouldRejectCommandDeletedDuringRefresh() {

        doThrow(
                new EntityNotFoundException(
                        "PRIVATE_COMMAND_DIAGNOSTIC"
                )
        ).when(entityManager).refresh(
                command,
                LockModeType.PESSIMISTIC_WRITE
        );

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .COMMAND_NOT_FOUND
        );

        verifyNoInteractions(attemptRepository);

        assertNoPersistence();
    }

    @Test
    void shouldRejectForeignCommandBeforeAttemptLookup() {

        when(command.getNodeId())
                .thenReturn(OTHER_NODE_ID);

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .COMMAND_OWNERSHIP_MISMATCH
        );

        verifyNoInteractions(
                attemptRepository,
                authorizationPolicy,
                resultValidator,
                replayPolicy,
                clock
        );

        assertNoPersistence();
    }

    // ========================================================
    // L. Attempt retrieval — 2 tests
    // ========================================================

    @Test
    void shouldRejectMissingExecutionAttempt() {

        when(attemptRepository.findByIdAndCommandIdForUpdate(
                ATTEMPT_ID,
                COMMAND_ID
        )).thenReturn(Optional.empty());

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .ATTEMPT_NOT_FOUND
        );

        verifyNoInteractions(
                authorizationPolicy,
                resultValidator,
                replayPolicy,
                clock
        );

        assertNoPersistence();
    }

    @Test
    void shouldRejectAttemptDeletedDuringRefresh() {

        doThrow(
                new EntityNotFoundException(
                        "PRIVATE_ATTEMPT_DIAGNOSTIC"
                )
        ).when(entityManager).refresh(
                attempt,
                LockModeType.PESSIMISTIC_WRITE
        );

        assertRejected(
                successRequest(),

                CommandResultRejectionReason
                        .ATTEMPT_NOT_FOUND
        );

        verifyNoInteractions(
                authorizationPolicy,
                resultValidator,
                replayPolicy
        );

        assertNoPersistence();
    }

    // ========================================================
    // M. Database locking failures — 2 tests
    // ========================================================

    @Test
    void shouldPropagateCommandLockFailureWithoutRetry() {

        PessimisticLockException failure =
                new PessimisticLockException(
                        "Simulated command lock failure"
                );

        when(commandRepository.findByIdForUpdate(
                COMMAND_ID
        )).thenThrow(failure);

        PessimisticLockException actual =
                assertThrows(
                        PessimisticLockException.class,
                        () -> report(successRequest())
                );

        assertSame(failure, actual);

        verify(commandRepository, times(1))
                .findByIdForUpdate(COMMAND_ID);

        verifyNoInteractions(attemptRepository);

        assertNoPersistence();
    }

    @Test
    void shouldPropagateAttemptLockFailureWithoutRetry() {

        PessimisticLockException failure =
                new PessimisticLockException(
                        "Simulated attempt lock failure"
                );

        when(attemptRepository.findByIdAndCommandIdForUpdate(
                ATTEMPT_ID,
                COMMAND_ID
        )).thenThrow(failure);

        PessimisticLockException actual =
                assertThrows(
                        PessimisticLockException.class,
                        () -> report(successRequest())
                );

        assertSame(failure, actual);

        verify(attemptRepository, times(1))
                .findByIdAndCommandIdForUpdate(
                        ATTEMPT_ID,
                        COMMAND_ID
                );

        verifyNoInteractions(authorizationPolicy);

        assertNoPersistence();
    }

    // ========================================================
    // N. Authorization rejection — 6 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandResultRejectionReason.class,
            names = {
                    "COMMAND_OWNERSHIP_MISMATCH",
                    "ATTEMPT_NOT_FOUND",
                    "INVALID_LEASE_TOKEN",
                    "REGISTRATION_EPOCH_MISMATCH",
                    "ATTEMPT_EPOCH_MISMATCH",
                    "STALE_ATTEMPT"
            }
    )
    void shouldStopWhenExecutionAuthorizationFails(
            CommandResultRejectionReason reason
    ) {

        CommandResultRequest request =
                successRequest();

        CommandResultRejectedException failure =
                new CommandResultRejectedException(reason);

        doThrow(failure)
                .when(authorizationPolicy)
                .validateAuthorization(
                        node,
                        command,
                        attempt,
                        request
                );

        CommandResultRejectedException actual =
                assertThrows(
                        CommandResultRejectedException.class,
                        () -> report(request)
                );

        assertSame(failure, actual);

        verifyNoInteractions(
                resultValidator,
                replayPolicy,
                clock
        );

        assertNoPersistence();
    }

    // ========================================================
    // O. Result content validation — 1 test
    // ========================================================

    @Test
    void shouldStopWhenSubmittedResultContentIsInvalid() {

        CommandResultRequest request =
                successRequest();

        IllegalArgumentException failure =
                new IllegalArgumentException(
                        "Execution result rejected"
                );

        doThrow(failure)
                .when(resultValidator)
                .validate(
                        CommandType.NO_OP,
                        request
                );

        IllegalArgumentException actual =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> report(request)
                );

        assertSame(failure, actual);

        verifyNoInteractions(
                replayPolicy,
                clock
        );

        assertNoPersistence();
    }

    // ========================================================
    // P. Replay conflict — 1 test
    // ========================================================

    @Test
    void shouldStopWhenPersistedResultConflicts() {

        CommandResultRequest request =
                successRequest();

        when(replayPolicy.evaluateReplay(
                command,
                attempt,
                request
        )).thenThrow(
                new CommandResultRejectedException(
                        CommandResultRejectionReason
                                .RESULT_MISMATCH
                )
        );

        assertRejected(
                request,

                CommandResultRejectionReason
                        .RESULT_MISMATCH
        );

        verifyNoInteractions(clock);

        verify(authorizationPolicy, never())
                .validateNewResultEligibility(
                        any(Command.class),
                        any(CommandAttempt.class),
                        any(Instant.class)
                );

        assertNoPersistence();
    }

    // ========================================================
    // Q. New-result eligibility rejection — 5 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandResultRejectionReason.class,
            names = {
                    "COMMAND_NOT_CLAIMED",
                    "ATTEMPT_NOT_CLAIMED",
                    "COMMAND_EXPIRED",
                    "LEASE_EXPIRED",
                    "INVALID_COMPLETION_TIME"
            }
    )
    void shouldStopWhenNewResultIsIneligible(
            CommandResultRejectionReason reason
    ) {

        doThrow(
                new CommandResultRejectedException(
                        reason
                )
        ).when(authorizationPolicy)
                .validateNewResultEligibility(
                        command,
                        attempt,
                        COMPLETION_TIME
                );

        assertRejected(
                successRequest(),
                reason
        );

        verify(clock, times(1))
                .instant();

        assertNoPersistence();
    }

    // ========================================================
    // R. Lifecycle transition failure — 2 tests
    // ========================================================

    @Test
    void shouldPropagateSuccessTransitionFailureWithoutFlush() {

        CommandResultRequest request =
                successRequest();

        IllegalStateException failure =
                new IllegalStateException(
                        "Simulated success transition failure"
                );

        doThrow(failure)
                .when(lifecycleCoordinator)
                .succeed(
                        command,
                        attempt,
                        request.result(),
                        COMPLETION_TIME
                );

        IllegalStateException actual =
                assertThrows(
                        IllegalStateException.class,
                        () -> report(request)
                );

        assertSame(failure, actual);

        verify(lifecycleCoordinator, times(1))
                .succeed(
                        command,
                        attempt,
                        request.result(),
                        COMPLETION_TIME
                );

        verify(entityManager, never())
                .flush();
    }

    @Test
    void shouldPropagateFailureTransitionErrorWithoutFlush() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Simulated failure transition error"
                );

        doThrow(failure)
                .when(lifecycleCoordinator)
                .fail(
                        command,
                        attempt,
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        null,
                        false,
                        Duration.ZERO,
                        COMPLETION_TIME
                );

        IllegalStateException actual =
                assertThrows(
                        IllegalStateException.class,
                        () -> report(failedRequest())
                );

        assertSame(failure, actual);

        verify(lifecycleCoordinator, times(1))
                .fail(
                        command,
                        attempt,
                        ERROR_CODE,
                        ERROR_MESSAGE,
                        null,
                        false,
                        Duration.ZERO,
                        COMPLETION_TIME
                );

        verify(entityManager, never())
                .flush();
    }

    // ========================================================
    // S. Database flush failure — 1 test
    // ========================================================

    @Test
    void shouldNotReturnAcknowledgementWhenDatabaseFlushFails() {

        CommandResultRequest request =
                successRequest();

        PersistenceException failure =
                new PersistenceException(
                        "Simulated database flush failure"
                );

        doThrow(failure)
                .when(entityManager)
                .flush();

        PersistenceException actual =
                assertThrows(
                        PersistenceException.class,
                        () -> report(request)
                );

        assertSame(failure, actual);

        InOrder order = inOrder(
                lifecycleCoordinator,
                entityManager
        );

        order.verify(lifecycleCoordinator)
                .succeed(
                        command,
                        attempt,
                        request.result(),
                        COMPLETION_TIME
                );

        order.verify(entityManager)
                .flush();

        verify(entityManager, times(1))
                .flush();

        verify(attempt, never())
                .getFinishedAt();
    }

    // ========================================================
    // T. Timestamp normalization — 1 test
    // ========================================================

    @Test
    void shouldUseSameNormalizedServerTimestampForAllOperations() {

        Instant original =
                COMPLETION_TIME.plusNanos(789);

        Instant normalized =
                original.truncatedTo(
                        ChronoUnit.MICROS
                );

        when(clock.instant())
                .thenReturn(original);

        CommandResultRequest request =
                successRequest();

        CommandResultResponse response =
                report(request);

        verify(clock, times(1))
                .instant();

        verify(authorizationPolicy)
                .validateNewResultEligibility(
                        command,
                        attempt,
                        normalized
                );

        verify(lifecycleCoordinator)
                .succeed(
                        command,
                        attempt,
                        request.result(),
                        normalized
                );

        assertEquals(
                normalized,
                response.finishedAt()
        );

        assertEquals(
                0,
                response.finishedAt().getNano() % 1000
        );
    }

    // ========================================================
    // U. Transaction annotation contract — 1 test
    // ========================================================

    @Test
    void shouldDeclareDedicatedReadCommittedTransaction()
            throws Exception {

        Method method =
                CommandResultTransaction.class.getMethod(
                        "reportResult",
                        UUID.class,
                        UUID.class,
                        String.class,
                        CommandResultRequest.class
                );

        Transactional annotation =
                method.getAnnotation(
                        Transactional.class
                );

        assertNotNull(annotation);

        assertAll(
                () -> assertEquals(
                        Propagation.REQUIRES_NEW,
                        annotation.propagation()
                ),

                () -> assertEquals(
                        Isolation.READ_COMMITTED,
                        annotation.isolation()
                ),

                () -> assertFalse(
                        annotation.readOnly()
                )
        );
    }

    // ========================================================
    // Workload completion
    // ========================================================

    @Test
    void shouldCompleteWorkloadOnlyAfterSuccess() {

        transaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                failedRequest()
        );

        verifyNoInteractions(workloadCompletion);

        transaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                successRequest()
        );

        verify(workloadCompletion).onSucceeded(
                eq(node),
                eq(command),
                any(Instant.class)
        );
    }
}
