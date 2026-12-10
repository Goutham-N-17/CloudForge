package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandType;

import com.cloudforge.controlplane.command.dto.CommandCreationRequest;
import com.cloudforge.controlplane.command.dto.CommandCreationResult;
import com.cloudforge.controlplane.command.exception.CommandCreationException;
import com.cloudforge.controlplane.command.exception.CommandIdempotencyViolationClassifier;
import com.cloudforge.controlplane.command.validation.CommandPayloadValidator;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.hibernate.exception.ConstraintViolationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.InOrder;

import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandCreationServiceTest {

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final Instant NOW =
            Instant.parse("2026-12-10T08:00:00Z");

    private CommandPayloadValidator payloadValidator;

    private CommandCreationTransaction creationTransaction;

    private CommandCreationService creationService;

    private CommandCreationRequest request;

    // ========================================================
    // A. Test initialization
    // ========================================================

    @BeforeEach
    void setUp() {

        payloadValidator =
                mock(CommandPayloadValidator.class);

        creationTransaction =
                mock(CommandCreationTransaction.class);

        creationService = new CommandCreationService(
                payloadValidator,
                creationTransaction,
                new CommandIdempotencyViolationClassifier()
        );

        request = CommandCreationRequest.withDefaults(
                UUID.randomUUID(),
                CommandType.NO_OP,
                MAPPER.createObjectNode()
                        .put("message", "Creation service test"),
                UUID.randomUUID()
        );
    }

    private CommandCreationResult result(
            boolean newlyCreated
    ) {

        return new CommandCreationResult(
                UUID.randomUUID(),
                request.nodeId(),
                request.commandType(),
                request.idempotencyKey(),
                CommandStatus.PENDING,
                0,
                request.maxAttempts(),
                NOW,
                NOW.plusSeconds(300),
                NOW,
                null,
                newlyCreated
        );
    }

    private RuntimeException databaseViolation(
            String sqlState,
            String constraintName
    ) {

        return new DataIntegrityViolationException(
                "Test persistence failure",

                new ConstraintViolationException(
                        "Test constraint violation",

                        new SQLException(
                                "Test database failure",
                                sqlState
                        ),

                        constraintName
                )
        );
    }

    private RuntimeException idempotencyViolation() {

        return databaseViolation(
                "23505",
                "uq_commands_idempotency_key"
        );
    }

    // ========================================================
    // B. Successful creation and ordinary replay
    // ========================================================

    @Test
    void shouldReturnSuccessfullyCreatedCommand() {

        CommandCreationResult expected =
                result(true);

        when(creationTransaction.create(request))
                .thenReturn(expected);

        CommandCreationResult actual =
                creationService.create(request);

        assertSame(expected, actual);

        assertTrue(actual.newlyCreated());

        InOrder order = inOrder(
                payloadValidator,
                creationTransaction
        );

        order.verify(payloadValidator)
                .validate(request);

        order.verify(creationTransaction)
                .create(request);

        verifyNoMoreInteractions(
                payloadValidator,
                creationTransaction
        );
    }

    @Test
    void shouldReturnOrdinaryIdempotentReplay() {

        CommandCreationResult expected =
                result(false);

        when(creationTransaction.create(request))
                .thenReturn(expected);

        CommandCreationResult actual =
                creationService.create(request);

        assertSame(expected, actual);

        assertTrue(actual.isIdempotentReplay());

        verify(payloadValidator).validate(request);

        verify(creationTransaction).create(request);

        verify(creationTransaction, never())
                .recoverIdempotencyCollision(any());
    }

    // ========================================================
    // C. Input validation
    // ========================================================

    @Test
    void shouldRejectNullRequestBeforeValidation() {

        assertThrows(
                NullPointerException.class,
                () -> creationService.create(null)
        );

        verifyNoInteractions(
                payloadValidator,
                creationTransaction
        );
    }

    @Test
    void shouldRejectInvalidPayloadBeforeTransaction() {

        IllegalArgumentException failure =
                new IllegalArgumentException(
                        "Invalid command payload"
                );

        doThrow(failure)
                .when(payloadValidator)
                .validate(request);

        IllegalArgumentException actual =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> creationService.create(request)
                );

        assertSame(failure, actual);

        verify(payloadValidator).validate(request);

        verifyNoInteractions(creationTransaction);
    }

    @Test
    void shouldNotRecoverFailureFromPayloadValidation() {

        RuntimeException failure =
                idempotencyViolation();

        doThrow(failure)
                .when(payloadValidator)
                .validate(request);

        RuntimeException actual =
                assertThrows(
                        RuntimeException.class,
                        () -> creationService.create(request)
                );

        assertSame(failure, actual);

        verifyNoInteractions(creationTransaction);
    }

    // ========================================================
    // D. Recognized idempotency collision recovery
    // ========================================================

    @Test
    void shouldRecoverCompatibleWinningCommand() {

        RuntimeException failure =
                idempotencyViolation();

        CommandCreationResult expected =
                result(false);

        when(creationTransaction.create(request))
                .thenThrow(failure);

        when(creationTransaction
                .recoverIdempotencyCollision(request))
                .thenReturn(Optional.of(expected));

        CommandCreationResult actual =
                creationService.create(request);

        assertSame(expected, actual);

        assertFalse(actual.newlyCreated());

        assertTrue(actual.isIdempotentReplay());

        InOrder order = inOrder(
                payloadValidator,
                creationTransaction
        );

        order.verify(payloadValidator)
                .validate(request);

        order.verify(creationTransaction)
                .create(request);

        order.verify(creationTransaction)
                .recoverIdempotencyCollision(request);

        verifyNoMoreInteractions(
                payloadValidator,
                creationTransaction
        );
    }

    @Test
    void shouldRejectIncompatibleWinningCommand() {

        RuntimeException failure =
                idempotencyViolation();

        CommandCreationException conflict =
                new CommandCreationException(
                        CommandCreationException.Reason
                                .IDEMPOTENCY_CONFLICT
                );

        when(creationTransaction.create(request))
                .thenThrow(failure);

        when(creationTransaction
                .recoverIdempotencyCollision(request))
                .thenThrow(conflict);

        CommandCreationException actual =
                assertThrows(
                        CommandCreationException.class,
                        () -> creationService.create(request)
                );

        assertSame(conflict, actual);

        assertEquals(
                CommandCreationException.Reason
                        .IDEMPOTENCY_CONFLICT,
                actual.getReason()
        );

        verify(creationTransaction, times(1))
                .create(request);

        verify(creationTransaction, times(1))
                .recoverIdempotencyCollision(request);
    }

    @Test
    void shouldPreserveOriginalFailureWhenWinnerIsMissing() {

        RuntimeException failure =
                idempotencyViolation();

        when(creationTransaction.create(request))
                .thenThrow(failure);

        when(creationTransaction
                .recoverIdempotencyCollision(request))
                .thenReturn(Optional.empty());

        RuntimeException actual =
                assertThrows(
                        RuntimeException.class,
                        () -> creationService.create(request)
                );

        assertSame(failure, actual);

        verify(creationTransaction, times(1))
                .create(request);

        verify(creationTransaction, times(1))
                .recoverIdempotencyCollision(request);
    }

    @Test
    void shouldPropagateRecoveryTransactionFailure() {

        RuntimeException originalFailure =
                idempotencyViolation();

        RuntimeException recoveryFailure =
                new IllegalStateException(
                        "Recovery transaction failed"
                );

        when(creationTransaction.create(request))
                .thenThrow(originalFailure);

        when(creationTransaction
                .recoverIdempotencyCollision(request))
                .thenThrow(recoveryFailure);

        RuntimeException actual =
                assertThrows(
                        RuntimeException.class,
                        () -> creationService.create(request)
                );

        assertSame(recoveryFailure, actual);

        verify(creationTransaction, times(1))
                .create(request);

        verify(creationTransaction, times(1))
                .recoverIdempotencyCollision(request);
    }

    // ========================================================
    // E. Unrelated failures
    // ========================================================

    @Test
    void shouldNotRecoverPrimaryKeyViolation() {

        RuntimeException failure =
                databaseViolation(
                        "23505",
                        "pk_commands"
                );

        when(creationTransaction.create(request))
                .thenThrow(failure);

        RuntimeException actual =
                assertThrows(
                        RuntimeException.class,
                        () -> creationService.create(request)
                );

        assertSame(failure, actual);

        verify(creationTransaction, never())
                .recoverIdempotencyCollision(any());
    }

    @Test
    void shouldNotRecoverForeignKeyViolation() {

        RuntimeException failure =
                databaseViolation(
                        "23503",
                        "test_foreign_key"
                );

        when(creationTransaction.create(request))
                .thenThrow(failure);

        RuntimeException actual =
                assertThrows(
                        RuntimeException.class,
                        () -> creationService.create(request)
                );

        assertSame(failure, actual);

        verify(creationTransaction, never())
                .recoverIdempotencyCollision(any());
    }

    @Test
    void shouldNotRecoverOrdinaryDomainConflict() {

        CommandCreationException failure =
                new CommandCreationException(
                        CommandCreationException.Reason
                                .IDEMPOTENCY_CONFLICT
                );

        when(creationTransaction.create(request))
                .thenThrow(failure);

        CommandCreationException actual =
                assertThrows(
                        CommandCreationException.class,
                        () -> creationService.create(request)
                );

        assertSame(failure, actual);

        verify(creationTransaction, never())
                .recoverIdempotencyCollision(any());
    }

    @Test
    void shouldNotRecoverNodeEligibilityFailure() {

        CommandCreationException failure =
                new CommandCreationException(
                        CommandCreationException.Reason
                                .NODE_NOT_ELIGIBLE
                );

        when(creationTransaction.create(request))
                .thenThrow(failure);

        CommandCreationException actual =
                assertThrows(
                        CommandCreationException.class,
                        () -> creationService.create(request)
                );

        assertSame(failure, actual);

        verify(creationTransaction, never())
                .recoverIdempotencyCollision(any());
    }

    @Test
    void shouldNotRecoverUnexpectedRuntimeFailure() {

        RuntimeException failure =
                new IllegalStateException(
                        "Unexpected infrastructure failure"
                );

        when(creationTransaction.create(request))
                .thenThrow(failure);

        RuntimeException actual =
                assertThrows(
                        RuntimeException.class,
                        () -> creationService.create(request)
                );

        assertSame(failure, actual);

        verify(creationTransaction, times(1))
                .create(request);

        verify(creationTransaction, never())
                .recoverIdempotencyCollision(any());
    }

    // ========================================================
    // F. Constructor dependency validation
    // ========================================================

    @Test
    void shouldRejectNullPayloadValidator() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandCreationService(
                        null,
                        creationTransaction,
                        new CommandIdempotencyViolationClassifier()
                )
        );
    }

    @Test
    void shouldRejectNullCreationTransaction() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandCreationService(
                        payloadValidator,
                        null,
                        new CommandIdempotencyViolationClassifier()
                )
        );
    }

    @Test
    void shouldRejectNullViolationClassifier() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandCreationService(
                        payloadValidator,
                        creationTransaction,
                        null
                )
        );
    }
}