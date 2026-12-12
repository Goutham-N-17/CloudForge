package com.cloudforge.agent.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CommandClaimFailureReasonTest {

    private static final Set<CommandClaimFailureReason>
            DEFINITE_REJECTIONS = EnumSet.of(

                    CommandClaimFailureReason
                            .REQUEST_PREPARATION_FAILED,

                    CommandClaimFailureReason
                            .REQUEST_REJECTED,

                    CommandClaimFailureReason
                            .AUTHENTICATION_FAILED,

                    CommandClaimFailureReason
                            .ACCESS_DENIED,

                    CommandClaimFailureReason
                            .CLAIM_CONFLICT
            );

    private static final Set<CommandClaimFailureReason>
            UNCERTAIN_OUTCOMES = EnumSet.of(

                    CommandClaimFailureReason
                            .TRANSPORT_FAILURE,

                    CommandClaimFailureReason
                            .REQUEST_TIMEOUT,

                    CommandClaimFailureReason
                            .RATE_LIMITED,

                    CommandClaimFailureReason
                            .SERVER_ERROR,

                    CommandClaimFailureReason
                            .UNEXPECTED_HTTP_STATUS,

                    CommandClaimFailureReason
                            .INVALID_CONTENT_TYPE,

                    CommandClaimFailureReason
                            .INVALID_RESPONSE,

                    CommandClaimFailureReason
                            .RESPONSE_IDENTITY_MISMATCH
            );

    // ========================================================
    // A. Allocation uncertainty classification
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandClaimFailureReason.class)
    void shouldClassifyAllocationUncertainty(
            CommandClaimFailureReason reason
    ) {

        assertEquals(

                UNCERTAIN_OUTCOMES.contains(reason),

                reason.isAllocationOutcomeUncertain()
        );
    }

    @Test
    void shouldClassifyExactlyFiveDefiniteRejections() {

        long count = EnumSet.allOf(
                        CommandClaimFailureReason.class
                )
                .stream()
                .filter(
                        reason -> !reason
                                .isAllocationOutcomeUncertain()
                )
                .count();

        assertEquals(5L, count);
    }

    @Test
    void shouldClassifyExactlyEightUncertainOutcomes() {

        long count = EnumSet.allOf(
                        CommandClaimFailureReason.class
                )
                .stream()
                .filter(
                        CommandClaimFailureReason
                                ::isAllocationOutcomeUncertain
                )
                .count();

        assertEquals(8L, count);
    }

    // ========================================================
    // B. Classification completeness
    // ========================================================

    @Test
    void shouldClassifyEveryFailureReason() {

        EnumSet<CommandClaimFailureReason> classified =
                EnumSet.copyOf(DEFINITE_REJECTIONS);

        classified.addAll(UNCERTAIN_OUTCOMES);

        assertEquals(

                EnumSet.allOf(
                        CommandClaimFailureReason.class
                ),

                classified
        );
    }

    @Test
    void shouldNotOverlapFailureClassifications() {

        EnumSet<CommandClaimFailureReason> overlap =
                EnumSet.copyOf(DEFINITE_REJECTIONS);

        overlap.retainAll(UNCERTAIN_OUTCOMES);

        assertTrue(overlap.isEmpty());
    }

    @Test
    void shouldExposeExpectedFailureReasonCount() {

        assertEquals(

                13,

                CommandClaimFailureReason.values().length
        );
    }

    // ========================================================
    // C. Enum contract
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandClaimFailureReason.class)
    void shouldPreserveStableEnumNames(
            CommandClaimFailureReason reason
    ) {

        assertSame(

                reason,

                CommandClaimFailureReason.valueOf(
                        reason.name()
                )
        );
    }
}