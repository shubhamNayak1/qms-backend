package com.qms.security.ratelimit;

/**
 * Block #24 — thread-safe, dependency-free token bucket.
 *
 * Tokens refill at a steady rate up to the configured capacity. One call to
 * {@link #tryConsume()} either takes a token (returns true) or returns false
 * if the bucket is empty. Implementation uses nanos + synchronized refill
 * to avoid pulling in Bucket4j for what is effectively one algorithm.
 */
public class TokenBucket {

    private final long  capacity;
    private final double refillPerNano;

    private double availableTokens;
    private long   lastRefillNanos;

    public TokenBucket(long capacity, long refillTokens, long refillPeriodMillis) {
        if (capacity <= 0 || refillTokens <= 0 || refillPeriodMillis <= 0) {
            throw new IllegalArgumentException("TokenBucket: all args must be > 0");
        }
        this.capacity        = capacity;
        this.refillPerNano   = (double) refillTokens / (refillPeriodMillis * 1_000_000d);
        this.availableTokens = capacity;
        this.lastRefillNanos = System.nanoTime();
    }

    public synchronized boolean tryConsume() {
        long now = System.nanoTime();
        double refill = (now - lastRefillNanos) * refillPerNano;
        if (refill > 0) {
            availableTokens = Math.min(capacity, availableTokens + refill);
            lastRefillNanos = now;
        }
        if (availableTokens >= 1.0) {
            availableTokens -= 1.0;
            return true;
        }
        return false;
    }
}
