package com.cloudforge.gateway.limit;

import java.time.Duration;
import java.util.Objects;

/**
 * A token bucket on monotonic time, with exact integer arithmetic.
 *
 * <p>The balance is kept in units of one nanosecond of one token's
 * refill: a token is worth {@code refillPeriod} nanoseconds times one,
 * and every elapsed nanosecond adds {@code refillTokens} units. So
 * refill never rounds, and a balance never exceeds the capacity nor
 * falls below zero. With the limits of {@link RateLimitPolicy} the
 * largest balance is below {@link Long#MAX_VALUE}.
 *
 * <p>Refill, the check and the debit happen under one lock, and a
 * refused request takes nothing.
 */
public final class TokenBucket {

    private final RateLimitPolicy policy;
    private final long unitsPerToken;
    private final long capacityUnits;
    private long balance;
    private long updatedAt;

    /** Creates a full bucket at the given time. */
    public TokenBucket(RateLimitPolicy policy, long nowNanos) {

        this.policy = Objects.requireNonNull(policy, "Rate limit policy is required");
        this.unitsPerToken = policy.periodNanos();
        this.capacityUnits = Math.multiplyExact((long) policy.capacity(), unitsPerToken);
        this.balance = capacityUnits;
        this.updatedAt = nowNanos;
    }

    public RateLimitPolicy policy() {
        return policy;
    }

    /** Takes one token if it is there. */
    public synchronized RateDecision tryAcquire(long nowNanos) {
        return tryAcquire(nowNanos, 1);
    }

    /**
     * Takes tokens if they are all there.
     *
     * @throws IllegalArgumentException for a cost below 1 or above the
     *                                  capacity, which could never pass
     */
    public synchronized RateDecision tryAcquire(long nowNanos, int cost) {

        if (cost < 1 || cost > policy.capacity()) {
            throw new IllegalArgumentException("Cost must be between 1 and the capacity");
        }

        refill(nowNanos);

        long needed = cost * unitsPerToken;

        if (balance >= needed) {
            balance -= needed;
            return RateDecision.ALLOWED;
        }

        long missing = needed - balance;

        return RateDecision.refused(Duration.ofNanos(Math.ceilDiv(missing, policy.refillTokens())));
    }

    /** Whether the bucket has refilled to its capacity. */
    public synchronized boolean isFull(long nowNanos) {

        refill(nowNanos);

        return balance == capacityUnits;
    }

    /** Whole tokens available now. */
    public synchronized long availableTokens(long nowNanos) {

        refill(nowNanos);

        return balance / unitsPerToken;
    }

    private void refill(long nowNanos) {

        long elapsed = nowNanos - updatedAt;

        if (elapsed <= 0) {
            return;
        }

        updatedAt = nowNanos;

        long missing = capacityUnits - balance;

        if (missing == 0) {
            return;
        }

        if (elapsed >= Math.ceilDiv(missing, policy.refillTokens())) {
            balance = capacityUnits;
        } else {
            balance += elapsed * policy.refillTokens();
        }
    }
}
