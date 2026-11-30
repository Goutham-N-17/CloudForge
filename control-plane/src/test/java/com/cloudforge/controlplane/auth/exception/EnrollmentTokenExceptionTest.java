
package com.cloudforge.controlplane.auth.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.Arrays;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

import static com.cloudforge.controlplane.auth.exception
        .EnrollmentTokenException.Reason;

/**
 * Unit tests for enrollment domain exceptions.
 *
 * No Spring context or database is required.
 */
class EnrollmentTokenExceptionTest {

    private static final String GENERIC_MESSAGE =
            "Enrollment token is invalid or unavailable";


    @Test
    @DisplayName("Enrollment exception must be unchecked")
    void shouldBeRuntimeException() {

        EnrollmentTokenException exception =
                new EnrollmentTokenException(
                        Reason.INVALID_TOKEN
                );

        assertInstanceOf(
                RuntimeException.class,
                exception
        );
    }


    @Test
    @DisplayName("Exception must preserve its internal failure reason")
    void shouldPreserveFailureReason() {

        EnrollmentTokenException exception =
                new EnrollmentTokenException(
                        Reason.TOKEN_EXPIRED
                );

        assertEquals(
                Reason.TOKEN_EXPIRED,
                exception.getReason()
        );
    }


    @Test
    @DisplayName("Exception must expose its predefined safe message")
    void shouldReturnSafeMessage() {

        EnrollmentTokenException exception =
                new EnrollmentTokenException(
                        Reason.INVALID_LIFETIME
                );

        assertEquals(
                "Enrollment token lifetime is outside the allowed range",
                exception.getMessage()
        );
    }


    @Test
    @DisplayName("Every failure reason must define a nonblank message")
    void shouldDefineMessagesForAllReasons() {

        for (Reason reason : Reason.values()) {

            assertNotNull(
                    reason.getSafeMessage()
            );

            assertFalse(
                    reason.getSafeMessage().isBlank()
            );

            EnrollmentTokenException exception =
                    new EnrollmentTokenException(reason);

            assertEquals(
                    reason.getSafeMessage(),
                    exception.getMessage()
            );
        }
    }


    @Test
    @DisplayName("Invalid token must use a generic rejection message")
    void shouldUseGenericMessageForInvalidToken() {

        assertEquals(
                GENERIC_MESSAGE,
                new EnrollmentTokenException(
                        Reason.INVALID_TOKEN
                ).getMessage()
        );
    }


    @Test
    @DisplayName("Expired token must use a generic rejection message")
    void shouldUseGenericMessageForExpiredToken() {

        assertEquals(
                GENERIC_MESSAGE,
                new EnrollmentTokenException(
                        Reason.TOKEN_EXPIRED
                ).getMessage()
        );
    }


    @Test
    @DisplayName("Consumed token must use a generic rejection message")
    void shouldUseGenericMessageForConsumedToken() {

        assertEquals(
                GENERIC_MESSAGE,
                new EnrollmentTokenException(
                        Reason.TOKEN_CONSUMED
                ).getMessage()
        );
    }


    @Test
    @DisplayName("Revoked token must use a generic rejection message")
    void shouldUseGenericMessageForRevokedToken() {

        assertEquals(
                GENERIC_MESSAGE,
                new EnrollmentTokenException(
                        Reason.TOKEN_REVOKED
                ).getMessage()
        );
    }


    @Test
    @DisplayName("Token lifecycle failures must not reveal different public messages")
    void shouldUseIdenticalLifecycleFailureMessages() {

        Reason[] lifecycleFailures = {

                Reason.INVALID_TOKEN,

                Reason.TOKEN_EXPIRED,

                Reason.TOKEN_CONSUMED,

                Reason.TOKEN_REVOKED
        };

        Set<String> messages =
                Arrays.stream(lifecycleFailures)

                        .map(EnrollmentTokenException::new)

                        .map(Throwable::getMessage)

                        .collect(Collectors.toSet());

        assertEquals(
                Set.of(GENERIC_MESSAGE),
                messages
        );
    }


    @Test
    @DisplayName("Null failure reason must be rejected")
    void shouldRejectNullFailureReason() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new EnrollmentTokenException(null)
                );

        assertEquals(
                "Enrollment failure reason is required",
                exception.getMessage()
        );
    }
}
