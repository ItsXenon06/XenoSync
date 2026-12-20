package com.cloudide.backend.common.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class RateLimiter {

    private static final long MAX_BUCKETS = 100_000;
    private final Cache<String, Bucket> buckets;

    public RateLimiter() {
        // 26h exceeds the longest policy window (REPORTS_USER = 1 day)
        this.buckets = Caffeine.newBuilder()
                .maximumSize(MAX_BUCKETS)
                .expireAfterAccess(Duration.ofHours(26))
                .build();
    }

    public Decision tryConsume(RateLimitPolicy policy, String key) {
        String bucketKey = policy.name() + ":" + key;
        Bucket bucket = buckets.get(bucketKey, k -> createBucket(policy));
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            return new Decision(true, 0);
        }
        long retryAfterSeconds = Math.max(1, (probe.getNanosToWaitForRefill() + 999_999_999L) / 1_000_000_000L);
        return new Decision(false, retryAfterSeconds);
    }

    private static Bucket createBucket(RateLimitPolicy policy) {
        Bandwidth limit = Bandwidth.builder()
                .capacity(policy.capacity())
                .refillGreedy(policy.capacity(), policy.period())
                .build();
        return Bucket.builder().addLimit(limit).build();
    }

    public record Decision(boolean allowed, long retryAfterSeconds) {}
}
