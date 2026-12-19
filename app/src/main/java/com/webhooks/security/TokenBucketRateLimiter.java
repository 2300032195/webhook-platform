package com.webhooks.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/** Token bucket per client, no library. Refills continuously; each request costs one token. */
@Component
public class TokenBucketRateLimiter {
    private final ConcurrentHashMap<Long, Bucket> buckets = new ConcurrentHashMap<>();
    private final double capacity;
    private final double refillPerSecond;

    public TokenBucketRateLimiter(@Value("${webhooks.rate-limit.capacity:100}") double capacity,
                                  @Value("${webhooks.rate-limit.refill-per-second:50}") double refillPerSecond) {
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
    }

    public boolean tryAcquire(long clientId) {
        return tryAcquire(clientId, System.nanoTime());
    }

    /** nowNanos is a parameter so tests can control time. */
    public boolean tryAcquire(long clientId, long nowNanos) {
        return buckets.computeIfAbsent(clientId, id -> new Bucket(capacity, nowNanos))
                .tryAcquire(capacity, refillPerSecond, nowNanos);
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefillNanos;

        Bucket(double initialTokens, long nowNanos) {
            this.tokens = initialTokens;
            this.lastRefillNanos = nowNanos;
        }

        synchronized boolean tryAcquire(double capacity, double refillPerSecond, long nowNanos) {
            double elapsedSeconds = (nowNanos - lastRefillNanos) / 1_000_000_000.0;
            if (elapsedSeconds > 0) {
                tokens = Math.min(capacity, tokens + elapsedSeconds * refillPerSecond);
                lastRefillNanos = nowNanos;
            }
            if (tokens >= 1) {
                tokens -= 1;
                return true;
            }
            return false;
        }
    }
}
