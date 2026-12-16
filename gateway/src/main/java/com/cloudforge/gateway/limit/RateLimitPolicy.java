package com.cloudforge.gateway.limit;

import java.time.Duration;
import java.util.Objects;

/**
 * The budget of one token bucket.
 *
 * <p>A bucket holds at most {@code capacity} tokens and starts full.
 * It gains {@code refillTokens} tokens every {@code refillPeriod},
 * continuously: half a period adds half of them.
 *
 * @param capacity     largest number of tokens, the burst
 * @param refillTokens tokens added per refill period, the sustained rate
 * @param refillPeriod period of the sustained rate
 */
public record RateLimitPolicy(int capacity, int refillTokens, Duration refillPeriod) {

    public static final int MAX_TOKENS = 1_000_000;
    public static final Duration MIN_PERIOD = Duration.ofMillis(1);
    public static final Duration MAX_PERIOD = Duration.ofHours(1);

    public RateLimitPolicy {

        Objects.requireNonNull(refillPeriod, "Refill period is required");

        if (capacity < 1 || capacity > MAX_TOKENS) {
            throw new IllegalArgumentException("Capacity must be between 1 and " + MAX_TOKENS);
        }
        if (refillTokens < 1 || refillTokens > MAX_TOKENS) {
            throw new IllegalArgumentException("Refill tokens must be between 1 and " + MAX_TOKENS);
        }
        if (refillPeriod.compareTo(MIN_PERIOD) < 0 || refillPeriod.compareTo(MAX_PERIOD) > 0) {
            throw new IllegalArgumentException("Refill period must be between 1 ms and 1 hour");
        }
    }

    /** A policy that refills a number of tokens every second. */
    public static RateLimitPolicy perSecond(int capacity, int refillTokens) {
        return new RateLimitPolicy(capacity, refillTokens, Duration.ofSeconds(1));
    }

    long periodNanos() {
        return refillPeriod.toNanos();
    }
}
