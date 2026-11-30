
package com.cloudforge.controlplane.auth.exception;

import com.cloudforge.controlplane.auth.exception
        .AuthenticationException.Reason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class AuthenticationExceptionTest {

    @ParameterizedTest
    @EnumSource(Reason.class)
    void shouldPreserveReasonAndGenericMessage(
            Reason reason
    ) {

        AuthenticationException exception =
                new AuthenticationException(reason);

        assertSame(
                reason,
                exception.getReason()
        );

        assertEquals(
                "Node authentication failed",
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }


    @Test
    void shouldRejectNullReason() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new AuthenticationException(null)
                );

        assertEquals(
                "Authentication failure reason is required",
                exception.getMessage()
        );
    }


    @Test
    void shouldBeUncheckedException() {

        AuthenticationException exception =
                new AuthenticationException(
                        Reason.INVALID_CREDENTIAL
                );

        assertInstanceOf(
                RuntimeException.class,
                exception
        );
    }


    @Test
    void shouldUseIdenticalMessagesForAllReasons() {

        long distinctMessages =
                Arrays.stream(Reason.values())
                        .map(AuthenticationException::new)
                        .map(Throwable::getMessage)
                        .distinct()
                        .count();

        assertEquals(1L, distinctMessages);
    }


    @Test
    void shouldSupportStructuredExceptionHandling() {

        AuthenticationException exception =
                assertThrows(
                        AuthenticationException.class,

                        () -> {
                            throw new AuthenticationException(
                                    Reason.MALFORMED_CREDENTIAL
                            );
                        }
                );

        assertEquals(
                Reason.MALFORMED_CREDENTIAL,
                exception.getReason()
        );
    }
}
