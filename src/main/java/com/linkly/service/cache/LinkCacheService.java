package com.linkly.service.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.linkly.domain.Link;
import com.linkly.domain.LinkStatus;
import com.linkly.dto.CachedLinkDto;
import com.linkly.repository.LinkRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

@Service
public class LinkCacheService {

    private static final Logger log = LoggerFactory.getLogger(LinkCacheService.class);
    private static final String REDIS_URL_PREFIX = "linkly:url:";
    private static final Duration NULL_MARKER_TTL = Duration.ofSeconds(60);
    private static final Duration DEFAULT_TTL = Duration.ofDays(7);

    private final LinkRepository linkRepository;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    // L1 In-Memory Caffeine Cache (JVM local heap)
    private final Cache<String, CachedLinkDto> l1Cache = Caffeine.newBuilder()
            .maximumSize(20_000)
            .expireAfterWrite(60, TimeUnit.SECONDS)
            .build();

    public LinkCacheService(LinkRepository linkRepository,
                            StringRedisTemplate redisTemplate,
                            ObjectMapper objectMapper) {
        this.linkRepository = linkRepository;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * Resolves link metadata using the L1 -> L2 -> DB cache hierarchy.
     */
    public Optional<CachedLinkDto> getLink(String shortCode) {
        // 1. Check L1 Cache
        CachedLinkDto l1Hit = l1Cache.getIfPresent(shortCode);
        if (l1Hit != null) {
            if (l1Hit.isNullMarker()) {
                return Optional.empty();
            }
            return Optional.of(l1Hit);
        }

        // 2. Check L2 Redis Cache
        String redisKey = REDIS_URL_PREFIX + shortCode;
        try {
            String redisJson = redisTemplate.opsForValue().get(redisKey);
            if (redisJson != null) {
                CachedLinkDto l2Hit = objectMapper.readValue(redisJson, CachedLinkDto.class);
                if (l2Hit.isNullMarker()) {
                    l1Cache.put(shortCode, CachedLinkDto.NULL_MARKER);
                    return Optional.empty();
                }
                // Only warm L1 if link does not have maxClicks
                if (!l2Hit.hasMaxClicks()) {
                    l1Cache.put(shortCode, l2Hit);
                }
                return Optional.of(l2Hit);
            }
        } catch (Exception e) {
            log.error("Redis lookup failed for slug: {}", shortCode, e);
        }

        // 3. Fallback to PostgreSQL
        Optional<Link> linkOpt = linkRepository.findByShortCode(shortCode);
        if (linkOpt.isEmpty()) {
            cacheNullMarker(shortCode);
            return Optional.empty();
        }

        Link link = linkOpt.get();
        boolean hasMaxClicks = link.getMaxClicks() != null && link.getMaxClicks() > 0;
        CachedLinkDto dto = new CachedLinkDto(
                link.getId(),
                link.getShortCode(),
                link.getOriginalUrl(),
                link.getStatus(),
                link.getMaxClicks(),
                link.getExpiresAt(),
                hasMaxClicks
        );

        // Warm L2 Redis
        warmL2Cache(dto);

        // Warm L1 Caffeine (only if not capped by maxClicks)
        if (!hasMaxClicks && link.getStatus() == LinkStatus.ACTIVE) {
            l1Cache.put(shortCode, dto);
        }

        return Optional.of(dto);
    }

    public void warmL2Cache(CachedLinkDto dto) {
        String redisKey = REDIS_URL_PREFIX + dto.shortCode();
        try {
            String json = objectMapper.writeValueAsString(dto);
            Duration ttl = DEFAULT_TTL;
            if (dto.expiresAt() != null) {
                long secondsUntilExpiry = Duration.between(Instant.now(), dto.expiresAt()).toSeconds();
                if (secondsUntilExpiry > 0) {
                    ttl = Duration.ofSeconds(secondsUntilExpiry);
                }
            }
            redisTemplate.opsForValue().set(redisKey, json, ttl);
        } catch (Exception e) {
            log.error("Failed to serialize and warm L2 cache for slug: {}", dto.shortCode(), e);
        }
    }

    public void cacheNullMarker(String shortCode) {
        l1Cache.put(shortCode, CachedLinkDto.NULL_MARKER);
        try {
            String redisKey = REDIS_URL_PREFIX + shortCode;
            String json = objectMapper.writeValueAsString(CachedLinkDto.NULL_MARKER);
            redisTemplate.opsForValue().set(redisKey, json, NULL_MARKER_TTL);
        } catch (Exception e) {
            log.error("Failed to write NULL_MARKER to Redis for slug: {}", shortCode, e);
        }
    }

    public void evict(String shortCode) {
        l1Cache.invalidate(shortCode);
        try {
            redisTemplate.delete(REDIS_URL_PREFIX + shortCode);
        } catch (Exception e) {
            log.error("Failed to evict Redis cache for slug: {}", shortCode, e);
        }
    }
}
