package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.command.CommandLimits;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class CommandRetryBackoffPolicyTest {

    private final CommandRetryBackoffPolicy policy =
            new CommandRetryBackoffPolicy();

    // ========================================================
    // A. Policy configuration
    // ========================================================

    @Test
    void shouldUseTwoSecondInitialDelay() {

        assertEquals(
                Duration.ofSeconds(2),
                CommandRetryBackoffPolicy.INITIAL_DELAY
        );
    }

    @Test
    void shouldUseSixtySecondMaximumDelay() {

        assertEquals(
                Duration.ofSeconds(60),
                CommandRetryBackoffPolicy.MAX_DELAY
        );
    }

    @Test
    void shouldUseMultiplierOfTwo() {

        assertEquals(
                2,
                CommandRetryBackoffPolicy.MULTIPLIER
        );
    }

    // ========================================================
    // B. Exact exponential backoff calculations
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "1, 2",
            "2, 4",
            "3, 8",
            "4, 16",
            "5, 32",
            "6, 60",
            "7, 60",
            "8, 60",
            "9, 60",
            "10, 60"
    })
    void shouldCalculateExpectedBackoff(
            int completedAttempts,
            long expectedSeconds
    ) {

        assertEquals(
                Duration.ofSeconds(expectedSeconds),
                policy.calculateDelay(completedAttempts)
        );
    }

    @Test
    void shouldReturnInitialDelayAfterFirstAttempt() {

        assertEquals(
                CommandRetryBackoffPolicy.INITIAL_DELAY,
                policy.calculateDelay(1)
        );
    }

    @Test
    void shouldCapBackoffAtMaximumDelay() {

        assertEquals(
                CommandRetryBackoffPolicy.MAX_DELAY,
                policy.calculateDelay(6)
        );
    }

    @Test
    void shouldPreserveCapForMaximumAttemptCount() {

        assertEquals(
                CommandRetryBackoffPolicy.MAX_DELAY,
                policy.calculateDelay(
                        CommandLimits.MAX_ATTEMPTS
                )
        );
    }

    // ========================================================
    // C. Invalid attempt counts
    // ========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -100,
            -1,
            0,
            11,
            100,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidCompletedAttemptCount(
            int completedAttempts
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateDelay(
                        completedAttempts
                )
        );
    }

    // ========================================================
    // D. Policy invariants
    // ========================================================

    @Test
    void shouldAlwaysReturnPositiveDelay() {

        for (int attempt = CommandLimits.MIN_ATTEMPTS;
             attempt <= CommandLimits.MAX_ATTEMPTS;
             attempt++) {

            Duration delay = policy.calculateDelay(attempt);

            assertFalse(delay.isNegative());

            assertFalse(delay.isZero());
        }
    }

    @Test
    void shouldNeverExceedMaximumDelay() {

        for (int attempt = CommandLimits.MIN_ATTEMPTS;
             attempt <= CommandLimits.MAX_ATTEMPTS;
             attempt++) {

            assertTrue(
                    policy.calculateDelay(attempt)
                            .compareTo(
                                    CommandRetryBackoffPolicy.MAX_DELAY
                            ) <= 0
            );
        }
    }

    @Test
    void shouldNeverReturnLessThanInitialDelay() {

        for (int attempt = CommandLimits.MIN_ATTEMPTS;
             attempt <= CommandLimits.MAX_ATTEMPTS;
             attempt++) {

            assertTrue(
                    policy.calculateDelay(attempt)
                            .compareTo(
                                    CommandRetryBackoffPolicy.INITIAL_DELAY
                            ) >= 0
            );
        }
    }

    @Test
    void shouldProduceNonDecreasingDelays() {

        Duration previous = policy.calculateDelay(1);

        for (int attempt = 2;
             attempt <= CommandLimits.MAX_ATTEMPTS;
             attempt++) {

            Duration current =
                    policy.calculateDelay(attempt);

            assertTrue(
                    current.compareTo(previous) >= 0
            );

            previous = current;
        }
    }

    @Test
    void shouldDoubleDelayBeforeReachingCap() {

        for (int attempt = 1;
             attempt < 5;
             attempt++) {

            Duration current =
                    policy.calculateDelay(attempt);

            Duration next =
                    policy.calculateDelay(attempt + 1);

            assertEquals(
                    current.multipliedBy(2),
                    next
            );
        }
    }

    // ========================================================
    // E. Deterministic and stateless behavior
    // ========================================================

    @Test
    void shouldProduceDeterministicResults() {

        Duration expected =
                policy.calculateDelay(4);

        for (int index = 0;
             index < 100;
             index++) {

            assertEquals(
                    expected,
                    policy.calculateDelay(4)
            );
        }
    }

    @Test
    void shouldNotRetainPreviousAttemptState() {

        policy.calculateDelay(10);

        assertEquals(
                Duration.ofSeconds(2),
                policy.calculateDelay(1)
        );

        assertEquals(
                Duration.ofSeconds(8),
                policy.calculateDelay(3)
        );
    }

    @Test
    void shouldRemainUsableAfterInvalidInput() {

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateDelay(0)
        );

        assertEquals(
                Duration.ofSeconds(2),
                policy.calculateDelay(1)
        );
    }
}