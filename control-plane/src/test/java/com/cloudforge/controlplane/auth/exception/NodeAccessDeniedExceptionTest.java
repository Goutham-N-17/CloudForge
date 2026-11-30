
package com.cloudforge.controlplane.auth.exception;

import com.cloudforge.controlplane.auth.exception
        .NodeAccessDeniedException.Reason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class NodeAccessDeniedExceptionTest {

    @ParameterizedTest
    @EnumSource(Reason.class)
    void shouldPreserveReasonAndGenericMessage(
            Reason reason
    ) {

        NodeAccessDeniedException exception =
                new NodeAccessDeniedException(reason);

        assertSame(
                reason,
                exception.getReason()
        );

        assertEquals(
                "Node access denied",
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }


    @Test
    void shouldRejectNullReason() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new NodeAccessDeniedException(null)
                );

        assertEquals(
                "Access denial reason is required",
                exception.getMessage()
        );
    }


    @Test
    void shouldBeUncheckedException() {

        NodeAccessDeniedException exception =
                new NodeAccessDeniedException(
                        Reason.NODE_DISABLED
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
                        .map(NodeAccessDeniedException::new)
                        .map(Throwable::getMessage)
                        .distinct()
                        .count();

        assertEquals(1L, distinctMessages);
    }


    @Test
    void shouldSupportStructuredExceptionHandling() {

        NodeAccessDeniedException exception =
                assertThrows(
                        NodeAccessDeniedException.class,

                        () -> {
                            throw new NodeAccessDeniedException(
                                    Reason.NODE_MISMATCH
                            );
                        }
                );

        assertEquals(
                Reason.NODE_MISMATCH,
                exception.getReason()
        );
    }


    @Test
    void shouldDistinguishAuthenticationAndAccessDenial() {

        RuntimeException authenticationFailure =
                new AuthenticationException(
                        AuthenticationException.Reason
                                .INVALID_CREDENTIAL
                );

        RuntimeException accessDenied =
                new NodeAccessDeniedException(
                        Reason.NODE_MISMATCH
                );

        assertNotEquals(
                authenticationFailure.getClass(),
                accessDenied.getClass()
        );

        assertNotEquals(
                authenticationFailure.getMessage(),
                accessDenied.getMessage()
        );
    }
}
