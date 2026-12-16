package com.cloudforge.gateway.limit;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TokenBucketTest {

    private static final long SECOND = 1_000_000_000L;
    private static final long START = 123_456_789L;

    @Test
    void shouldPassExactlyTheCapacityAtFrozenTime() {

        TokenBucket bucket = new TokenBucket(RateLimitPolicy.perSecond(5, 1), START);

        for (int i = 0; i < 5; i++) {
            assertTrue(bucket.tryAcquire(START).allowed());
        }

        assertFalse(bucket.tryAcquire(START).allowed());
        assertEquals(0, bucket.availableTokens(START));
    }

    @Test
    void shouldNotTakeTokensForARefusedRequest() {

        TokenBucket bucket = new TokenBucket(RateLimitPolicy.perSecond(1, 1), START);

        assertTrue(bucket.tryAcquire(START).allowed());

        for (int i = 0; i < 100; i++) {
            assertFalse(bucket.tryAcquire(START + SECOND / 2).allowed());
        }

        assertTrue(bucket.tryAcquire(START + SECOND).allowed());
    }

    @Test
    void shouldRefillAtTheConfiguredRate() {

        TokenBucket bucket = new TokenBucket(RateLimitPolicy.perSecond(10, 2), START);

        drain(bucket, START);

        assertEquals(0, bucket.availableTokens(START + SECOND / 2 - 1));
        assertEquals(1, bucket.availableTokens(START + SECOND / 2));
        assertEquals(2, bucket.availableTokens(START + SECOND));
        assertEquals(5, bucket.availableTokens(START + 5 * SECOND / 2));
    }

    @Test
    void shouldKeepFractionsOfATokenBetweenRequests() {

        TokenBucket bucket = new TokenBucket(new RateLimitPolicy(1, 1, Duration.ofSeconds(3)), START);

        drain(bucket, START);

        assertFalse(bucket.tryAcquire(START + SECOND).allowed());
        assertFalse(bucket.tryAcquire(START + 2 * SECOND).allowed());
        assertFalse(bucket.tryAcquire(START + 3 * SECOND - 1).allowed());
        assertTrue(bucket.tryAcquire(START + 3 * SECOND).allowed());
    }

    @Test
    void shouldNeverExceedTheCapacityAfterALongIdlePeriod() {

        TokenBucket bucket = new TokenBucket(RateLimitPolicy.perSecond(3, 1_000), START);

        drain(bucket, START);

        long later = START + 365L * 24 * 3600 * SECOND;

        assertTrue(bucket.isFull(later));
        assertEquals(3, bucket.availableTokens(later));
        drain(bucket, later);
        assertFalse(bucket.tryAcquire(later).allowed());
    }

    @Test
    void shouldStartFull() {

        TokenBucket bucket = new TokenBucket(RateLimitPolicy.perSecond(4, 1), START);

        assertTrue(bucket.isFull(START));
        assertEquals(4, bucket.availableTokens(START));
    }

    @Test
    void shouldAnswerTheTimeUntilTheNextToken() {

        TokenBucket bucket = new TokenBucket(RateLimitPolicy.perSecond(2, 4), START);

        drain(bucket, START);

        RateDecision refused = bucket.tryAcquire(START);

        assertFalse(refused.allowed());
        assertEquals(Duration.ofMillis(250), refused.retryAfter());
        assertEquals(1, refused.retryAfterSeconds());

        RateDecision almost = bucket.tryAcquire(START + SECOND / 4 - 1);

        assertEquals(Duration.ofNanos(1), almost.retryAfter());
        assertEquals(1, almost.retryAfterSeconds());
        assertTrue(bucket.tryAcquire(START + SECOND / 4).allowed());
    }

    @Test
    void shouldRoundRetryAfterUpToWholeSeconds() {

        TokenBucket slow = new TokenBucket(new RateLimitPolicy(1, 1, Duration.ofSeconds(90)), START);

        drain(slow, START);

        RateDecision refused = slow.tryAcquire(START + SECOND);

        assertEquals(Duration.ofSeconds(89), refused.retryAfter());
        assertEquals(89, refused.retryAfterSeconds());

        RateDecision fraction = slow.tryAcquire(START + SECOND + 1);

        assertEquals(89, fraction.retryAfterSeconds());
        assertEquals(Duration.ofSeconds(89).minusNanos(1), fraction.retryAfter());
    }

    @Test
    void shouldChargeAndCheckLargerCosts() {

        TokenBucket bucket = new TokenBucket(RateLimitPolicy.perSecond(5, 1), START);

        assertTrue(bucket.tryAcquire(START, 3).allowed());
        assertFalse(bucket.tryAcquire(START, 3).allowed());
        assertEquals(2, bucket.availableTokens(START));
        assertEquals(Duration.ofSeconds(1), bucket.tryAcquire(START, 3).retryAfter());
        assertThrows(IllegalArgumentException.class, () -> bucket.tryAcquire(START, 6));
        assertThrows(IllegalArgumentException.class, () -> bucket.tryAcquire(START, 0));
    }

    @Test
    void shouldIgnoreTimeThatRunsBackwards() {

        TokenBucket bucket = new TokenBucket(RateLimitPolicy.perSecond(1, 1), START);

        assertTrue(bucket.tryAcquire(START).allowed());
        assertFalse(bucket.tryAcquire(START - 10 * SECOND).allowed());
        assertTrue(bucket.tryAcquire(START + SECOND).allowed());
    }

    @Test
    void shouldHandleTheNanoTimeCounterWrapping() {

        long nearEnd = Long.MAX_VALUE - SECOND / 2;
        TokenBucket bucket = new TokenBucket(RateLimitPolicy.perSecond(1, 1), nearEnd);

        assertTrue(bucket.tryAcquire(nearEnd).allowed());
        assertFalse(bucket.tryAcquire(nearEnd + SECOND / 4).allowed());
        assertTrue(bucket.tryAcquire(nearEnd + SECOND).allowed());
    }

    @Test
    void shouldStayExactAtTheLargestBudget() {

        RateLimitPolicy largest = new RateLimitPolicy(
                RateLimitPolicy.MAX_TOKENS, RateLimitPolicy.MAX_TOKENS, RateLimitPolicy.MAX_PERIOD);
        TokenBucket bucket = new TokenBucket(largest, START);

        assertTrue(bucket.tryAcquire(START, RateLimitPolicy.MAX_TOKENS).allowed());
        assertEquals(0, bucket.availableTokens(START));

        long period = RateLimitPolicy.MAX_PERIOD.toNanos();

        assertEquals(RateLimitPolicy.MAX_TOKENS / 2, bucket.availableTokens(START + period / 2));
        assertEquals(RateLimitPolicy.MAX_TOKENS, bucket.availableTokens(START + 10 * period));
        assertTrue(bucket.isFull(START + 10 * period));
    }

    @Test
    void shouldValidateThePolicy() {

        assertThrows(IllegalArgumentException.class, () -> RateLimitPolicy.perSecond(0, 1));
        assertThrows(IllegalArgumentException.class, () -> RateLimitPolicy.perSecond(1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> RateLimitPolicy.perSecond(RateLimitPolicy.MAX_TOKENS + 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new RateLimitPolicy(1, 1, Duration.ofNanos(999_999)));
        assertThrows(IllegalArgumentException.class,
                () -> new RateLimitPolicy(1, 1, Duration.ofHours(1).plusNanos(1)));
        assertThrows(NullPointerException.class, () -> new RateLimitPolicy(1, 1, null));
    }

    @Test
    void shouldKeepTheDecisionConsistent() {

        assertThrows(IllegalArgumentException.class, () -> new RateDecision(true, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> RateDecision.refused(Duration.ZERO));
        assertEquals(0, RateDecision.ALLOWED.retryAfterSeconds());
    }

    private static void drain(TokenBucket bucket, long now) {
        while (bucket.tryAcquire(now).allowed()) {
            // take every token
        }
    }
}
