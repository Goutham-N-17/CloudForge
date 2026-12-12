package com.cloudforge.agent.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

class CommandClaimExceptionTest {

    // ========================================================
    // A. Exception construction
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandClaimFailureReason.class)
    void shouldPreserveFailureReasonWithoutHttpStatus(
            CommandClaimFailureReason reason
    ) {

        CommandClaimException exception =
                new CommandClaimException(reason);

        assertSame(
                reason,
                exception.reason()
        );

        assertTrue(
                exception.httpStatus().isEmpty()
        );

        assertEquals(

                "Command claim failed: " + reason.name(),

                exception.getMessage()
        );

        assertNull(exception.getCause());
    }

    @ParameterizedTest
    @EnumSource(CommandClaimFailureReason.class)
    void shouldPreserveAllocationUncertainty(
            CommandClaimFailureReason reason
    ) {

        CommandClaimException exception =
                new CommandClaimException(reason);

        assertEquals(

                reason.isAllocationOutcomeUncertain(),

                exception.isAllocationOutcomeUncertain()
        );
    }

    // ========================================================
    // B. HTTP status validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {

            100,

            200,

            204,

            301,

            400,

            401,

            403,

            408,

            409,

            413,

            429,

            500,

            503,

            599
    })
    void shouldPreserveValidHttpStatus(
            int status
    ) {

        CommandClaimException exception =
                new CommandClaimException(

                        CommandClaimFailureReason
                                .UNEXPECTED_HTTP_STATUS,

                        status
                );

        assertEquals(

                OptionalInt.of(status),

                exception.httpStatus()
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {

            Integer.MIN_VALUE,

            -100,

            -1,

            0,

            1,

            99,

            600,

            999,

            Integer.MAX_VALUE
    })
    void shouldRejectInvalidHttpStatus(
            int status
    ) {

        IllegalArgumentException exception =
                assertThrows(

                        IllegalArgumentException.class,

                        () -> new CommandClaimException(

                                CommandClaimFailureReason
                                        .UNEXPECTED_HTTP_STATUS,

                                status
                        )
                );

        assertEquals(

                "Invalid HTTP status",

                exception.getMessage()
        );
    }

    @Test
    void shouldAcceptExplicitNullHttpStatus() {

        CommandClaimException exception =
                new CommandClaimException(

                        CommandClaimFailureReason
                                .TRANSPORT_FAILURE,

                        null
                );

        assertTrue(
                exception.httpStatus().isEmpty()
        );
    }

    // ========================================================
    // C. Required failure reason
    // ========================================================

    @Test
    void shouldRejectNullFailureReason() {

        assertThrows(

                NullPointerException.class,

                () -> new CommandClaimException(null)
        );
    }

    @Test
    void shouldRejectNullFailureReasonWithHttpStatus() {

        assertThrows(

                NullPointerException.class,

                () -> new CommandClaimException(
                        null,
                        500
                )
        );
    }

    // ========================================================
    // D. Representative failure semantics
    // ========================================================

    @ParameterizedTest
    @CsvSource({

            "REQUEST_REJECTED,400,false",

            "AUTHENTICATION_FAILED,401,false",

            "ACCESS_DENIED,403,false",

            "REQUEST_TIMEOUT,408,true",

            "CLAIM_CONFLICT,409,false",

            "RATE_LIMITED,429,true",

            "SERVER_ERROR,500,true",

            "SERVER_ERROR,503,true",

            "UNEXPECTED_HTTP_STATUS,302,true",

            "INVALID_CONTENT_TYPE,200,true",

            "INVALID_RESPONSE,200,true",

            "INVALID_RESPONSE,204,true",

            "RESPONSE_IDENTITY_MISMATCH,200,true"
    })
    void shouldPreserveRepresentativeFailureSemantics(

            CommandClaimFailureReason reason,

            int status,

            boolean uncertain

    ) {

        CommandClaimException exception =
                new CommandClaimException(
                        reason,
                        status
                );

        assertSame(
                reason,
                exception.reason()
        );

        assertEquals(

                status,

                exception.httpStatus().orElseThrow()
        );

        assertEquals(

                uncertain,

                exception.isAllocationOutcomeUncertain()
        );
    }

    // ========================================================
    // E. Checked exception contract
    // ========================================================

    @Test
    void shouldExtendIOException() {

        CommandClaimException exception =
                new CommandClaimException(

                        CommandClaimFailureReason
                                .TRANSPORT_FAILURE
                );

        assertInstanceOf(

                IOException.class,

                exception
        );
    }

    @Test
    void shouldSupportIOExceptionCatchContract() {

        IOException caught = assertThrows(

                IOException.class,

                () -> {

                    throw new CommandClaimException(

                            CommandClaimFailureReason
                                    .REQUEST_TIMEOUT
                    );
                }
        );

        CommandClaimException exception =
                assertInstanceOf(

                        CommandClaimException.class,

                        caught
                );

        assertEquals(

                CommandClaimFailureReason.REQUEST_TIMEOUT,

                exception.reason()
        );
    }

    // ========================================================
    // F. Sanitized diagnostic contract
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandClaimFailureReason.class)
    void shouldExposeOnlySanitizedFailureMessage(
            CommandClaimFailureReason reason
    ) {

        CommandClaimException exception =
                new CommandClaimException(
                        reason,
                        500
                );

        assertEquals(

                "Command claim failed: " + reason.name(),

                exception.getMessage()
        );

        assertNull(exception.getCause());

        assertEquals(

                0,

                exception.getSuppressed().length
        );
    }

    @Test
    void shouldNotIncludeHttpStatusInFailureMessage() {

        CommandClaimException exception =
                new CommandClaimException(

                        CommandClaimFailureReason.SERVER_ERROR,

                        503
                );

        assertEquals(

                "Command claim failed: SERVER_ERROR",

                exception.getMessage()
        );

        assertFalse(

                exception.getMessage().contains("503")
        );
    }
}