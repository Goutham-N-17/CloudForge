package com.cloudforge.gateway.limit;

import com.cloudforge.gateway.route.RouteKey;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RateLimiterTest {

    private static final long SECOND = 1_000_000_000L;
    private static final RouteKey WEB = new RouteKey("demo", "web");
    private static final RouteKey API = new RouteKey("demo", "api");
    private static final RateLimitPolicy TWO_PER_SECOND = RateLimitPolicy.perSecond(2, 2);

    private final AtomicLong now = new AtomicLong(42 * SECOND);

    @Test
    void shouldKeepASeparateBudgetPerClientAndRoute() {

        RateLimiter limiter = new RateLimiter(now::get, 100);

        assertEquals(2, allowed(limiter, new RateKey(WEB, "10.0.0.1"), 5));
        assertEquals(2, allowed(limiter, new RateKey(WEB, "10.0.0.2"), 5));
        assertEquals(2, allowed(limiter, new RateKey(API, "10.0.0.1"), 5));
        assertEquals(3, limiter.trackedKeys());
    }

    @Test
    void shouldRefillABucketOverTime() {

        RateLimiter limiter = new RateLimiter(now::get, 100);
        RateKey key = new RateKey(WEB, "10.0.0.1");

        assertEquals(2, allowed(limiter, key, 5));

        now.addAndGet(SECOND / 2);

        assertEquals(1, allowed(limiter, key, 5));
    }

    @Test
    void shouldChargeNewClientsToTheSharedOverflowBucketWhenFull() {

        RateLimiter limiter = new RateLimiter(now::get, 2);

        limiter.acquire(new RateKey(WEB, "10.0.0.1"), TWO_PER_SECOND);
        limiter.acquire(new RateKey(WEB, "10.0.0.2"), TWO_PER_SECOND);

        RateKey third = new RateKey(WEB, "10.0.0.3");
        RateKey fourth = new RateKey(WEB, "10.0.0.4");

        assertTrue(limiter.acquire(third, TWO_PER_SECOND).allowed());
        assertTrue(limiter.acquire(fourth, TWO_PER_SECOND).allowed());
        assertFalse(limiter.acquire(third, TWO_PER_SECOND).allowed());
        assertFalse(limiter.acquire(fourth, TWO_PER_SECOND).allowed());
        assertFalse(limiter.hasOwnBucket(third));
        assertEquals(2, limiter.trackedKeys());

        RateKey otherRoute = new RateKey(API, "10.0.0.3");

        assertTrue(limiter.acquire(otherRoute, TWO_PER_SECOND).allowed());
    }

    @Test
    void shouldFreeTheSlotsOfRefilledBuckets() {

        RateLimiter limiter = new RateLimiter(now::get, 2);
        RateKey first = new RateKey(WEB, "10.0.0.1");
        RateKey second = new RateKey(WEB, "10.0.0.2");

        limiter.acquire(first, TWO_PER_SECOND);
        limiter.acquire(second, TWO_PER_SECOND);

        now.addAndGet(SECOND);

        RateKey third = new RateKey(WEB, "10.0.0.3");

        assertTrue(limiter.acquire(third, TWO_PER_SECOND).allowed());
        assertTrue(limiter.hasOwnBucket(third));
        assertTrue(limiter.trackedKeys() <= 2);
    }

    @Test
    void shouldNeverForgetABucketThatOwesTokens() {

        RateLimiter limiter = new RateLimiter(now::get, 1);
        RateKey busy = new RateKey(WEB, "10.0.0.1");

        assertEquals(2, allowed(limiter, busy, 3));

        for (int i = 0; i < 10; i++) {
            limiter.acquire(new RateKey(WEB, "10.0.1." + i), TWO_PER_SECOND);
        }

        assertTrue(limiter.hasOwnBucket(busy));
        assertFalse(limiter.acquire(busy, TWO_PER_SECOND).allowed());
    }

    @Test
    void shouldPassExactlyTheBudgetOfOneKeyUnderConcurrency() throws Exception {

        RateLimiter limiter = new RateLimiter(now::get, 100);
        RateLimitPolicy policy = RateLimitPolicy.perSecond(50, 1);
        RateKey key = new RateKey(WEB, "10.0.0.1");
        AtomicInteger passed = new AtomicInteger();

        concurrently(16, thread -> {
            for (int i = 0; i < 100; i++) {
                if (limiter.acquire(key, policy).allowed()) {
                    passed.incrementAndGet();
                }
            }
        });

        assertEquals(50, passed.get());
    }

    @Test
    void shouldStayWithinTheKeyLimitAndBudgetForManyClients() throws Exception {

        int maxKeys = 10;
        RateLimiter limiter = new RateLimiter(now::get, maxKeys);
        RateLimitPolicy policy = RateLimitPolicy.perSecond(5, 1);
        AtomicInteger passed = new AtomicInteger();

        concurrently(8, thread -> {
            for (int i = 0; i < 500; i++) {
                RateKey key = new RateKey(WEB, "10." + thread + "." + (i / 250) + "." + (i % 250));
                if (limiter.acquire(key, policy).allowed()) {
                    passed.incrementAndGet();
                }
            }
        });

        assertTrue(limiter.trackedKeys() <= maxKeys);
        assertTrue(passed.get() <= (maxKeys + 1) * 5, "Passed " + passed.get());
    }

    @Test
    void shouldNotLetEvictionResetTheBudgetOfAKey() throws Exception {

        RateLimiter limiter = new RateLimiter(now::get, 4);
        RateLimitPolicy policy = RateLimitPolicy.perSecond(3, 1_000);
        RateKey watched = new RateKey(WEB, "10.0.0.1");
        long started = now.get();
        AtomicInteger watchedPassed = new AtomicInteger();
        AtomicBoolean running = new AtomicBoolean(true);
        ExecutorService threads = Executors.newFixedThreadPool(3);

        try {
            Future<?> clock = threads.submit(() -> {
                for (int i = 0; i < 20_000; i++) {
                    now.addAndGet(1_000);
                }
                running.set(false);
            });

            Future<?> others = threads.submit(() -> {
                int client = 0;
                while (running.get()) {
                    limiter.acquire(new RateKey(WEB, "10.1.0." + (client++ % 200)), policy);
                }
            });

            Future<?> user = threads.submit(() -> {
                while (running.get()) {
                    if (limiter.acquire(watched, policy).allowed()) {
                        watchedPassed.incrementAndGet();
                    }
                }
            });

            clock.get(60, TimeUnit.SECONDS);
            others.get(60, TimeUnit.SECONDS);
            user.get(60, TimeUnit.SECONDS);
        } finally {
            threads.shutdownNow();
        }

        long elapsed = now.get() - started;
        long budget = 3 + elapsed * 1_000 / SECOND;

        assertTrue(watchedPassed.get() <= budget,
                "Passed " + watchedPassed.get() + " of a budget of " + budget);
        assertTrue(limiter.trackedKeys() <= 4);
    }

    @Test
    void shouldRequireAtLeastOneKey() {

        assertThrows(IllegalArgumentException.class, () -> new RateLimiter(now::get, 0));
        assertThrows(NullPointerException.class, () -> new RateLimiter(null, 1));
    }

    private int allowed(RateLimiter limiter, RateKey key, int attempts) {

        int allowed = 0;

        for (int i = 0; i < attempts; i++) {
            if (limiter.acquire(key, TWO_PER_SECOND).allowed()) {
                allowed++;
            }
        }

        return allowed;
    }

    private static void concurrently(int threads, ThreadBody body) throws Exception {

        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch done = new CountDownLatch(threads);

        try {
            List<Future<?>> futures = new ArrayList<>();

            for (int t = 0; t < threads; t++) {
                int thread = t;
                futures.add(pool.submit(() -> {
                    try {
                        barrier.await();
                        body.run(thread);
                    } finally {
                        done.countDown();
                    }
                    return null;
                }));
            }

            assertTrue(done.await(60, TimeUnit.SECONDS));

            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface ThreadBody {
        void run(int thread) throws Exception;
    }
}
