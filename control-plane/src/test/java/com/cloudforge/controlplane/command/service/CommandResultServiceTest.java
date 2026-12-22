package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandAttemptStatus;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;

import com.cloudforge.controlplane.command.domain.CommandResultRejectedException;
import com.cloudforge.controlplane.command.domain.CommandResultRejectionReason;

import com.cloudforge.controlplane.command.dto.CommandResultRequest;
import com.cloudforge.controlplane.command.dto.CommandResultResponse;
import com.cloudforge.controlplane.command.entity.Command;
import com.cloudforge.controlplane.command.repository.CommandRepository;
import com.cloudforge.controlplane.monitoring.service.OperationalMetrics;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import jakarta.persistence.PersistenceException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandResultServiceTest {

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

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final String LEASE_TOKEN =
            "B".repeat(42) + "A";

    private static final long REGISTRATION_EPOCH = 2L;

    private static final int ATTEMPT_NUMBER = 1;

    private static final Instant FINISHED_AT =
            Instant.parse(
                    "2026-12-12T10:00:10.123456Z"
            );

    private CommandResultTransaction resultTransaction;

    private CommandResultService service;

    private CommandRepository commandRepository;

    private SimpleMeterRegistry registry;

    // ========================================================
    // B. Setup
    // ========================================================

    @BeforeEach
    void setUp() {

        resultTransaction =
                mock(CommandResultTransaction.class);

        commandRepository =
                mock(CommandRepository.class);

        registry = new SimpleMeterRegistry();

        service =
                new CommandResultService(
                        resultTransaction,
                        commandRepository,
                        new OperationalMetrics(registry)
                );
    }

    // ========================================================
    // C. Request and response fixtures
    // ========================================================

    private static CommandResultRequest request(
            CommandAttemptStatus status
    ) {

        if (status == CommandAttemptStatus.SUCCEEDED) {

            return new CommandResultRequest(
                    ATTEMPT_ID,
                    REGISTRATION_EPOCH,
                    LEASE_TOKEN,
                    status,
                    JsonNodeFactory.instance
                            .objectNode()
                            .put("acknowledged", true),
                    null,
                    null
            );
        }

        if (status == CommandAttemptStatus.FAILED) {

            return new CommandResultRequest(
                    ATTEMPT_ID,
                    REGISTRATION_EPOCH,
                    LEASE_TOKEN,
                    status,
                    null,
                    "EXECUTION_FAILED",
                    "Command execution failed"
            );
        }

        throw new IllegalArgumentException(
                "Unsupported test result status"
        );
    }

    private static CommandResultRequest successRequest() {

        return request(
                CommandAttemptStatus.SUCCEEDED
        );
    }

    private static CommandResultResponse response(
            CommandAttemptStatus attemptStatus,
            boolean replay
    ) {

        CommandStatus commandStatus =
                switch (attemptStatus) {

                    case SUCCEEDED ->
                            CommandStatus.SUCCEEDED;

                    case FAILED ->
                            CommandStatus.FAILED;

                    default ->
                            throw new IllegalArgumentException(
                                    "Unsupported test result status"
                            );
                };

        return new CommandResultResponse(
                COMMAND_ID,
                ATTEMPT_ID,
                NODE_ID,
                REGISTRATION_EPOCH,
                commandStatus,
                attemptStatus,
                ATTEMPT_NUMBER,
                FINISHED_AT,
                replay
        );
    }

    // ========================================================
    // D. Invocation and assertion helpers
    // ========================================================

    private CommandResultResponse report(
            CommandResultRequest request
    ) {

        return service.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                request
        );
    }

    private void verifySingleDelegation(
            String credential,
            CommandResultRequest request
    ) {

        verify(resultTransaction, times(1))
                .reportResult(
                        eq(NODE_ID),
                        eq(COMMAND_ID),
                        eq(credential),
                        same(request)
                );

        verifyNoMoreInteractions(
                resultTransaction
        );
    }

    private <T extends RuntimeException>
            T assertFailurePropagation(
                    T failure,
                    Class<T> exceptionType
            ) {

        CommandResultRequest request =
                successRequest();

        when(resultTransaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                request
        )).thenThrow(failure);

        T actual =
                assertThrows(
                        exceptionType,
                        () -> report(request)
                );

        assertSame(
                failure,
                actual
        );

        verifySingleDelegation(
                CREDENTIAL,
                request
        );

        return actual;
    }

    // ========================================================
    // E. Constructor validation — 1 test
    // ========================================================

    @Test
    void shouldRejectNullTransactionDependency() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new CommandResultService(
                                null,
                                commandRepository,
                                new OperationalMetrics(registry)
                        )
                );

        assertEquals(
                "Command result transaction is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectNullRepositoryAndMetricsDependencies() {

        assertAll(
                () -> assertEquals(
                        "Command repository is required",
                        assertThrows(
                                NullPointerException.class,
                                () -> new CommandResultService(
                                        resultTransaction,
                                        null,
                                        new OperationalMetrics(registry)
                                )
                        ).getMessage()
                ),

                () -> assertEquals(
                        "Operational metrics are required",
                        assertThrows(
                                NullPointerException.class,
                                () -> new CommandResultService(
                                        resultTransaction,
                                        commandRepository,
                                        null
                                )
                        ).getMessage()
                )
        );
    }

    // ========================================================
    // F. Null input validation — 3 tests
    // ========================================================

    @Test
    void shouldRejectNullNodeIdBeforeDelegation() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> service.reportResult(
                                null,
                                COMMAND_ID,
                                CREDENTIAL,
                                successRequest()
                        )
                );

        assertEquals(
                "Node ID is required",
                exception.getMessage()
        );

        verifyNoInteractions(
                resultTransaction
        );
    }

    @Test
    void shouldRejectNullCommandIdBeforeDelegation() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> service.reportResult(
                                NODE_ID,
                                null,
                                CREDENTIAL,
                                successRequest()
                        )
                );

        assertEquals(
                "Command ID is required",
                exception.getMessage()
        );

        verifyNoInteractions(
                resultTransaction
        );
    }

    @Test
    void shouldRejectNullRequestBeforeDelegation() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> service.reportResult(
                                NODE_ID,
                                COMMAND_ID,
                                CREDENTIAL,
                                null
                        )
                );

        assertEquals(
                "Command result request is required",
                exception.getMessage()
        );

        verifyNoInteractions(
                resultTransaction
        );
    }

    // ========================================================
    // G. Newly accepted results — 2 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {
                    "SUCCEEDED",
                    "FAILED"
            }
    )
    void shouldReturnNewlyAcceptedResultUnchanged(
            CommandAttemptStatus status
    ) {

        CommandResultRequest request =
                request(status);

        CommandResultResponse expected =
                response(
                        status,
                        false
                );

        when(resultTransaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                request
        )).thenReturn(expected);

        CommandResultResponse actual =
                report(request);

        assertAll(
                () -> assertSame(
                        expected,
                        actual
                ),

                () -> assertSame(
                        status,
                        actual.attemptStatus()
                ),

                () -> assertFalse(
                        actual.idempotentReplay()
                ),

                () -> assertTrue(
                        actual.isNewlyAccepted()
                ),

                () -> assertEquals(
                        FINISHED_AT,
                        actual.finishedAt()
                )
        );

        verifySingleDelegation(
                CREDENTIAL,
                request
        );
    }

    // ========================================================
    // H. Idempotent replay delegation — 2 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {
                    "SUCCEEDED",
                    "FAILED"
            }
    )
    void shouldReturnPersistedReplayUnchanged(
            CommandAttemptStatus status
    ) {

        CommandResultRequest request =
                request(status);

        CommandResultResponse expected =
                response(
                        status,
                        true
                );

        when(resultTransaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                request
        )).thenReturn(expected);

        CommandResultResponse actual =
                report(request);

        assertAll(
                () -> assertSame(
                        expected,
                        actual
                ),

                () -> assertTrue(
                        actual.idempotentReplay()
                ),

                () -> assertFalse(
                        actual.isNewlyAccepted()
                ),

                () -> assertEquals(
                        FINISHED_AT,
                        actual.finishedAt()
                )
        );

        verifySingleDelegation(
                CREDENTIAL,
                request
        );
    }

    // ========================================================
    // I. Credential forwarding — 5 tests
    // ========================================================

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "\t",
            "invalid-credential"
    })
    void shouldDelegateCredentialValidationToTransaction(
            String credential
    ) {

        CommandResultRequest request =
                successRequest();

        AuthenticationException failure =
                new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                );

        when(resultTransaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                credential,
                request
        )).thenThrow(failure);

        AuthenticationException actual =
                assertThrows(
                        AuthenticationException.class,

                        () -> service.reportResult(
                                NODE_ID,
                                COMMAND_ID,
                                credential,
                                request
                        )
                );

        assertSame(
                failure,
                actual
        );

        verifySingleDelegation(
                credential,
                request
        );
    }

    // ========================================================
    // J. Domain rejection propagation — 13 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandResultRejectionReason.class)
    void shouldPropagateDomainRejectionWithoutRetry(
            CommandResultRejectionReason reason
    ) {

        CommandResultRejectedException failure =
                new CommandResultRejectedException(
                        reason
                );

        CommandResultRejectedException actual =
                assertFailurePropagation(
                        failure,
                        CommandResultRejectedException.class
                );

        assertAll(
                () -> assertSame(
                        reason,
                        actual.reason()
                ),

                () -> assertNull(
                        actual.getCause()
                ),

                () -> assertFalse(
                        actual.toString()
                                .contains(CREDENTIAL)
                ),

                () -> assertFalse(
                        actual.toString()
                                .contains(LEASE_TOKEN)
                )
        );
    }

    // ========================================================
    // K. Authentication failure — 1 test
    // ========================================================

    @Test
    void shouldPropagateAuthenticationFailureWithoutRetry() {

        AuthenticationException failure =
                new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                );

        assertFailurePropagation(
                failure,
                AuthenticationException.class
        );
    }

    // ========================================================
    // L. Result validation failure — 1 test
    // ========================================================

    @Test
    void shouldPropagateResultValidationFailureWithoutRetry() {

        IllegalArgumentException failure =
                new IllegalArgumentException(
                        "Execution result rejected"
                );

        assertFailurePropagation(
                failure,
                IllegalArgumentException.class
        );
    }

    // ========================================================
    // M. Persistence failure — 1 test
    // ========================================================

    @Test
    void shouldPropagatePersistenceFailureWithoutRetry() {

        PersistenceException failure =
                new PersistenceException(
                        "Simulated persistence failure"
                );

        assertFailurePropagation(
                failure,
                PersistenceException.class
        );
    }

    // ========================================================
    // N. Transaction commit failure — 1 test
    // ========================================================

    @Test
    void shouldPropagateTransactionCommitFailureWithoutRetry() {

        TransactionSystemException failure =
                new TransactionSystemException(
                        "Simulated transaction commit failure"
                );

        assertFailurePropagation(
                failure,
                TransactionSystemException.class
        );
    }

    // ========================================================
    // O. Transaction annotation contract — 1 test
    // ========================================================

    @Test
    void shouldDeclareNeverTransactionPropagation()
            throws Exception {

        Method method =
                CommandResultService.class.getMethod(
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
                        Propagation.NEVER,
                        annotation.propagation()
                ),

                () -> assertFalse(
                        annotation.readOnly()
                )
        );
    }

    // ========================================================
    // H. Metrics
    // ========================================================

    private Command command(CommandType type, Instant createdAt) {

        Command command = mock(Command.class);

        when(command.getCommandType()).thenReturn(type);
        when(command.getCreatedAt()).thenReturn(createdAt);

        return command;
    }

    private double results(String type, String outcome) {

        return registry.get("cloudforge.command.results")
                .tag("type", type)
                .tag("outcome", outcome)
                .counter()
                .count();
    }

    private Timer duration(String type, String outcome) {

        return registry.get("cloudforge.command.duration")
                .tag("type", type)
                .tag("outcome", outcome)
                .timer();
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {"SUCCEEDED", "FAILED"}
    )
    void shouldCountFirstResultWithTimeSinceCreation(
            CommandAttemptStatus status
    ) {

        CommandResultRequest request = request(status);
        String outcome = status.name().toLowerCase();

        when(resultTransaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                request
        )).thenReturn(response(status, false));

        Command command = command(
                CommandType.WORKLOAD_START,
                FINISHED_AT.minusSeconds(12)
        );

        when(commandRepository.findById(COMMAND_ID))
                .thenReturn(Optional.of(command));

        report(request);

        assertAll(
                () -> assertEquals(
                        1.0,
                        results("workload_start", outcome)
                ),

                () -> assertEquals(
                        1,
                        duration("workload_start", outcome).count()
                ),

                () -> assertEquals(
                        12.0,
                        duration("workload_start", outcome)
                                .totalTime(TimeUnit.SECONDS),
                        0.001
                ),

                () -> assertEquals(
                        0.0,
                        results("workload_start",
                                status == CommandAttemptStatus.FAILED
                                        ? "succeeded"
                                        : "failed")
                ),

                () -> assertEquals(
                        0.0,
                        results("workload_stop", outcome)
                )
        );
    }

    @Test
    void shouldNotCountReplayedResult() {

        CommandResultRequest request = successRequest();

        when(resultTransaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                request
        )).thenReturn(response(CommandAttemptStatus.SUCCEEDED, true));

        report(request);

        verifyNoInteractions(commandRepository);

        assertEquals(0.0, results("workload_start", "succeeded"));
    }

    @Test
    void shouldReturnResultWhenCommandCannotBeReadForMetrics() {

        CommandResultRequest request = successRequest();
        CommandResultResponse expected =
                response(CommandAttemptStatus.SUCCEEDED, false);

        when(resultTransaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                request
        )).thenReturn(expected);

        when(commandRepository.findById(COMMAND_ID))
                .thenThrow(new DataAccessResourceFailureException(
                        "database unavailable"
                ));

        assertSame(expected, report(request));

        assertEquals(0.0, results("no_op", "succeeded"));
    }

    @Test
    void shouldCountClockStepBackAsZeroDuration() {

        CommandResultRequest request = successRequest();

        when(resultTransaction.reportResult(
                NODE_ID,
                COMMAND_ID,
                CREDENTIAL,
                request
        )).thenReturn(response(CommandAttemptStatus.SUCCEEDED, false));

        Command command = command(
                CommandType.NO_OP,
                FINISHED_AT.plusSeconds(3)
        );

        when(commandRepository.findById(COMMAND_ID))
                .thenReturn(Optional.of(command));

        report(request);

        assertAll(
                () -> assertEquals(
                        1,
                        duration("no_op", "succeeded").count()
                ),

                () -> assertEquals(
                        0.0,
                        duration("no_op", "succeeded")
                                .totalTime(TimeUnit.SECONDS)
                )
        );
    }
}
