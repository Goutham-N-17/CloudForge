package com.cloudforge.common.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class CommandCreationLimitsTest {

    // ========================================================
    // A. Configuration defaults
    // ========================================================

    @Test
    void shouldExposeExpectedCreationDefaults() {

        assertEquals(
                16384,
                CommandLimits.MAX_PAYLOAD_BYTES
        );

        assertEquals(
                1024,
                CommandLimits.MAX_NO_OP_MESSAGE_LENGTH
        );

        assertEquals(
                Duration.ZERO,
                CommandLimits.DEFAULT_INITIAL_DELAY
        );

        assertEquals(
                Duration.ofHours(1),
                CommandLimits.MAX_INITIAL_DELAY
        );

        assertEquals(
                Duration.ofSeconds(1),
                CommandLimits.MIN_COMMAND_VALIDITY
        );

        assertEquals(
                Duration.ofHours(24),
                CommandLimits.MAX_COMMAND_VALIDITY
        );

        assertEquals(
                Duration.ofMinutes(5),
                CommandLimits.DEFAULT_COMMAND_VALIDITY
        );
    }

    // ========================================================
    // B. Initial delay validation
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 60, 3599, 3600})
    void shouldAcceptValidInitialDelay(long seconds) {

        assertTrue(
                CommandLimits.isValidInitialDelay(
                        Duration.ofSeconds(seconds)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {-3600, -1, 3601, 86400})
    void shouldRejectInvalidInitialDelay(long seconds) {

        assertFalse(
                CommandLimits.isValidInitialDelay(
                        Duration.ofSeconds(seconds)
                )
        );
    }

    @Test
    void shouldRejectNullInitialDelay() {

        assertFalse(
                CommandLimits.isValidInitialDelay(null)
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1000, 2000, 999999000})
    void shouldAcceptMicrosecondPrecision(long nanos) {

        assertTrue(
                CommandLimits.isValidInitialDelay(
                        Duration.ofNanos(nanos)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 999, 1001, 999999999})
    void shouldRejectSubMicrosecondPrecision(long nanos) {

        assertFalse(
                CommandLimits.isValidInitialDelay(
                        Duration.ofNanos(nanos)
                )
        );
    }

    // ========================================================
    // C. Command validity
    // ========================================================

    @ParameterizedTest
    @ValueSource(longs = {1, 60, 300, 3600, 86400})
    void shouldAcceptValidCommandDuration(long seconds) {

        assertTrue(
                CommandLimits.isValidCommandValidity(
                        Duration.ofSeconds(seconds)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 0, 86401, 172800})
    void shouldRejectInvalidCommandDuration(long seconds) {

        assertFalse(
                CommandLimits.isValidCommandValidity(
                        Duration.ofSeconds(seconds)
                )
        );
    }

    @Test
    void shouldRejectNullValidity() {

        assertFalse(
                CommandLimits.isValidCommandValidity(null)
        );
    }

    @Test
    void shouldRejectValidityBelowMinimum() {

        assertFalse(
                CommandLimits.isValidCommandValidity(
                        Duration.ofSeconds(1).minusNanos(1000)
                )
        );
    }

    @Test
    void shouldRejectValidityAboveMaximum() {

        assertFalse(
                CommandLimits.isValidCommandValidity(
                        Duration.ofHours(24).plusNanos(1000)
                )
        );
    }

    @Test
    void shouldAcceptMicrosecondValidity() {

        assertTrue(
                CommandLimits.isValidCommandValidity(
                        Duration.ofSeconds(1).plusNanos(1000)
                )
        );
    }

    @Test
    void shouldRejectNanosecondValidity() {

        assertFalse(
                CommandLimits.isValidCommandValidity(
                        Duration.ofSeconds(1).plusNanos(999)
                )
        );
    }

    // ========================================================
    // D. Scheduling window
    // ========================================================

    @Test
    void shouldAcceptDefaultSchedulingWindow() {

        assertTrue(
                CommandLimits.isValidSchedulingWindow(
                        CommandLimits.DEFAULT_INITIAL_DELAY,
                        CommandLimits.DEFAULT_COMMAND_VALIDITY
                )
        );
    }

    @Test
    void shouldRejectEqualDelayAndValidity() {

        assertFalse(
                CommandLimits.isValidSchedulingWindow(
                        Duration.ofSeconds(60),
                        Duration.ofSeconds(60)
                )
        );
    }

    @Test
    void shouldRejectDelayGreaterThanValidity() {

        assertFalse(
                CommandLimits.isValidSchedulingWindow(
                        Duration.ofSeconds(61),
                        Duration.ofSeconds(60)
                )
        );
    }

    @Test
    void shouldAcceptOneMicrosecondExecutionWindow() {

        assertTrue(
                CommandLimits.isValidSchedulingWindow(
                        Duration.ofSeconds(60)
                                .minusNanos(1000),
                        Duration.ofSeconds(60)
                )
        );
    }

    @Test
    void shouldRejectNullSchedulingParameters() {

        assertFalse(
                CommandLimits.isValidSchedulingWindow(
                        null,
                        Duration.ofSeconds(60)
                )
        );

        assertFalse(
                CommandLimits.isValidSchedulingWindow(
                        Duration.ZERO,
                        null
                )
        );
    }

    // ========================================================
    // E. Payload size
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 1024, 16383, 16384})
    void shouldAcceptValidPayloadSize(int bytes) {

        assertTrue(
                CommandLimits.isValidPayloadSize(bytes)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            16385,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidPayloadSize(int bytes) {

        assertFalse(
                CommandLimits.isValidPayloadSize(bytes)
        );
    }
}