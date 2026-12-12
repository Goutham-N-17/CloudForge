package com.cloudforge.controlplane.command.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import static com.cloudforge.controlplane.command.domain.CommandResultRejectionReason.*;
import static org.junit.jupiter.api.Assertions.*;

class CommandResultRejectionReasonTest {

    // ========================================================
    // A. Expected rejection reason contract
    // ========================================================

    private static final Set<String> EXPECTED_NAMES =
            Set.of(
                    "REGISTRATION_EPOCH_MISMATCH",
                    "COMMAND_NOT_FOUND",
                    "COMMAND_OWNERSHIP_MISMATCH",
                    "ATTEMPT_NOT_FOUND",
                    "STALE_ATTEMPT",
                    "ATTEMPT_EPOCH_MISMATCH",
                    "INVALID_LEASE_TOKEN",
                    "COMMAND_NOT_CLAIMED",
                    "ATTEMPT_NOT_CLAIMED",
                    "COMMAND_EXPIRED",
                    "LEASE_EXPIRED",
                    "INVALID_COMPLETION_TIME",
                    "RESULT_MISMATCH"
            );

    // ========================================================
    // B. Exact enum inventory — 1 test
    // ========================================================

    @Test
    void shouldExposeExactlyExpectedRejectionReasons() {

        CommandResultRejectionReason[] reasons =
                CommandResultRejectionReason.values();

        Set<String> actualNames =
                Arrays.stream(reasons)
                        .map(Enum::name)
                        .collect(Collectors.toSet());

        assertAll(
                () -> assertEquals(
                        13,
                        reasons.length
                ),

                () -> assertEquals(
                        EXPECTED_NAMES,
                        actualNames
                ),

                () -> assertEquals(
                        reasons.length,
                        actualNames.size()
                )
        );
    }

    // ========================================================
    // C. Enum name round trip — 13 tests
    // ========================================================

    @ParameterizedTest
    @EnumSource(CommandResultRejectionReason.class)
    void shouldPreserveExactRejectionReasonName(
            CommandResultRejectionReason reason
    ) {

        String name = reason.name();

        CommandResultRejectionReason reconstructed =
                CommandResultRejectionReason.valueOf(name);

        assertAll(
                () -> assertTrue(
                        EXPECTED_NAMES.contains(name)
                ),

                () -> assertSame(
                        reason,
                        reconstructed
                ),

                () -> assertEquals(
                        name,
                        reason.toString()
                ),

                () -> assertSame(
                        CommandResultRejectionReason.class,
                        reason.getDeclaringClass()
                )
        );
    }

    // ========================================================
    // D. Rejection category completeness — 1 test
    // ========================================================

    @Test
    void shouldPartitionAllReasonsIntoDistinctCategories() {

        Set<CommandResultRejectionReason> registration =
                EnumSet.of(
                        REGISTRATION_EPOCH_MISMATCH
                );

        Set<CommandResultRejectionReason> commandIdentity =
                EnumSet.of(
                        COMMAND_NOT_FOUND,
                        COMMAND_OWNERSHIP_MISMATCH
                );

        Set<CommandResultRejectionReason> attemptIdentity =
                EnumSet.of(
                        ATTEMPT_NOT_FOUND,
                        STALE_ATTEMPT,
                        ATTEMPT_EPOCH_MISMATCH
                );

        Set<CommandResultRejectionReason> leaseAuthorization =
                EnumSet.of(
                        INVALID_LEASE_TOKEN
                );

        Set<CommandResultRejectionReason> lifecycle =
                EnumSet.of(
                        COMMAND_NOT_CLAIMED,
                        ATTEMPT_NOT_CLAIMED
                );

        Set<CommandResultRejectionReason> temporal =
                EnumSet.of(
                        COMMAND_EXPIRED,
                        LEASE_EXPIRED,
                        INVALID_COMPLETION_TIME
                );

        Set<CommandResultRejectionReason> replay =
                EnumSet.of(
                        RESULT_MISMATCH
                );

        Set<CommandResultRejectionReason> classified =
                EnumSet.noneOf(
                        CommandResultRejectionReason.class
                );

        for (Set<CommandResultRejectionReason> category
                : java.util.List.of(
                        registration,
                        commandIdentity,
                        attemptIdentity,
                        leaseAuthorization,
                        lifecycle,
                        temporal,
                        replay
                )) {

            assertTrue(
                    Collections.disjoint(
                            classified,
                            category
                    ),
                    "Rejection categories must not overlap"
            );

            classified.addAll(category);
        }

        assertEquals(
                EnumSet.allOf(
                        CommandResultRejectionReason.class
                ),
                classified
        );
    }

    // ========================================================
    // E. Invalid enum names — 6 tests
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            " ",
            "UNKNOWN_REASON",
            "lease_expired",
            " LEASE_EXPIRED",
            "LEASE_EXPIRED "
    })
    void shouldRejectInvalidRejectionReasonNames(
            String invalidName
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> CommandResultRejectionReason.valueOf(
                        invalidName
                )
        );
    }

    // ========================================================
    // F. Null enum name — 1 test
    // ========================================================

    @Test
    void shouldRejectNullRejectionReasonName() {

        assertThrows(
                NullPointerException.class,
                () -> CommandResultRejectionReason.valueOf(
                        null
                )
        );
    }

    // ========================================================
    // G. Enum array isolation — 1 test
    // ========================================================

    @Test
    void shouldProtectEnumInventoryFromArrayMutation() {

        CommandResultRejectionReason[] first =
                CommandResultRejectionReason.values();

        CommandResultRejectionReason[] second =
                CommandResultRejectionReason.values();

        assertNotSame(
                first,
                second
        );

        first[0] = null;

        Set<String> actualNames =
                Arrays.stream(
                        CommandResultRejectionReason.values()
                )
                .map(Enum::name)
                .collect(Collectors.toSet());

        assertAll(
                () -> assertNotNull(second[0]),

                () -> assertEquals(
                        EXPECTED_NAMES,
                        actualNames
                )
        );
    }
}