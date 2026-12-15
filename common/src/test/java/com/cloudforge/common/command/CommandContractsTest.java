package com.cloudforge.common.command;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.CommandStatus;
import com.cloudforge.common.enums.CommandAttemptStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CommandContractsTest {

    // Command type contract

    @Test
    void shouldDefineSupportedCommandTypes() {

        assertArrayEquals(
                new CommandType[]{
                        CommandType.NO_OP,
                        CommandType.WORKLOAD_START,
                        CommandType.WORKLOAD_STOP,
                        CommandType.WORKLOAD_RESTART
                },
                CommandType.values()
        );
    }

    @Test
    void shouldTargetWorkloadsExceptForNoOp() {

        for (CommandType type : CommandType.values()) {
            assertEquals(
                    type != CommandType.NO_OP,
                    type.targetsWorkload()
            );
        }
    }

    // Command lifecycle contract

    @Test
    void shouldPreserveAllCommandStates() {

        assertEquals(
                Set.of(
                        "PENDING",
                        "CLAIMED",
                        "SUCCEEDED",
                        "FAILED",
                        "RECONCILING",
                        "CANCELLED",
                        "EXPIRED"
                ),

                java.util.Arrays.stream(
                                CommandStatus.values()
                        )
                        .map(Enum::name)
                        .collect(
                                java.util.stream.Collectors.toSet()
                        )
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandStatus.class,
            names = {
                    "SUCCEEDED",
                    "FAILED",
                    "CANCELLED",
                    "EXPIRED"
            }
    )
    void shouldIdentifyTerminalCommandStates(
            CommandStatus status
    ) {

        assertTrue(status.isTerminal());
        assertFalse(status.isActive());
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandStatus.class,
            names = {
                    "PENDING",
                    "CLAIMED",
                    "RECONCILING"
            }
    )
    void shouldIdentifyActiveCommandStates(
            CommandStatus status
    ) {

        assertFalse(status.isTerminal());
        assertTrue(status.isActive());
    }

    // Execution attempt lifecycle contract

    @Test
    void shouldPreserveAllAttemptStates() {

        assertEquals(
                Set.of(
                        "CLAIMED",
                        "SUCCEEDED",
                        "FAILED",
                        "LEASE_EXPIRED",
                        "CANCELLED"
                ),

                java.util.Arrays.stream(
                                CommandAttemptStatus.values()
                        )
                        .map(Enum::name)
                        .collect(
                                java.util.stream.Collectors.toSet()
                        )
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandAttemptStatus.class,
            names = {
                    "SUCCEEDED",
                    "FAILED",
                    "LEASE_EXPIRED",
                    "CANCELLED"
            }
    )
    void shouldIdentifyTerminalAttemptStates(
            CommandAttemptStatus status
    ) {

        assertTrue(status.isTerminal());
        assertFalse(status.isActive());
    }

    @Test
    void shouldIdentifyClaimedAttemptAsActive() {

        assertTrue(
                CommandAttemptStatus.CLAIMED.isActive()
        );

        assertFalse(
                CommandAttemptStatus.CLAIMED.isTerminal()
        );
    }

    // Priority validation

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 50, 99, 100})
    void shouldAcceptValidPriority(int priority) {

        assertTrue(
                CommandLimits.isValidPriority(priority)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            101,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidPriority(int priority) {

        assertFalse(
                CommandLimits.isValidPriority(priority)
        );
    }

    // Attempt limit validation

    @ParameterizedTest
    @ValueSource(ints = {1, 3, 5, 10})
    void shouldAcceptValidAttemptLimits(
            int maxAttempts
    ) {

        assertTrue(
                CommandLimits.isValidMaxAttempts(maxAttempts)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            11,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidAttemptLimits(
            int maxAttempts
    ) {

        assertFalse(
                CommandLimits.isValidMaxAttempts(maxAttempts)
        );
    }

    // Payload contract

    @Test
    void shouldSupportPayloadVersionOne() {

        assertTrue(
                CommandLimits.isSupportedPayloadVersion(1)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 2, Integer.MAX_VALUE})
    void shouldRejectUnsupportedPayloadVersions(
            int version
    ) {

        assertFalse(
                CommandLimits.isSupportedPayloadVersion(version)
        );
    }

    // Configuration defaults

    @Test
    void shouldPreserveApprovedDefaults() {

        assertEquals(
                0,
                CommandLimits.DEFAULT_PRIORITY
        );

        assertEquals(
                3,
                CommandLimits.DEFAULT_MAX_ATTEMPTS
        );

        assertEquals(
                Duration.ofSeconds(30),
                CommandLimits.DEFAULT_LEASE_DURATION
        );

        assertEquals(
                Duration.ofMinutes(5),
                CommandLimits.DEFAULT_COMMAND_VALIDITY
        );
    }

    @Test
    void shouldPreserveSecurityAndErrorLimits() {

        assertEquals(
                32,
                CommandLimits.LEASE_TOKEN_BYTES
        );

        assertEquals(
                64,
                CommandLimits.LEASE_TOKEN_HASH_LENGTH
        );

        assertEquals(
                100,
                CommandLimits.MAX_ERROR_CODE_LENGTH
        );

        assertEquals(
                1024,
                CommandLimits.MAX_ERROR_MESSAGE_LENGTH
        );
    }

    @Test
    void shouldKeepDefaultsWithinSupportedLimits() {

        assertTrue(
                CommandLimits.isValidPriority(
                        CommandLimits.DEFAULT_PRIORITY
                )
        );

        assertTrue(
                CommandLimits.isValidMaxAttempts(
                        CommandLimits.DEFAULT_MAX_ATTEMPTS
                )
        );

        assertTrue(
                CommandLimits.DEFAULT_LEASE_DURATION
                        .compareTo(
                                CommandLimits.DEFAULT_COMMAND_VALIDITY
                        ) < 0
        );
    }
}