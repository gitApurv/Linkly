package com.linkly.service.alias;

import com.linkly.domain.Link;
import com.linkly.dto.CachedLinkDto;
import com.linkly.repository.LinkRepository;
import com.linkly.service.cache.LinkCacheService;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

@Service
public class AliasReservationService {

    private static final String LOCK_PREFIX = "linkly:lock:alias:";

    private final CustomAliasValidator customAliasValidator;
    private final BloomFilterService bloomFilterService;
    private final LinkRepository linkRepository;
    private final LinkCacheService linkCacheService;
    private final RedissonClient redissonClient;

    public AliasReservationService(CustomAliasValidator customAliasValidator,
                                   BloomFilterService bloomFilterService,
                                   LinkRepository linkRepository,
                                   LinkCacheService linkCacheService,
                                   RedissonClient redissonClient) {
        this.customAliasValidator = customAliasValidator;
        this.bloomFilterService = bloomFilterService;
        this.linkRepository = linkRepository;
        this.linkCacheService = linkCacheService;
        this.redissonClient = redissonClient;
    }

    @Transactional
    public Link reserveCustomAlias(String originalUrl, String customAlias, Long maxClicks, Instant expiresAt) {
        if (!customAliasValidator.isValid(customAlias)) {
            throw new IllegalArgumentException("Invalid custom alias format or reserved slug: " + customAlias);
        }

        // 1. Fast Negative Check via Bloom Filter
        if (bloomFilterService.mightContain(customAlias)) {
            // Might exist: check database
            if (linkRepository.existsByShortCode(customAlias)) {
                throw new IllegalStateException("Custom alias already in use: " + customAlias);
            }
        }

        // 2. Acquire Distributed Redis Lock
        RLock lock = redissonClient.getLock(LOCK_PREFIX + customAlias);
        try {
            boolean acquired = lock.tryLock(3, 5, TimeUnit.SECONDS);
            if (!acquired) {
                throw new IllegalStateException("Concurrent reservation in progress for alias: " + customAlias);
            }

            // Double check in DB inside lock
            if (linkRepository.existsByShortCode(customAlias)) {
                throw new IllegalStateException("Custom alias already in use: " + customAlias);
            }

            // 3. Persist to PostgreSQL
            String urlHash = hashUrl(originalUrl);
            Link link = new Link(customAlias, originalUrl, urlHash, true, maxClicks, expiresAt);
            Link savedLink = linkRepository.save(link);

            // 4. Update Bloom Filter & Warm Cache
            bloomFilterService.add(customAlias);

            CachedLinkDto dto = new CachedLinkDto(
                    savedLink.getId(),
                    savedLink.getShortCode(),
                    savedLink.getOriginalUrl(),
                    savedLink.getStatus(),
                    savedLink.getMaxClicks(),
                    savedLink.getExpiresAt(),
                    maxClicks != null && maxClicks > 0
            );
            linkCacheService.warmL2Cache(dto);

            return savedLink;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Reservation interrupted for alias: " + customAlias, e);
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private String hashUrl(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(url.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            return String.valueOf(url.hashCode());
        }
    }
}
