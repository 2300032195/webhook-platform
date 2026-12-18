package com.webhooks.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenBucketRateLimiterTest {

    private static final long SECOND = 1_000_000_000L;

    @Test
    void allowsUpToCapacityThenRejectsThenRefills() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(2, 1); // capacity 2, +1 token per second
        assertThat(limiter.tryAcquire(1, 0)).isTrue();
        assertThat(limiter.tryAcquire(1, 0)).isTrue();
        assertThat(limiter.tryAcquire(1, 0)).isFalse();          // bucket empty
        assertThat(limiter.tryAcquire(1, SECOND)).isTrue();      // one token refilled
        assertThat(limiter.tryAcquire(1, SECOND)).isFalse();
    }

    @Test
    void clientsHaveSeparateBuckets() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(1, 1);
        assertThat(limiter.tryAcquire(1, 0)).isTrue();
        assertThat(limiter.tryAcquire(1, 0)).isFalse();
        assertThat(limiter.tryAcquire(2, 0)).isTrue();
    }

    @Test
    void neverRefillsAboveCapacity() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(2, 1);
        assertThat(limiter.tryAcquire(1, 0)).isTrue();
        // wait a long time: bucket is capped at 2 tokens, not 100
        assertThat(limiter.tryAcquire(1, 100 * SECOND)).isTrue();
        assertThat(limiter.tryAcquire(1, 100 * SECOND)).isTrue();
        assertThat(limiter.tryAcquire(1, 100 * SECOND)).isFalse();
    }
}
