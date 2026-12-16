package com.cloudforge.gateway.limit;

import com.cloudforge.gateway.route.RouteKey;

import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Token buckets for the clients of every route, within a fixed number
 * of tracked keys.
 *
 * <p>Each key has its own bucket and its own lock, so unrelated keys
 * do not wait for each other. A bucket is created full on the first
 * request of its key.
 *
 * <p>When every slot is taken, the limiter removes buckets that have
 * refilled to their capacity. Such a bucket owes nothing: a new
 * bucket for the same key would start in the same state, so removing
 * it cannot reset an outstanding debt. A removed bucket is marked
 * retired under its own lock, and a request that finds a retired
 * bucket looks its key up again, so a key never has two live buckets.
 * One pass inspects at most {@link #EVICTION_BATCH} buckets.
 *
 * <p>If no slot can be freed, a new client is charged to the overflow
 * bucket of its route, which all such clients share with the route's
 * budget. New clients are then limited together, never let through
 * unlimited.
 *
 * <p>The policy of a route is fixed for the life of the process: a
 * bucket keeps the policy it was created with.
 */
public final class RateLimiter {

    public static final int EVICTION_BATCH = 256;

    private final MonotonicClock clock;
    private final int maxKeys;
    private final Map<RateKey, Entry> entries = new ConcurrentHashMap<>();
    private final Map<RouteKey, TokenBucket> overflow = new ConcurrentHashMap<>();
    private final AtomicInteger used = new AtomicInteger();
    private final Object sweepLock = new Object();
    private Iterator<Map.Entry<RateKey, Entry>> sweep = entries.entrySet().iterator();

    public RateLimiter(MonotonicClock clock, int maxKeys) {

        this.clock = Objects.requireNonNull(clock, "Clock is required");

        if (maxKeys < 1) {
            throw new IllegalArgumentException("At least one key must be tracked");
        }

        this.maxKeys = maxKeys;
    }

    /** Charges one token to the bucket of the key. */
    public RateDecision acquire(RateKey key, RateLimitPolicy policy) {

        Objects.requireNonNull(key, "Rate key is required");
        Objects.requireNonNull(policy, "Rate limit policy is required");

        while (true) {

            long now = clock.nanoTime();
            Entry entry = entries.get(key);

            if (entry == null) {
                if (!reserveSlot(now)) {
                    return overflowBucket(key.route(), policy, now).tryAcquire(now);
                }
                Entry created = new Entry(new TokenBucket(policy, now));
                entry = entries.putIfAbsent(key, created);
                if (entry == null) {
                    entry = created;
                } else {
                    used.decrementAndGet();
                }
            }

            synchronized (entry) {
                if (!entry.retired) {
                    return entry.bucket.tryAcquire(now);
                }
            }
        }
    }

    /** Number of keys with their own bucket. */
    public int trackedKeys() {
        return used.get();
    }

    boolean hasOwnBucket(RateKey key) {
        return entries.containsKey(key);
    }

    private boolean reserveSlot(long now) {

        if (tryReserve()) {
            return true;
        }

        evictFullBuckets(now);

        return tryReserve();
    }

    private boolean tryReserve() {

        while (true) {
            int current = used.get();
            if (current >= maxKeys) {
                return false;
            }
            if (used.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    private void evictFullBuckets(long now) {

        synchronized (sweepLock) {
            for (int inspected = 0; inspected < EVICTION_BATCH; inspected++) {
                if (!sweep.hasNext()) {
                    sweep = entries.entrySet().iterator();
                    if (!sweep.hasNext()) {
                        return;
                    }
                }
                evictIfFull(sweep.next(), now);
            }
        }
    }

    private void evictIfFull(Map.Entry<RateKey, Entry> candidate, long now) {

        Entry entry = candidate.getValue();

        synchronized (entry) {
            if (!entry.retired
                    && entry.bucket.isFull(now)
                    && entries.remove(candidate.getKey(), entry)) {
                entry.retired = true;
                used.decrementAndGet();
            }
        }
    }

    private TokenBucket overflowBucket(RouteKey route, RateLimitPolicy policy, long now) {

        return overflow.computeIfAbsent(route, key -> new TokenBucket(policy, now));
    }

    private static final class Entry {

        private final TokenBucket bucket;
        private boolean retired;

        private Entry(TokenBucket bucket) {
            this.bucket = bucket;
        }
    }
}
