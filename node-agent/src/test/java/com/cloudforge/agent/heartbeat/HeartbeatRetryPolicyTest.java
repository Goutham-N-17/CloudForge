package com.cloudforge.agent.heartbeat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class HeartbeatRetryPolicyTest {

    private final HeartbeatRetryPolicy policy =
            new HeartbeatRetryPolicy();

    @ParameterizedTest
    @CsvSource({
            "1, 2",
            "2, 4",
            "3, 8",
            "4, 16",
            "5, 30",
            "6, 30",
            "7, 30",
            "10, 30",
            "100, 30",
            "1000, 30",
            "2147483647, 30"
    })
    void shouldCalculateBoundedBackoff(
            int failures,
            long expectedSeconds
    ) {

        assertEquals(
                Duration.ofSeconds(expectedSeconds),
                policy.delayFor(failures)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            -1,
            -100,
            Integer.MIN_VALUE
    })
    void shouldRejectInvalidFailureCount(
            int failures
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.delayFor(failures)
        );
    }

    @Test
    void shouldNeverExceedMaximumDelay() {

        for (int failures = 1;
             failures <= 10000;
             failures++) {

            Duration delay =
                    policy.delayFor(failures);

            assertTrue(
                    delay.compareTo(
                            Duration.ofSeconds(30)
                    ) <= 0
            );
        }
    }

    @Test
    void shouldNeverDecreaseDelay() {

        Duration previous = policy.delayFor(1);

        for (int failures = 2;
             failures <= 100;
             failures++) {

            Duration current =
                    policy.delayFor(failures);

            assertTrue(
                    current.compareTo(previous) >= 0
            );

            previous = current;
        }
    }

    @Test
    void shouldBeStateless() {

        policy.delayFor(100);

        assertEquals(
                Duration.ofSeconds(2),
                policy.delayFor(1)
        );
    }
}