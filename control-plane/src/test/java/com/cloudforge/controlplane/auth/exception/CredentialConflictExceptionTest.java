
package com.cloudforge.controlplane.auth.exception;

import com.cloudforge.controlplane.auth.exception
        .CredentialConflictException.Reason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class CredentialConflictExceptionTest {


    @ParameterizedTest
    @EnumSource(Reason.class)
    void shouldPreserveReasonAndSafeMessage(
            Reason reason
    ) {

        CredentialConflictException exception =
                new CredentialConflictException(reason);

        assertSame(
                reason,
                exception.getReason()
        );

        assertEquals(
                reason.getSafeMessage(),
                exception.getMessage()
        );

        assertFalse(
                exception.getMessage().isBlank()
        );

        assertNull(exception.getCause());
    }


    @Test
    void shouldRejectNullReason() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,

                        () -> new CredentialConflictException(
                                null
                        )
                );

        assertEquals(
                "Credential failure reason is required",
                exception.getMessage()
        );
    }


    @Test
    void shouldBeUncheckedException() {

        CredentialConflictException exception =
                new CredentialConflictException(
                        Reason.ACTIVE_CREDENTIAL_EXISTS
                );

        assertInstanceOf(
                RuntimeException.class,
                exception
        );
    }


    @Test
    void shouldProvideDistinctFailureMessages() {

        long distinctMessages =
                Arrays.stream(Reason.values())

                        .map(Reason::getSafeMessage)

                        .distinct()

                        .count();

        assertEquals(
                Reason.values().length,
                distinctMessages
        );
    }


    @Test
    void shouldUseExpectedActiveCredentialConflictMessage() {

        CredentialConflictException exception =
                new CredentialConflictException(
                        Reason.ACTIVE_CREDENTIAL_EXISTS
                );

        assertEquals(
                "Node already has an active credential",
                exception.getMessage()
        );
    }


    @Test
    void shouldSupportStructuredExceptionHandling() {

        CredentialConflictException exception =
                assertThrows(
                        CredentialConflictException.class,

                        () -> {

                            throw new CredentialConflictException(
                                    Reason.ACTIVE_CREDENTIAL_NOT_FOUND
                            );
                        }
                );

        assertEquals(
                Reason.ACTIVE_CREDENTIAL_NOT_FOUND,
                exception.getReason()
        );
    }
}
