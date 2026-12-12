package com.cloudforge.agent.command.execution;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class CommandExecutionIneligibilityReasonTest {

    // ========================================================
    // A. Expected rejection reason contract
    // ========================================================

    private static final Set<String> EXPECTED_REASONS =
            Set.of(
                    "NODE_ID_MISMATCH",
                    "REGISTRATION_EPOCH_MISMATCH",
                    "CLAIM_TIMESTAMP_IN_FUTURE",
                    "COMMAND_EXPIRED",
                    "LEASE_EXPIRED",
                    "INSUFFICIENT_LEASE_TIME"
            );

    // ========================================================
    // B. Enum inventory
    // ========================================================

    @Test
    void shouldContainExactlySixIneligibilityReasons() {

        assertEquals(
                6,
                CommandExecutionIneligibilityReason
                        .values().length
        );
    }

    @Test
    void shouldContainExactExpectedReasonNames() {

        Set<String> actualReasons =
                Arrays.stream(
                        CommandExecutionIneligibilityReason
                                .values()
                )
                .map(Enum::name)
                .collect(Collectors.toSet());

        assertEquals(
                EXPECTED_REASONS,
                actualReasons
        );
    }

    @Test
    void shouldContainUniqueReasonNames() {

        Set<String> names = new HashSet<>();

        for (CommandExecutionIneligibilityReason reason
                : CommandExecutionIneligibilityReason
                        .values()) {

            assertTrue(
                    names.add(reason.name())
            );
        }

        assertEquals(
                EXPECTED_REASONS.size(),
                names.size()
        );
    }

    // ========================================================
    // C. Stable enum name resolution
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "NODE_ID_MISMATCH",
            "REGISTRATION_EPOCH_MISMATCH",
            "CLAIM_TIMESTAMP_IN_FUTURE",
            "COMMAND_EXPIRED",
            "LEASE_EXPIRED",
            "INSUFFICIENT_LEASE_TIME"
    })
    void shouldResolveExpectedReasonName(
            String name
    ) {

        CommandExecutionIneligibilityReason reason =
                CommandExecutionIneligibilityReason
                        .valueOf(name);

        assertNotNull(reason);

        assertEquals(
                name,
                reason.name()
        );
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldRoundTripReasonThroughName(
            CommandExecutionIneligibilityReason reason
    ) {

        CommandExecutionIneligibilityReason resolved =
                CommandExecutionIneligibilityReason
                        .valueOf(reason.name());

        assertSame(
                reason,
                resolved
        );
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldPreserveStableDiagnosticName(
            CommandExecutionIneligibilityReason reason
    ) {

        assertEquals(
                reason.name(),
                reason.toString()
        );
    }

    // ========================================================
    // D. Invalid reason names
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "UNKNOWN",
            "INVALID",
            "NONE",
            "ELIGIBLE",
            "SUCCEEDED",
            "FAILED",
            "CANCELLED",
            "CLAIMED",
            "INVALID_PAYLOAD",
            "EXECUTION_FAILED",
            "REQUEST_TIMEOUT",
            "AUTHENTICATION_FAILED",
            "NODE_MISMATCH",
            "EPOCH_MISMATCH",
            "LEASE_TIMEOUT",
            "COMMAND_TIMEOUT",
            "0",
            "1",
            "null"
    })
    void shouldRejectUnknownReasonName(
            String name
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionIneligibilityReason
                        .valueOf(name)
        );
    }

    @Test
    void shouldRejectNullReasonName() {

        assertThrows(
                NullPointerException.class,
                () -> CommandExecutionIneligibilityReason
                        .valueOf(null)
        );
    }

    // ========================================================
    // E. Strict case sensitivity
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldRejectLowercaseReasonName(
            CommandExecutionIneligibilityReason reason
    ) {

        String lowercase =
                reason.name()
                        .toLowerCase(Locale.ROOT);

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionIneligibilityReason
                        .valueOf(lowercase)
        );
    }

    // ========================================================
    // F. Strict whitespace handling
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldRejectLeadingWhitespace(
            CommandExecutionIneligibilityReason reason
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionIneligibilityReason
                        .valueOf(" " + reason.name())
        );
    }

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldRejectTrailingWhitespace(
            CommandExecutionIneligibilityReason reason
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandExecutionIneligibilityReason
                        .valueOf(reason.name() + " ")
        );
    }

    // ========================================================
    // G. Stable enum identity
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandExecutionIneligibilityReason.class)
    void shouldPreserveIdentityAcrossRepeatedResolution(
            CommandExecutionIneligibilityReason reason
    ) {

        for (int index = 0;
                index < 25;
                index++) {

            assertSame(
                    reason,
                    CommandExecutionIneligibilityReason
                            .valueOf(reason.name())
            );
        }
    }
}