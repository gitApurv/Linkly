package com.linkly.service;

import com.linkly.domain.Link;
import com.linkly.dto.CachedLinkDto;
import com.linkly.dto.CreateLinkRequestDto;
import com.linkly.dto.CreateLinkResponseDto;
import com.linkly.repository.LinkRepository;
import com.linkly.security.SafeBrowsingClient;
import com.linkly.security.UrlSecurityValidator;
import com.linkly.service.alias.AliasReservationService;
import com.linkly.service.cache.LinkCacheService;
import com.linkly.service.expiration.ExpirationService;
import com.linkly.service.keygen.ShortCodeGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
public class LinkService {

    private final UrlSecurityValidator urlSecurityValidator;
    private final SafeBrowsingClient safeBrowsingClient;
    private final ShortCodeGenerator shortCodeGenerator;
    private final AliasReservationService aliasReservationService;
    private final LinkRepository linkRepository;
    private final LinkCacheService linkCacheService;
    private final ExpirationService expirationService;
    private final String domain;

    public LinkService(UrlSecurityValidator urlSecurityValidator,
                       SafeBrowsingClient safeBrowsingClient,
                       ShortCodeGenerator shortCodeGenerator,
                       AliasReservationService aliasReservationService,
                       LinkRepository linkRepository,
                       LinkCacheService linkCacheService,
                       ExpirationService expirationService,
                       @Value("${linkly.domain:https://link.ly}") String domain) {
        this.urlSecurityValidator = urlSecurityValidator;
        this.safeBrowsingClient = safeBrowsingClient;
        this.shortCodeGenerator = shortCodeGenerator;
        this.aliasReservationService = aliasReservationService;
        this.linkRepository = linkRepository;
        this.linkCacheService = linkCacheService;
        this.expirationService = expirationService;
        this.domain = domain.endsWith("/") ? domain.substring(0, domain.length() - 1) : domain;
    }

    @Transactional
    public CreateLinkResponseDto createShortLink(CreateLinkRequestDto request) {
        String originalUrl = request.originalUrl().trim();

        // 1. Anti-SSRF & Format Validation
        if (!urlSecurityValidator.isSafe(originalUrl)) {
            throw new IllegalArgumentException("Destination URL failed security validation (private IP or restricted protocol)");
        }

        // 2. Safe Browsing Malicious URL Check
        if (!safeBrowsingClient.checkUrl(originalUrl)) {
            throw new IllegalArgumentException("Destination URL flagged by threat intelligence as potentially unsafe");
        }

        Link link;

        // 3. Handle Custom Alias vs. Auto-Generated Slug
        if (request.customAlias() != null && !request.customAlias().isBlank()) {
            link = aliasReservationService.reserveCustomAlias(
                    originalUrl,
                    request.customAlias().trim(),
                    request.maxClicks(),
                    request.expiresAt()
            );
        } else {
            String shortCode = shortCodeGenerator.generate();
            String urlHash = hashUrl(originalUrl);
            link = new Link(shortCode, originalUrl, urlHash, false, request.maxClicks(), request.expiresAt());
            link = linkRepository.save(link);

            // Warm L2 Cache
            CachedLinkDto dto = new CachedLinkDto(
                    link.getId(),
                    link.getShortCode(),
                    link.getOriginalUrl(),
                    link.getStatus(),
                    link.getMaxClicks(),
                    link.getExpiresAt(),
                    link.getMaxClicks() != null && link.getMaxClicks() > 0
            );
            linkCacheService.warmL2Cache(dto);
        }

        // 4. Initialize Atomic Counter in Redis if maxClicks is specified
        if (request.maxClicks() != null && request.maxClicks() > 0) {
            expirationService.initializeCounter(link.getShortCode(), request.maxClicks());
        }

        String fullShortUrl = domain + "/" + link.getShortCode();
        return new CreateLinkResponseDto(
                link.getShortCode(),
                fullShortUrl,
                link.getOriginalUrl(),
                link.getExpiresAt(),
                link.getMaxClicks(),
                link.getCreatedAt()
        );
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
