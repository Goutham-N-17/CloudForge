package com.cloudforge.agent.heartbeat;

import java.time.Duration;

public final class HeartbeatRetryPolicy {

    private static final long INITIAL_DELAY_SECONDS = 2;

    private static final long MAXIMUM_DELAY_SECONDS = 30;

    public Duration delayFor(int consecutiveFailures) {

        if (consecutiveFailures <= 0) {

            throw new IllegalArgumentException(
                    "Failure count must be positive"
            );
        }

        long delaySeconds = INITIAL_DELAY_SECONDS;

        for (int i = 1;
             i < consecutiveFailures
                     && delaySeconds < MAXIMUM_DELAY_SECONDS;
             i++) {

            delaySeconds = Math.min(
                    delaySeconds * 2,
                    MAXIMUM_DELAY_SECONDS
            );
        }

        return Duration.ofSeconds(delaySeconds);
    }
}