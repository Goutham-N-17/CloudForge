package com.cloudforge.gateway.limit;

/**
 * A source of monotonic time in nanoseconds. Only differences between
 * two readings have a meaning; the wall clock is never used.
 */
@FunctionalInterface
public interface MonotonicClock {

    MonotonicClock SYSTEM = System::nanoTime;

    long nanoTime();
}
