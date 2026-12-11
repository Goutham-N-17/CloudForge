package com.cloudforge.controlplane.command.service;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.dto.CommandClaimResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandClaimServiceTest {

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final String CREDENTIAL =
            "synthetic-test-credential";

    private static final CommandClaimRequest REQUEST =
            new CommandClaimRequest(1L);

    private CommandClaimTransaction transaction;

    private CommandClaimService service;

    @BeforeEach
    void setUp() {

        transaction =
                mock(CommandClaimTransaction.class);

        service =
                new CommandClaimService(transaction);
    }

    // ========================================================
    // A. Dependency validation
    // ========================================================

    @Test
    void shouldRejectMissingTransactionDependency() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandClaimService(null)
        );
    }

    // ========================================================
    // B. Input validation
    // ========================================================

    @Test
    void shouldRejectMissingNodeId() {

        assertThrows(
                NullPointerException.class,
                () -> service.claim(
                        null,
                        CREDENTIAL,
                        REQUEST
                )
        );

        verifyNoInteractions(transaction);
    }

    @Test
    void shouldRejectMissingRequest() {

        assertThrows(
                NullPointerException.class,
                () -> service.claim(
                        NODE_ID,
                        CREDENTIAL,
                        null
                )
        );

        verifyNoInteractions(transaction);
    }

    // ========================================================
    // C. Delegation
    // ========================================================

    @Test
    void shouldReturnSuccessfulClaimResponse() {

        CommandClaimResponse response =
                mock(CommandClaimResponse.class);

        when(
                transaction.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenReturn(Optional.of(response));

        Optional<CommandClaimResponse> result =
                service.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                );

        assertSame(response, result.orElseThrow());

        verify(transaction).claim(
                NODE_ID,
                CREDENTIAL,
                REQUEST
        );

        verifyNoMoreInteractions(transaction);
    }

    @Test
    void shouldReturnEmptyClaimResult() {

        when(
                transaction.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenReturn(Optional.empty());

        assertTrue(
                service.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                ).isEmpty()
        );
    }

    @Test
    void shouldDelegateCredentialValidation() {

        when(
                transaction.claim(
                        NODE_ID,
                        null,
                        REQUEST
                )
        ).thenThrow(
                new IllegalStateException(
                        "Simulated authentication failure"
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> service.claim(
                        NODE_ID,
                        null,
                        REQUEST
                )
        );

        verify(transaction).claim(
                NODE_ID,
                null,
                REQUEST
        );
    }

    // ========================================================
    // D. Transaction failure handling
    // ========================================================

    @Test
    void shouldPropagateTransactionFailureUnchanged() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Transaction failed"
                );

        when(
                transaction.claim(
                        NODE_ID,
                        CREDENTIAL,
                        REQUEST
                )
        ).thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> service.claim(
                                NODE_ID,
                                CREDENTIAL,
                                REQUEST
                        )
                )
        );

        verify(transaction, times(1)).claim(
                NODE_ID,
                CREDENTIAL,
                REQUEST
        );
    }

    // ========================================================
    // E. Transaction boundary declaration
    // ========================================================

    @Test
    void shouldDeclareNeverTransactionPropagation()
            throws Exception {

        Transactional annotation =
                CommandClaimService.class
                        .getMethod(
                                "claim",
                                UUID.class,
                                String.class,
                                CommandClaimRequest.class
                        )
                        .getAnnotation(
                                Transactional.class
                        );

        assertNotNull(annotation);

        assertEquals(
                Propagation.NEVER,
                annotation.propagation()
        );
    }
}