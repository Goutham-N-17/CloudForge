package com.cloudforge.agent.enrollment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class RegistrationFailureReasonTest {

    // ==========================================
    // Expected registration failure contract
    // ==========================================

    private static Stream<Arguments> expectedFailureReasons() {

        return Stream.of(

                Arguments.of(
                        RegistrationFailureReason.REQUEST_PREPARATION_FAILED,
                        RegistrationOutcome.NOT_SUBMITTED,
                        "Registration request could not be prepared"
                ),

                Arguments.of(
                        RegistrationFailureReason.REQUEST_REJECTED,
                        RegistrationOutcome.REJECTED,
                        "Control Plane rejected the registration request"
                ),

                Arguments.of(
                        RegistrationFailureReason.ENROLLMENT_TOKEN_REJECTED,
                        RegistrationOutcome.REJECTED,
                        "Control Plane rejected the enrollment token"
                ),

                Arguments.of(
                        RegistrationFailureReason.NODE_NAME_CONFLICT,
                        RegistrationOutcome.REJECTED,
                        "Control Plane reported a node name conflict"
                ),

                Arguments.of(
                        RegistrationFailureReason.UNEXPECTED_REDIRECT,
                        RegistrationOutcome.UNKNOWN,
                        "Unexpected registration redirect"
                ),

                Arguments.of(
                        RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,
                        RegistrationOutcome.UNKNOWN,
                        "Unexpected registration HTTP status"
                ),

                Arguments.of(
                        RegistrationFailureReason.SERVER_ERROR,
                        RegistrationOutcome.UNKNOWN,
                        "Control Plane registration server error"
                ),

                Arguments.of(
                        RegistrationFailureReason.TRANSPORT_FAILURE,
                        RegistrationOutcome.UNKNOWN,
                        "Registration HTTP exchange failed"
                ),

                Arguments.of(
                        RegistrationFailureReason.EXECUTION_TIMEOUT,
                        RegistrationOutcome.UNKNOWN,
                        "Registration HTTP exchange timed out"
                ),

                Arguments.of(
                        RegistrationFailureReason.INVALID_CONTENT_TYPE,
                        RegistrationOutcome.UNKNOWN,
                        "Invalid registration response content type"
                ),

                Arguments.of(
                        RegistrationFailureReason.INVALID_RESPONSE,
                        RegistrationOutcome.UNKNOWN,
                        "Invalid registration response"
                ),

                Arguments.of(
                        RegistrationFailureReason.NODE_NAME_MISMATCH,
                        RegistrationOutcome.UNKNOWN,
                        "Registration response node name mismatch"
                )
        );
    }

    // ==========================================
    // Exact reason-to-outcome mappings
    // ==========================================

    @ParameterizedTest
    @MethodSource("expectedFailureReasons")
    void shouldExposeExpectedFailureContract(
            RegistrationFailureReason reason,
            RegistrationOutcome expectedOutcome,
            String expectedMessage
    ) {

        assertEquals(
                expectedOutcome,
                reason.outcome()
        );

        assertEquals(
                expectedMessage,
                reason.safeMessage()
        );
    }

    // ==========================================
    // Registration outcome completeness
    // ==========================================

    @Test
    void shouldDefineExactlyThreeRegistrationOutcomes() {

        assertEquals(
                3,
                RegistrationOutcome.values().length
        );

        assertEquals(

                EnumSet.of(
                        RegistrationOutcome.NOT_SUBMITTED,
                        RegistrationOutcome.REJECTED,
                        RegistrationOutcome.UNKNOWN
                ),

                EnumSet.allOf(
                        RegistrationOutcome.class
                )
        );
    }

    @Test
    void shouldDefineExactlyTwelveFailureReasons() {

        assertEquals(
                12,
                RegistrationFailureReason.values().length
        );
    }

    // ==========================================
    // Outcome classification invariants
    // ==========================================

    @Test
    void shouldOnlyClassifyLocalPreparationAsNotSubmitted() {

        Set<RegistrationFailureReason> actual =
                Arrays.stream(
                                RegistrationFailureReason.values()
                        )

                        .filter(
                                reason ->
                                        reason.outcome()
                                                == RegistrationOutcome.NOT_SUBMITTED
                        )

                        .collect(Collectors.toSet());

        assertEquals(

                EnumSet.of(
                        RegistrationFailureReason.REQUEST_PREPARATION_FAILED
                ),

                actual
        );
    }

    @Test
    void shouldOnlyClassifyExplicitRejectionsAsRejected() {

        Set<RegistrationFailureReason> actual =
                Arrays.stream(
                                RegistrationFailureReason.values()
                        )

                        .filter(
                                reason ->
                                        reason.outcome()
                                                == RegistrationOutcome.REJECTED
                        )

                        .collect(Collectors.toSet());

        assertEquals(

                EnumSet.of(

                        RegistrationFailureReason.REQUEST_REJECTED,

                        RegistrationFailureReason.ENROLLMENT_TOKEN_REJECTED,

                        RegistrationFailureReason.NODE_NAME_CONFLICT
                ),

                actual
        );
    }

    @Test
    void shouldClassifyAmbiguousFailuresAsUnknown() {

        Set<RegistrationFailureReason> actual =
                Arrays.stream(
                                RegistrationFailureReason.values()
                        )

                        .filter(
                                reason ->
                                        reason.outcome()
                                                == RegistrationOutcome.UNKNOWN
                        )

                        .collect(Collectors.toSet());

        assertEquals(

                EnumSet.of(

                        RegistrationFailureReason.UNEXPECTED_REDIRECT,

                        RegistrationFailureReason.UNEXPECTED_HTTP_STATUS,

                        RegistrationFailureReason.SERVER_ERROR,

                        RegistrationFailureReason.TRANSPORT_FAILURE,

                        RegistrationFailureReason.EXECUTION_TIMEOUT,

                        RegistrationFailureReason.INVALID_CONTENT_TYPE,

                        RegistrationFailureReason.INVALID_RESPONSE,

                        RegistrationFailureReason.NODE_NAME_MISMATCH
                ),

                actual
        );
    }

    // ==========================================
    // Mandatory outcome classification
    // ==========================================

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldAlwaysProvideAnOutcome(
            RegistrationFailureReason reason
    ) {

        assertNotNull(
                reason.outcome()
        );
    }

    // ==========================================
    // Diagnostic safety properties
    // ==========================================

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldAlwaysProvideNonBlankDiagnostic(
            RegistrationFailureReason reason
    ) {

        assertNotNull(
                reason.safeMessage()
        );

        assertFalse(
                reason.safeMessage().isBlank()
        );
    }

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldProvideTrimmedDiagnostic(
            RegistrationFailureReason reason
    ) {

        String message =
                reason.safeMessage();

        assertEquals(
                message.strip(),
                message
        );
    }

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldNotContainControlCharacters(
            RegistrationFailureReason reason
    ) {

        boolean containsControlCharacter =
                reason.safeMessage()

                        .codePoints()

                        .anyMatch(
                                Character::isISOControl
                        );

        assertFalse(
                containsControlCharacter
        );
    }

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldProvideBoundedDiagnosticLength(
            RegistrationFailureReason reason
    ) {

        assertTrue(
                reason.safeMessage().length() <= 128
        );
    }

    @Test
    void shouldProvideDistinctDiagnosticMessages() {

        long distinctMessages =
                Arrays.stream(
                                RegistrationFailureReason.values()
                        )

                        .map(
                                RegistrationFailureReason::safeMessage
                        )

                        .distinct()

                        .count();

        assertEquals(
                RegistrationFailureReason.values().length,
                distinctMessages
        );
    }

    // ==========================================
    // Enum name lookup
    // ==========================================

    @ParameterizedTest
    @EnumSource(RegistrationFailureReason.class)
    void shouldSupportFailureReasonNameLookup(
            RegistrationFailureReason reason
    ) {

        assertSame(

                reason,

                RegistrationFailureReason.valueOf(
                        reason.name()
                )
        );
    }

    @ParameterizedTest
    @EnumSource(RegistrationOutcome.class)
    void shouldSupportRegistrationOutcomeNameLookup(
            RegistrationOutcome outcome
    ) {

        assertSame(

                outcome,

                RegistrationOutcome.valueOf(
                        outcome.name()
                )
        );
    }
}