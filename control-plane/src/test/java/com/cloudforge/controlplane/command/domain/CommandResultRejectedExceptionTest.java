package com.cloudforge.controlplane.command.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

class CommandResultRejectedExceptionTest {

    // ========================================================
    // A. Expected diagnostic contract
    // ========================================================

    private static final String MESSAGE_PREFIX =
            "Command result submission rejected: ";

    // ========================================================
    // B. Rejection reason preservation — 13 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandResultRejectionReason.class)
    void shouldPreserveExactRejectionReason(
            CommandResultRejectionReason reason
    ) {

        CommandResultRejectedException exception =
                new CommandResultRejectedException(
                        reason
                );

        assertAll(
                () -> assertSame(
                        reason,
                        exception.reason()
                ),

                () -> assertNotNull(
                        exception.reason()
                ),

                () -> assertNull(
                        exception.getCause()
                )
        );
    }

    // ========================================================
    // C. Sanitized diagnostic messages — 13 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandResultRejectionReason.class)
    void shouldExposeOnlySanitizedDiagnosticMessage(
            CommandResultRejectionReason reason
    ) {

        CommandResultRejectedException exception =
                new CommandResultRejectedException(
                        reason
                );

        String expectedMessage =
                MESSAGE_PREFIX + reason.name();

        String expectedDiagnostic =
                CommandResultRejectedException.class
                        .getName()
                        + ": "
                        + expectedMessage;

        assertAll(
                () -> assertEquals(
                        expectedMessage,
                        exception.getMessage()
                ),

                () -> assertEquals(
                        expectedMessage,
                        exception.getLocalizedMessage()
                ),

                () -> assertEquals(
                        expectedDiagnostic,
                        exception.toString()
                ),

                () -> assertNull(
                        exception.getCause()
                ),

                () -> assertEquals(
                        0,
                        exception.getSuppressed().length
                )
        );
    }

    // ========================================================
    // D. Null rejection reason — 1 test
    // ========================================================

    @Test
    void shouldRejectNullRejectionReason() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new CommandResultRejectedException(
                                null
                        )
                );

        assertEquals(
                "Command result rejection reason is required",
                exception.getMessage()
        );
    }

    // ========================================================
    // E. Unchecked exception inheritance — 1 test
    // ========================================================

    @Test
    void shouldExtendRuntimeException() {

        CommandResultRejectedException exception =
                new CommandResultRejectedException(
                        CommandResultRejectionReason
                                .LEASE_EXPIRED
                );

        assertInstanceOf(
                RuntimeException.class,
                exception
        );
    }

    // ========================================================
    // F. Exception propagation — 1 test
    // ========================================================

    @Test
    void shouldPreserveReasonWhenCaughtAsRuntimeException() {

        RuntimeException caught =
                assertThrows(
                        RuntimeException.class,
                        () -> {
                            throw new CommandResultRejectedException(
                                    CommandResultRejectionReason
                                            .STALE_ATTEMPT
                            );
                        }
                );

        CommandResultRejectedException exception =
                assertInstanceOf(
                        CommandResultRejectedException.class,
                        caught
                );

        assertAll(
                () -> assertSame(
                        CommandResultRejectionReason
                                .STALE_ATTEMPT,
                        exception.reason()
                ),

                () -> assertEquals(
                        MESSAGE_PREFIX + "STALE_ATTEMPT",
                        exception.getMessage()
                ),

                () -> assertNull(
                        exception.getCause()
                )
        );
    }

    // ========================================================
    // G. Sensitive cause protection — 2 tests
    // ========================================================

    @Test
    void shouldPreventAttachingSensitiveUnderlyingCause() {

        CommandResultRejectedException exception =
                new CommandResultRejectedException(
                        CommandResultRejectionReason
                                .INVALID_LEASE_TOKEN
                );

        String sensitiveMarker =
                "PRIVATE_LEASE_TOKEN_DIAGNOSTIC";

        RuntimeException sensitiveCause =
                new RuntimeException(
                        sensitiveMarker
                );

        assertThrows(
                IllegalStateException.class,
                () -> exception.initCause(
                        sensitiveCause
                )
        );

        assertAll(
                () -> assertNull(
                        exception.getCause()
                ),

                () -> assertFalse(
                        exception.getMessage()
                                .contains(sensitiveMarker)
                ),

                () -> assertFalse(
                        exception.toString()
                                .contains(sensitiveMarker)
                )
        );
    }

    @Test
    void shouldPreventReplacingInitializedNullCause() {

        CommandResultRejectedException exception =
                new CommandResultRejectedException(
                        CommandResultRejectionReason
                                .RESULT_MISMATCH
                );

        assertThrows(
                IllegalStateException.class,
                () -> exception.initCause(null)
        );

        assertNull(
                exception.getCause()
        );
    }

    // ========================================================
    // H. Independent exception instances — 1 test
    // ========================================================

    @Test
    void shouldKeepIndependentExceptionMetadata() {

        CommandResultRejectedException first =
                new CommandResultRejectedException(
                        CommandResultRejectionReason
                                .COMMAND_EXPIRED
                );

        CommandResultRejectedException second =
                new CommandResultRejectedException(
                        CommandResultRejectionReason
                                .LEASE_EXPIRED
                );

        assertAll(
                () -> assertNotSame(
                        first,
                        second
                ),

                () -> assertSame(
                        CommandResultRejectionReason
                                .COMMAND_EXPIRED,
                        first.reason()
                ),

                () -> assertSame(
                        CommandResultRejectionReason
                                .LEASE_EXPIRED,
                        second.reason()
                ),

                () -> assertNotEquals(
                        first.getMessage(),
                        second.getMessage()
                )
        );
    }

    // ========================================================
    // I. Metadata stability — 1 test
    // ========================================================

    @Test
    void shouldPreserveMetadataAcrossRepeatedAccess() {

        CommandResultRejectionReason reason =
                CommandResultRejectionReason
                        .REGISTRATION_EPOCH_MISMATCH;

        CommandResultRejectedException exception =
                new CommandResultRejectedException(
                        reason
                );

        String originalMessage =
                exception.getMessage();

        String originalDiagnostic =
                exception.toString();

        for (int index = 0; index < 10; index++) {

            assertAll(
                    () -> assertSame(
                            reason,
                            exception.reason()
                    ),

                    () -> assertEquals(
                            originalMessage,
                            exception.getMessage()
                    ),

                    () -> assertEquals(
                            originalDiagnostic,
                            exception.toString()
                    ),

                    () -> assertNull(
                            exception.getCause()
                    )
            );
        }
    }
}