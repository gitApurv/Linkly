package com.linkly.streams;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class LiveMetricsSink {

    private static final String LIVE_PREFIX = "linkly:live:";
    private static final Duration LIVE_TTL = Duration.ofMinutes(15);

    private final StringRedisTemplate redisTemplate;

    public LiveMetricsSink(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Updates rolling live click counters in Redis for real-time dashboard tickers.
     */
    public void recordLiveClick(String shortCode, long clickCount) {
        String key = LIVE_PREFIX + shortCode;
        redisTemplate.opsForValue().set(key, String.valueOf(clickCount), LIVE_TTL);
    }
}
