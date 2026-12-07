package com.cloudforge.agent.enrollment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;

import java.lang.reflect.Modifier;

import java.util.Arrays;
import java.util.OptionalInt;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class RegistrationExceptionTest {

    // ==========================================
    // Reusable exception verification
    // ==========================================

    private static void assertSanitized(
            RegistrationException exception
    ) {

        assertNull(exception.getCause());

        assertEquals(
                0,
                exception.getSuppressed().length
        );

        assertNotNull(exception.getMessage());

        assertFalse(
                exception.getMessage().isBlank()
        );
    }

    // ==========================================
    // Exception type and inheritance
    // ==========================================

    @Test
    void shouldExtendIOException() {

        assertEquals(
                IOException.class,
                RegistrationException.class.getSuperclass()
        );
    }

    @Test
    void shouldBeFinalClass() {

        assertTrue(
                Modifier.isFinal(
                        RegistrationException.class.getModifiers()
                )
        );
    }

    // ==========================================
    // Constructor without HTTP status
    // ==========================================

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldPreserveFailureReasonWithoutStatus(
            RegistrationFailureReason reason
    ) {

        RegistrationException exception =
                new RegistrationException(reason);

        assertSame(
                reason,
                exception.reason()
        );

        assertSame(
                reason.outcome(),
                exception.outcome()
        );

        assertEquals(
                OptionalInt.empty(),
                exception.httpStatusCode()
        );

        assertEquals(
                reason.safeMessage(),
                exception.getMessage()
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Explicit null HTTP status
    // ==========================================

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldTreatNullStatusAsAbsent(
            RegistrationFailureReason reason
    ) {

        RegistrationException exception =
                new RegistrationException(
                        reason,
                        null
                );

        assertSame(
                reason,
                exception.reason()
        );

        assertSame(
                reason.outcome(),
                exception.outcome()
        );

        assertTrue(
                exception.httpStatusCode().isEmpty()
        );

        assertEquals(
                reason.safeMessage(),
                exception.getMessage()
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Expected reason and status combinations
    // ==========================================

    private static Stream<Arguments>
            expectedHttpFailures() {

        return Stream.of(

                Arguments.of(
                        RegistrationFailureReason.REQUEST_REJECTED,
                        400,
                        RegistrationOutcome.REJECTED,
                        "Control Plane rejected the registration request"
                ),

                Arguments.of(
                        RegistrationFailureReason.ENROLLMENT_TOKEN_REJECTED,
                        401,
                        RegistrationOutcome.REJECTED,
                        "Control Plane rejected the enrollment token"
                ),

                Arguments.of(
                        RegistrationFailureReason.NODE_NAME_CONFLICT,
                        409,
                        RegistrationOutcome.REJECTED,
                        "Control Plane reported a node name conflict"
                ),

                Arguments.of(
                        RegistrationFailureReason.UNEXPECTED_REDIRECT,
                        307,
                        RegistrationOutcome.UNKNOWN,
                        "Unexpected registration redirect"
                ),

                Arguments.of(
                        RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                        200,
                        RegistrationOutcome.UNKNOWN,
                        "Unexpected registration HTTP status"
                ),

                Arguments.of(
                        RegistrationFailureReason.SERVER_ERROR,
                        500,
                        RegistrationOutcome.UNKNOWN,
                        "Control Plane registration server error"
                ),

                Arguments.of(
                        RegistrationFailureReason.SERVER_ERROR,
                        503,
                        RegistrationOutcome.UNKNOWN,
                        "Control Plane registration server error"
                ),

                Arguments.of(
                        RegistrationFailureReason.INVALID_CONTENT_TYPE,
                        201,
                        RegistrationOutcome.UNKNOWN,
                        "Invalid registration response content type"
                ),

                Arguments.of(
                        RegistrationFailureReason.INVALID_RESPONSE,
                        201,
                        RegistrationOutcome.UNKNOWN,
                        "Invalid registration response"
                ),

                Arguments.of(
                        RegistrationFailureReason.NODE_NAME_MISMATCH,
                        201,
                        RegistrationOutcome.UNKNOWN,
                        "Registration response node name mismatch"
                )
        );
    }

    @ParameterizedTest
    @MethodSource("expectedHttpFailures")
    void shouldExposeExpectedHttpFailure(
            RegistrationFailureReason reason,
            int status,
            RegistrationOutcome expectedOutcome,
            String expectedMessage
    ) {

        RegistrationException exception =
                new RegistrationException(
                        reason,
                        status
                );

        assertSame(
                reason,
                exception.reason()
        );

        assertSame(
                expectedOutcome,
                exception.outcome()
        );

        assertEquals(
                OptionalInt.of(status),
                exception.httpStatusCode()
        );

        assertEquals(

                expectedMessage
                        + " (HTTP "
                        + status
                        + ")",

                exception.getMessage()
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Mandatory failure reason validation
    // ==========================================

    @Test
    void shouldRejectNullFailureReasonWithoutStatus() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,

                        () -> new RegistrationException(null)
                );

        assertEquals(
                "Registration failure reason is required",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectNullFailureReasonWithStatus() {

        NullPointerException exception =
                assertThrows(
                        NullPointerException.class,

                        () -> new RegistrationException(
                                null,
                                500
                        )
                );

        assertEquals(
                "Registration failure reason is required",
                exception.getMessage()
        );
    }

    // ==========================================
    // Valid numeric HTTP status boundaries
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            100,
            101,
            199,
            200,
            201,
            204,
            299,
            300,
            399,
            400,
            401,
            409,
            499,
            500,
            599
    })
    void shouldAcceptValidNumericHttpStatus(
            int status
    ) {

        RegistrationFailureReason reason =
                RegistrationFailureReason.UNEXPECTED_HTTP_STATUS;

        RegistrationException exception =
                new RegistrationException(
                        reason,
                        status
                );

        assertEquals(
                OptionalInt.of(status),
                exception.httpStatusCode()
        );

        assertEquals(

                reason.safeMessage()
                        + " (HTTP "
                        + status
                        + ")",

                exception.getMessage()
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Invalid numeric HTTP status boundaries
    // ==========================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1000,
            -1,
            0,
            1,
            50,
            99,
            600,
            601,
            999,
            1000,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidHttpStatus(
            int status
    ) {

        IllegalArgumentException exception =
                assertThrows(

                        IllegalArgumentException.class,

                        () -> new RegistrationException(

                                RegistrationFailureReason
                                        .UNEXPECTED_HTTP_STATUS,

                                status
                        )
                );

        assertEquals(
                "Invalid registration HTTP status code",
                exception.getMessage()
        );

        assertNull(exception.getCause());
    }

    // ==========================================
    // Outcome must always derive from reason
    // ==========================================

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldDeriveOutcomeFromFailureReason(
            RegistrationFailureReason reason
    ) {

        RegistrationException exception =
                new RegistrationException(reason);

        assertSame(
                reason.outcome(),
                exception.outcome()
        );
    }

    // ==========================================
    // Cause protection
    // ==========================================

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldPreventReplacingInitializedCause(
            RegistrationFailureReason reason
    ) {

        RegistrationException exception =
                new RegistrationException(reason);

        IOException fictionalSensitiveFailure =
                new IOException(
                        "fictional-sensitive-credential"
                );

        assertThrows(

                IllegalStateException.class,

                () -> exception.initCause(
                        fictionalSensitiveFailure
                )
        );

        assertNull(exception.getCause());

        assertFalse(
                exception.toString()
                        .contains(
                                "fictional-sensitive-credential"
                        )
        );
    }

    // ==========================================
    // Standard Java exception diagnostics
    // ==========================================

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldExposeSafeLocalizedMessage(
            RegistrationFailureReason reason
    ) {

        RegistrationException exception =
                new RegistrationException(reason);

        assertEquals(
                reason.safeMessage(),
                exception.getLocalizedMessage()
        );
    }

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldExposeSafeToStringRepresentation(
            RegistrationFailureReason reason
    ) {

        RegistrationException exception =
                new RegistrationException(reason);

        String expected =
                RegistrationException.class.getName()

                        + ": "

                        + reason.safeMessage();

        assertEquals(
                expected,
                exception.toString()
        );
    }

    @Test
    void shouldProduceSafeInitialStackTrace() {

        RegistrationException exception =
                new RegistrationException(

                        RegistrationFailureReason
                                .ENROLLMENT_TOKEN_REJECTED,

                        401
                );

        StringWriter output =
                new StringWriter();

        try (
                PrintWriter writer =
                        new PrintWriter(output)
        ) {

            exception.printStackTrace(writer);
        }

        String diagnostic =
                output.toString();

        assertTrue(

                diagnostic.startsWith(
                        exception.toString()
                )
        );

        assertFalse(
                diagnostic.contains("Caused by:")
        );

        assertFalse(
                diagnostic.contains("Suppressed:")
        );

        assertSanitized(exception);
    }

    // ==========================================
    // Constructor API safety
    // ==========================================

    @Test
    void shouldNotExposeArbitraryMessageOrCauseConstructors() {

        var constructors =
                RegistrationException.class
                        .getConstructors();

        assertEquals(
                2,
                constructors.length
        );

        for (var constructor : constructors) {

            Class<?>[] parameterTypes =
                    constructor.getParameterTypes();

            boolean unsafeParameter =
                    Arrays.stream(parameterTypes)

                            .anyMatch(
                                    type ->
                                            type == String.class

                                                    || Throwable.class
                                                            .isAssignableFrom(type)
                            );

            assertFalse(
                    unsafeParameter
            );
        }
    }

    // ==========================================
    // Checked exception propagation
    // ==========================================

    private static void simulateRegistrationFailure()
            throws IOException {

        throw new RegistrationException(

                RegistrationFailureReason
                        .EXECUTION_TIMEOUT
        );
    }

    @Test
    void shouldBeCatchableAsIOException() {

        IOException exception =
                assertThrows(

                        IOException.class,

                        RegistrationExceptionTest
                                ::simulateRegistrationFailure
                );

        RegistrationException registrationException =
                assertInstanceOf(

                        RegistrationException.class,

                        exception
                );

        assertEquals(

                RegistrationFailureReason.EXECUTION_TIMEOUT,

                registrationException.reason()
        );

        assertEquals(

                RegistrationOutcome.UNKNOWN,

                registrationException.outcome()
        );
    }

    // ==========================================
    // Independent exception instances
    // ==========================================

    @Test
    void shouldPreserveIndependentFailureInformation() {

        RegistrationException first =
                new RegistrationException(

                        RegistrationFailureReason
                                .ENROLLMENT_TOKEN_REJECTED,

                        401
                );

        RegistrationException second =
                new RegistrationException(

                        RegistrationFailureReason
                                .EXECUTION_TIMEOUT
                );

        assertNotSame(first, second);

        assertEquals(

                RegistrationOutcome.REJECTED,

                first.outcome()
        );

        assertEquals(

                RegistrationOutcome.UNKNOWN,

                second.outcome()
        );

        assertEquals(
                OptionalInt.of(401),
                first.httpStatusCode()
        );

        assertTrue(
                second.httpStatusCode().isEmpty()
        );

        assertEquals(

                "Control Plane rejected the enrollment token (HTTP 401)",

                first.getMessage()
        );

        assertEquals(

                "Registration HTTP exchange timed out",

                second.getMessage()
        );
    }
}