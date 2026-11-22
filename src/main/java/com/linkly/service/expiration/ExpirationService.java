package com.linkly.service.expiration;

import com.linkly.domain.LinkStatus;
import com.linkly.dto.CachedLinkDto;
import com.linkly.service.cache.LinkCacheService;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Collections;

@Service
public class ExpirationService {

    private static final String COUNTER_PREFIX = "linkly:counter:";

    private final StringRedisTemplate redisTemplate;
    private final LinkCacheService linkCacheService;
    private DefaultRedisScript<Long> decrScript;

    public ExpirationService(StringRedisTemplate redisTemplate, LinkCacheService linkCacheService) {
        this.redisTemplate = redisTemplate;
        this.linkCacheService = linkCacheService;
    }

    @PostConstruct
    public void init() {
        this.decrScript = new DefaultRedisScript<>();
        this.decrScript.setLocation(new ClassPathResource("scripts/decr_max_clicks.lua"));
        this.decrScript.setResultType(Long.class);
    }

    /**
     * Initializes the atomic counter in Redis when a capped link is created.
     */
    public void initializeCounter(String shortCode, long maxClicks) {
        String key = COUNTER_PREFIX + shortCode;
        redisTemplate.opsForValue().set(key, String.valueOf(maxClicks));
    }

    /**
     * Checks both time-based and usage-based expiration.
     * Returns true if link is EXPIRED or REVOKED, false if ACTIVE and allowed.
     */
    public boolean isExpiredOrCapped(CachedLinkDto link) {
        // 1. Check Link Status
        if (link.status() != LinkStatus.ACTIVE) {
            return true;
        }

        // 2. Tier 1: Lazy Time-based Expiration Check
        if (link.expiresAt() != null && Instant.now().isAfter(link.expiresAt())) {
            linkCacheService.evict(link.shortCode());
            return true;
        }

        // 3. Strict maxClicks Enforcement via Atomic Lua Script
        if (link.hasMaxClicks() && link.maxClicks() != null) {
            String key = COUNTER_PREFIX + link.shortCode();
            Long result = redisTemplate.execute(decrScript, Collections.singletonList(key));
            if (result == null || result == 0) {
                // Limit exceeded
                linkCacheService.evict(link.shortCode());
                return true;
            }
        }

        return false;
    }
}
