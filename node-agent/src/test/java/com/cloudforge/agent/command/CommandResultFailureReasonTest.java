package com.cloudforge.agent.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class CommandResultFailureReasonTest {

    // ========================================================
    // A. Expected classification contracts
    // ========================================================

    private static final Set<CommandResultFailureReason>
            DEFINITIVE_REJECTIONS = Set.of(
                    CommandResultFailureReason
                            .REQUEST_PREPARATION_FAILED,

                    CommandResultFailureReason
                            .REQUEST_REJECTED,

                    CommandResultFailureReason
                            .AUTHENTICATION_FAILED,

                    CommandResultFailureReason
                            .ACCESS_DENIED,

                    CommandResultFailureReason
                            .RESULT_CONFLICT,

                    CommandResultFailureReason
                            .REQUEST_TOO_LARGE,

                    CommandResultFailureReason
                            .UNSUPPORTED_MEDIA_TYPE
            );

    private static final Set<CommandResultFailureReason>
            UNCERTAIN_SUBMISSIONS = Set.of(
                    CommandResultFailureReason
                            .TRANSPORT_FAILURE,

                    CommandResultFailureReason
                            .REQUEST_TIMEOUT,

                    CommandResultFailureReason
                            .RATE_LIMITED,

                    CommandResultFailureReason
                            .SERVER_ERROR,

                    CommandResultFailureReason
                            .UNEXPECTED_HTTP_STATUS,

                    CommandResultFailureReason
                            .INVALID_CONTENT_TYPE,

                    CommandResultFailureReason
                            .INVALID_RESPONSE,

                    CommandResultFailureReason
                            .ACKNOWLEDGEMENT_MISMATCH
            );

    // ========================================================
    // B. Definitive rejection classifications — 7 tests
    // ========================================================

    @ParameterizedTest(name = "{0} must be definitive")
    @EnumSource(
            value = CommandResultFailureReason.class,
            names = {
                    "REQUEST_PREPARATION_FAILED",
                    "REQUEST_REJECTED",
                    "AUTHENTICATION_FAILED",
                    "ACCESS_DENIED",
                    "RESULT_CONFLICT",
                    "REQUEST_TOO_LARGE",
                    "UNSUPPORTED_MEDIA_TYPE"
            }
    )
    void shouldClassifyDefinitiveRejection(
            CommandResultFailureReason reason
    ) {

        assertFalse(
                reason.isSubmissionOutcomeUncertain(),
                () -> reason.name()
                        + " must represent definitive rejection"
        );
    }

    // ========================================================
    // C. Uncertain submission classifications — 8 tests
    // ========================================================

    @ParameterizedTest(name = "{0} must be uncertain")
    @EnumSource(
            value = CommandResultFailureReason.class,
            names = {
                    "TRANSPORT_FAILURE",
                    "REQUEST_TIMEOUT",
                    "RATE_LIMITED",
                    "SERVER_ERROR",
                    "UNEXPECTED_HTTP_STATUS",
                    "INVALID_CONTENT_TYPE",
                    "INVALID_RESPONSE",
                    "ACKNOWLEDGEMENT_MISMATCH"
            }
    )
    void shouldClassifyUncertainSubmission(
            CommandResultFailureReason reason
    ) {

        assertTrue(
                reason.isSubmissionOutcomeUncertain(),
                () -> reason.name()
                        + " must preserve submission uncertainty"
        );
    }

    // ========================================================
    // D. Enum name round-trip verification — 15 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandResultFailureReason.class)
    void shouldPreserveEnumNameRoundTrip(
            CommandResultFailureReason reason
    ) {

        CommandResultFailureReason reconstructed =
                CommandResultFailureReason.valueOf(
                        reason.name()
                );

        assertAll(
                () -> assertSame(
                        reason,
                        reconstructed
                ),

                () -> assertEquals(
                        reason.name(),
                        reconstructed.name()
                ),

                () -> assertEquals(
                        reason.isSubmissionOutcomeUncertain(),
                        reconstructed
                                .isSubmissionOutcomeUncertain()
                )
        );
    }

    // ========================================================
    // E. Exact failure reason inventory — 1 test
    // ========================================================

    @Test
    void shouldExposeExactlyExpectedFailureReasons() {

        Set<String> expectedNames = Set.of(
                "REQUEST_PREPARATION_FAILED",
                "REQUEST_REJECTED",
                "AUTHENTICATION_FAILED",
                "ACCESS_DENIED",
                "RESULT_CONFLICT",
                "REQUEST_TOO_LARGE",
                "UNSUPPORTED_MEDIA_TYPE",
                "TRANSPORT_FAILURE",
                "REQUEST_TIMEOUT",
                "RATE_LIMITED",
                "SERVER_ERROR",
                "UNEXPECTED_HTTP_STATUS",
                "INVALID_CONTENT_TYPE",
                "INVALID_RESPONSE",
                "ACKNOWLEDGEMENT_MISMATCH"
        );

        Set<String> actualNames =
                Arrays.stream(
                        CommandResultFailureReason.values()
                )
                .map(CommandResultFailureReason::name)
                .collect(Collectors.toSet());

        assertAll(
                () -> assertEquals(
                        15,
                        CommandResultFailureReason.values()
                                .length
                ),

                () -> assertEquals(
                        expectedNames,
                        actualNames
                )
        );
    }

    // ========================================================
    // F. Complete classification partition — 1 test
    // ========================================================

    @Test
    void shouldPartitionAllFailureReasonsWithoutOverlap() {

        EnumSet<CommandResultFailureReason> overlap =
                EnumSet.copyOf(DEFINITIVE_REJECTIONS);

        overlap.retainAll(UNCERTAIN_SUBMISSIONS);

        EnumSet<CommandResultFailureReason> combined =
                EnumSet.copyOf(DEFINITIVE_REJECTIONS);

        combined.addAll(UNCERTAIN_SUBMISSIONS);

        Set<CommandResultFailureReason> actualDefinitive =
                Arrays.stream(
                        CommandResultFailureReason.values()
                )
                .filter(reason ->
                        !reason.isSubmissionOutcomeUncertain()
                )
                .collect(Collectors.toSet());

        Set<CommandResultFailureReason> actualUncertain =
                Arrays.stream(
                        CommandResultFailureReason.values()
                )
                .filter(
                        CommandResultFailureReason
                                ::isSubmissionOutcomeUncertain
                )
                .collect(Collectors.toSet());

        assertAll(
                () -> assertEquals(
                        7,
                        DEFINITIVE_REJECTIONS.size()
                ),

                () -> assertEquals(
                        8,
                        UNCERTAIN_SUBMISSIONS.size()
                ),

                () -> assertTrue(
                        overlap.isEmpty()
                ),

                () -> assertEquals(
                        EnumSet.allOf(
                                CommandResultFailureReason.class
                        ),
                        combined
                ),

                () -> assertEquals(
                        DEFINITIVE_REJECTIONS,
                        actualDefinitive
                ),

                () -> assertEquals(
                        UNCERTAIN_SUBMISSIONS,
                        actualUncertain
                )
        );
    }

    // ========================================================
    // G. Invalid enum names — 6 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "UNKNOWN",
            "request_timeout",
            "REQUEST_TIMEOUT ",
            " REQUEST_TIMEOUT"
    })
    void shouldRejectInvalidFailureReasonName(
            String name
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandResultFailureReason.valueOf(name)
        );
    }

    // ========================================================
    // H. Classification stability — 1 test
    // ========================================================

    @Test
    void shouldPreserveClassificationAcrossRepeatedAccess() {

        for (int iteration = 0;
                iteration < 100;
                iteration++) {

            for (CommandResultFailureReason reason
                    : CommandResultFailureReason.values()) {

                boolean expected =
                        UNCERTAIN_SUBMISSIONS.contains(reason);

                assertEquals(
                        expected,
                        reason.isSubmissionOutcomeUncertain(),
                        () -> "Unexpected classification for "
                                + reason.name()
                );
            }
        }
    }
}