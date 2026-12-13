package com.cloudforge.controlplane.command.domain;

import com.cloudforge.common.command.CommandLimits;

import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Calculates deterministic, bounded exponential
 * backoff delays between command execution attempts.
 *
 * This policy does not authorize retries or modify
 * command lifecycle state.
 */
@Component
public final class CommandRetryBackoffPolicy {

    public static final Duration INITIAL_DELAY =
            Duration.ofSeconds(2);

    public static final Duration MAX_DELAY =
            Duration.ofSeconds(60);

    public static final int MULTIPLIER = 2;

    /**
     * Calculates the waiting period before another
     * execution attempt may become available.
     *
     * @param completedAttempts number of attempts
     *                          already allocated
     * @return bounded retry delay
     */
    public Duration calculateDelay(int completedAttempts) {

        if (!CommandLimits.isValidMaxAttempts(
                completedAttempts)) {

            throw new IllegalArgumentException(
                    "Invalid completed attempt count"
            );
        }

        long delaySeconds = INITIAL_DELAY.toSeconds();

        long maximumSeconds = MAX_DELAY.toSeconds();

        for (int index = 1;
             index < completedAttempts;
             index++) {

            if (delaySeconds >= maximumSeconds) {

                return MAX_DELAY;
            }

            // Avoid multiplication overflow by
            // checking the maximum before multiplying.

            if (delaySeconds >
                    maximumSeconds / MULTIPLIER) {

                return MAX_DELAY;
            }

            delaySeconds *= MULTIPLIER;
        }

        return Duration.ofSeconds(
                Math.min(delaySeconds, maximumSeconds)
        );
    }
}