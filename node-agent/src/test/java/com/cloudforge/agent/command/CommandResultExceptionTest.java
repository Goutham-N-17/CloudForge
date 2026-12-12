package com.cloudforge.agent.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

class CommandResultExceptionTest {

    // ========================================================
    // A. Expected diagnostic contract
    // ========================================================

    private static final String MESSAGE_PREFIX =
            "Command result submission failed: ";

    // ========================================================
    // B. Construction without HTTP status — 15 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandResultFailureReason.class)
    void shouldConstructWithoutHttpStatus(
            CommandResultFailureReason reason
    ) {

        CommandResultException exception =
                new CommandResultException(reason);

        assertAll(
                () -> assertSame(
                        reason,
                        exception.reason()
                ),

                () -> assertEquals(
                        OptionalInt.empty(),
                        exception.httpStatus()
                ),

                () -> assertFalse(
                        exception.httpStatus().isPresent()
                ),

                () -> assertEquals(
                        MESSAGE_PREFIX + reason.name(),
                        exception.getMessage()
                ),

                () -> assertNull(exception.getCause())
        );
    }

    // ========================================================
    // C. Construction with HTTP status — 15 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandResultFailureReason.class)
    void shouldConstructWithHttpStatus(
            CommandResultFailureReason reason
    ) {

        CommandResultException exception =
                new CommandResultException(
                        reason,
                        500
                );

        assertAll(
                () -> assertSame(
                        reason,
                        exception.reason()
                ),

                () -> assertTrue(
                        exception.httpStatus().isPresent()
                ),

                () -> assertEquals(
                        500,
                        exception.httpStatus().getAsInt()
                ),

                () -> assertEquals(
                        MESSAGE_PREFIX + reason.name(),
                        exception.getMessage()
                ),

                () -> assertNull(exception.getCause())
        );
    }

    // ========================================================
    // D. Submission uncertainty delegation — 15 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandResultFailureReason.class)
    void shouldDelegateSubmissionUncertaintyToReason(
            CommandResultFailureReason reason
    ) {

        CommandResultException withoutStatus =
                new CommandResultException(reason);

        CommandResultException withStatus =
                new CommandResultException(
                        reason,
                        409
                );

        boolean expected =
                reason.isSubmissionOutcomeUncertain();

        assertAll(
                () -> assertEquals(
                        expected,
                        withoutStatus
                                .isSubmissionOutcomeUncertain()
                ),

                () -> assertEquals(
                        expected,
                        withStatus
                                .isSubmissionOutcomeUncertain()
                )
        );
    }

    // ========================================================
    // E. Sanitized exception messages — 15 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandResultFailureReason.class)
    void shouldExposeOnlySanitizedFailureMessage(
            CommandResultFailureReason reason
    ) {

        CommandResultException exception =
                new CommandResultException(
                        reason,
                        503
                );

        String expectedMessage =
                MESSAGE_PREFIX + reason.name();

        String expectedDiagnostic =
                CommandResultException.class.getName()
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
    // F. Valid HTTP status boundaries — 10 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            100,
            101,
            200,
            204,
            301,
            400,
            409,
            429,
            500,
            599
    })
    void shouldAcceptValidHttpStatusRange(
            int status
    ) {

        CommandResultException exception =
                new CommandResultException(
                        CommandResultFailureReason
                                .UNEXPECTED_HTTP_STATUS,
                        status
                );

        assertAll(
                () -> assertTrue(
                        exception.httpStatus().isPresent()
                ),

                () -> assertEquals(
                        status,
                        exception.httpStatus().getAsInt()
                )
        );
    }

    // ========================================================
    // G. Invalid HTTP status boundaries — 10 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1000,
            -100,
            -1,
            0,
            1,
            99,
            600,
            1000,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidHttpStatusRange(
            int status
    ) {

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new CommandResultException(
                                CommandResultFailureReason
                                        .SERVER_ERROR,
                                status
                        )
                );

        assertEquals(
                "Invalid HTTP status code",
                exception.getMessage()
        );
    }

    // ========================================================
    // H. Null failure reason validation — 2 tests
    // ========================================================

    @Test
    void shouldRejectNullFailureReasonWithoutStatus() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new CommandResultException(null)
                );

        assertEquals(
                "Command result failure reason is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectNullFailureReasonWithStatus() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,
                        () -> new CommandResultException(
                                null,
                                500
                        )
                );

        assertEquals(
                "Command result failure reason is required",
                exception.getMessage()
        );
    }

    // ========================================================
    // I. Exception inheritance — 2 tests
    // ========================================================

    @Test
    void shouldExtendIOException() {

        CommandResultException exception =
                new CommandResultException(
                        CommandResultFailureReason
                                .TRANSPORT_FAILURE
                );

        assertInstanceOf(
                IOException.class,
                exception
        );
    }

    @Test
    void shouldSupportCatchingAsIOException() {

        IOException caught =
                assertThrows(
                        IOException.class,
                        () -> {
                            throw new CommandResultException(
                                    CommandResultFailureReason
                                            .REQUEST_TIMEOUT
                            );
                        }
                );

        CommandResultException exception =
                assertInstanceOf(
                        CommandResultException.class,
                        caught
                );

        assertAll(
                () -> assertSame(
                        CommandResultFailureReason
                                .REQUEST_TIMEOUT,
                        exception.reason()
                ),

                () -> assertTrue(
                        exception
                                .isSubmissionOutcomeUncertain()
                )
        );
    }

    // ========================================================
    // J. Exception cause protection — 2 tests
    // ========================================================

    @Test
    void shouldPreventAttachingSensitiveExceptionCause() {

        CommandResultException exception =
                new CommandResultException(
                        CommandResultFailureReason
                                .TRANSPORT_FAILURE
                );

        IOException sensitiveCause =
                new IOException(
                        "PRIVATE_TRANSPORT_FAILURE_MARKER"
                );

        assertThrows(
                IllegalStateException.class,
                () -> exception.initCause(sensitiveCause)
        );

        assertAll(
                () -> assertNull(
                        exception.getCause()
                ),

                () -> assertFalse(
                        exception.toString().contains(
                                "PRIVATE_TRANSPORT_FAILURE_MARKER"
                        )
                )
        );
    }

    @Test
    void shouldPreventReplacingInitializedNullCause() {

        CommandResultException exception =
                new CommandResultException(
                        CommandResultFailureReason
                                .INVALID_RESPONSE,
                        200
                );

        assertThrows(
                IllegalStateException.class,
                () -> exception.initCause(null)
        );

        assertNull(exception.getCause());
    }

    // ========================================================
    // K. Diagnostic representation — 2 tests
    // ========================================================

    @Test
    void shouldExposeDefinitiveRejectionMetadata() {

        CommandResultException exception =
                new CommandResultException(
                        CommandResultFailureReason
                                .RESULT_CONFLICT,
                        409
                );

        assertAll(
                () -> assertSame(
                        CommandResultFailureReason
                                .RESULT_CONFLICT,
                        exception.reason()
                ),

                () -> assertEquals(
                        OptionalInt.of(409),
                        exception.httpStatus()
                ),

                () -> assertFalse(
                        exception
                                .isSubmissionOutcomeUncertain()
                ),

                () -> assertEquals(
                        MESSAGE_PREFIX + "RESULT_CONFLICT",
                        exception.getMessage()
                )
        );
    }

    @Test
    void shouldExposeUncertainSubmissionMetadata() {

        CommandResultException exception =
                new CommandResultException(
                        CommandResultFailureReason
                                .INVALID_RESPONSE,
                        200
                );

        assertAll(
                () -> assertSame(
                        CommandResultFailureReason
                                .INVALID_RESPONSE,
                        exception.reason()
                ),

                () -> assertEquals(
                        OptionalInt.of(200),
                        exception.httpStatus()
                ),

                () -> assertTrue(
                        exception
                                .isSubmissionOutcomeUncertain()
                ),

                () -> assertEquals(
                        MESSAGE_PREFIX + "INVALID_RESPONSE",
                        exception.getMessage()
                )
        );
    }

    // ========================================================
    // L. Metadata stability — 2 tests
    // ========================================================

    @Test
    void shouldTreatExplicitNullStatusAsAbsent() {

        CommandResultException implicit =
                new CommandResultException(
                        CommandResultFailureReason
                                .REQUEST_TIMEOUT
                );

        CommandResultException explicit =
                new CommandResultException(
                        CommandResultFailureReason
                                .REQUEST_TIMEOUT,
                        null
                );

        assertAll(
                () -> assertEquals(
                        implicit.reason(),
                        explicit.reason()
                ),

                () -> assertEquals(
                        implicit.httpStatus(),
                        explicit.httpStatus()
                ),

                () -> assertEquals(
                        implicit.getMessage(),
                        explicit.getMessage()
                ),

                () -> assertEquals(
                        implicit
                                .isSubmissionOutcomeUncertain(),
                        explicit
                                .isSubmissionOutcomeUncertain()
                )
        );
    }

    @Test
    void shouldPreserveMetadataAcrossRepeatedAccess() {

        CommandResultException exception =
                new CommandResultException(
                        CommandResultFailureReason
                                .SERVER_ERROR,
                        503
                );

        for (int index = 0; index < 100; index++) {

            assertAll(
                    () -> assertSame(
                            CommandResultFailureReason
                                    .SERVER_ERROR,
                            exception.reason()
                    ),

                    () -> assertEquals(
                            OptionalInt.of(503),
                            exception.httpStatus()
                    ),

                    () -> assertTrue(
                            exception
                                    .isSubmissionOutcomeUncertain()
                    ),

                    () -> assertEquals(
                            MESSAGE_PREFIX + "SERVER_ERROR",
                            exception.getMessage()
                    ),

                    () -> assertNull(
                            exception.getCause()
                    )
            );
        }
    }
}