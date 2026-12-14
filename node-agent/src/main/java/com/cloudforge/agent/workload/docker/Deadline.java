package com.cloudforge.agent.workload.docker;

import java.time.Duration;
import java.util.Objects;

/**
 * Point in time shared by all steps of one operation.
 *
 * Uses the monotonic clock, so adjusting the system time
 * cannot extend or shorten an operation.
 */
final class Deadline {

    private final long endNanos;

    private Deadline(long endNanos) {
        this.endNanos = endNanos;
    }

    static Deadline after(Duration timeout) {

        Objects.requireNonNull(
                timeout,
                "Operation timeout is required"
        );

        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException(
                    "Operation timeout must be positive"
            );
        }

        return new Deadline(
                System.nanoTime() + timeout.toNanos()
        );
    }

    /**
     * Returns the time left, or zero once the deadline passed.
     */
    Duration remaining() {
        return Duration.ofNanos(
                Math.max(0, endNanos - System.nanoTime())
        );
    }

    boolean hasPassed() {
        return remaining().isZero();
    }
}
