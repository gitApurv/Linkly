package com.linkly.security;

import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class RateLimiterService {

    private final StringRedisTemplate redisTemplate;
    private DefaultRedisScript<Long> rateLimitScript;

    public RateLimiterService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @PostConstruct
    public void init() {
        this.rateLimitScript = new DefaultRedisScript<>();
        this.rateLimitScript.setLocation(new ClassPathResource("scripts/sliding_window_rate_limiter.lua"));
        this.rateLimitScript.setResultType(Long.class);
    }

    /**
     * Sliding window token bucket rate limiter using an atomic Redis Lua script.
     * Evaluates IP bans, zremrangebyscore, zcard, zadd, and expire in a single round-trip.
     *
     * @param tier          Rate limiting tier (e.g. "creation", "redirect", "analytics")
     * @param clientIp      The remote caller's IP address
     * @param limit         Maximum allowed requests in the time window
     * @param windowSeconds Window duration in seconds
     * @return true if request is within limits, false if throttled or banned
     */
    public boolean allowRequest(String tier, String clientIp, int limit, int windowSeconds) {
        String key = "linkly:ratelimit:" + tier + ":" + clientIp;
        long now = Instant.now().toEpochMilli();
        long windowStart = now - (windowSeconds * 1000L);
        String nonce = String.valueOf(ThreadLocalRandom.current().nextInt(1_000_000));

        try {
            Long result = redisTemplate.execute(
                    rateLimitScript,
                    Collections.singletonList(key),
                    clientIp,
                    String.valueOf(now),
                    String.valueOf(windowStart),
                    String.valueOf(limit),
                    String.valueOf(windowSeconds),
                    nonce
            );

            return result != null && result == 1L;
        } catch (Exception e) {
            return allowRequestFallback(tier, clientIp, limit, windowSeconds, now, windowStart);
        }
    }

    private boolean allowRequestFallback(String tier, String clientIp, int limit, int windowSeconds, long now, long windowStart) {
        if (isIpBanned(clientIp)) {
            return false;
        }

        String key = "linkly:ratelimit:" + tier + ":" + clientIp;
        redisTemplate.opsForZSet().removeRangeByScore(key, 0, windowStart);
        Long currentCount = redisTemplate.opsForZSet().zCard(key);
        if (currentCount != null && currentCount >= limit) {
            return false;
        }

        redisTemplate.opsForZSet().add(key, String.valueOf(now) + "_" + ThreadLocalRandom.current().nextInt(10000), now);
        redisTemplate.expire(key, Duration.ofSeconds(windowSeconds + 1));
        return true;
    }

    /**
     * Records a 404 Not Found event for an IP.
     * If 404s exceed threshold within windowSeconds, bans the IP for banSeconds.
     */
    public void recordNotFound(String clientIp, int threshold, int windowSeconds, int banSeconds) {
        String key = "linkly:404s:" + clientIp;
        long now = Instant.now().toEpochMilli();
        long windowStart = now - (windowSeconds * 1000L);

        redisTemplate.opsForZSet().removeRangeByScore(key, 0, windowStart);
        redisTemplate.opsForZSet().add(key, String.valueOf(now) + "_" + ThreadLocalRandom.current().nextInt(10000), now);
        redisTemplate.expire(key, Duration.ofSeconds(windowSeconds + 1));

        Long count = redisTemplate.opsForZSet().zCard(key);
        if (count != null && count >= threshold) {
            String banKey = "linkly:banned:ip:" + clientIp;
            redisTemplate.opsForValue().set(banKey, "banned", Duration.ofSeconds(banSeconds));
        }
    }

    public boolean isIpBanned(String clientIp) {
        String banKey = "linkly:banned:ip:" + clientIp;
        Boolean isBanned = redisTemplate.hasKey(banKey);
        return Boolean.TRUE.equals(isBanned);
    }
}
