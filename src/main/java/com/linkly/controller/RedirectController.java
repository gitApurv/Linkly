package com.linkly.controller;

import com.linkly.dto.CachedLinkDto;
import com.linkly.dto.LinkClickEvent;
import com.linkly.security.RateLimiterService;
import com.linkly.service.cache.LinkCacheService;
import com.linkly.service.expiration.ExpirationService;
import com.linkly.service.kafka.ClickEventProducer;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@RestController
public class RedirectController {

    private final LinkCacheService linkCacheService;
    private final ExpirationService expirationService;
    private final ClickEventProducer clickEventProducer;
    private final RateLimiterService rateLimiterService;

    private final int redirectRateLimit;
    private final int redirectWindowSeconds;
    private final int penaltyThreshold;
    private final int penaltyWindowSeconds;
    private final int penaltyBanSeconds;

    public RedirectController(LinkCacheService linkCacheService,
                              ExpirationService expirationService,
                              ClickEventProducer clickEventProducer,
                              RateLimiterService rateLimiterService,
                              @Value("${linkly.rate-limit.redirect.limit:1000}") int redirectRateLimit,
                              @Value("${linkly.rate-limit.redirect.window-seconds:60}") int redirectWindowSeconds,
                              @Value("${linkly.rate-limit.penalty-404.threshold:30}") int penaltyThreshold,
                              @Value("${linkly.rate-limit.penalty-404.window-seconds:60}") int penaltyWindowSeconds,
                              @Value("${linkly.rate-limit.penalty-404.ban-seconds:900}") int penaltyBanSeconds) {
        this.linkCacheService = linkCacheService;
        this.expirationService = expirationService;
        this.clickEventProducer = clickEventProducer;
        this.rateLimiterService = rateLimiterService;
        this.redirectRateLimit = redirectRateLimit;
        this.redirectWindowSeconds = redirectWindowSeconds;
        this.penaltyThreshold = penaltyThreshold;
        this.penaltyWindowSeconds = penaltyWindowSeconds;
        this.penaltyBanSeconds = penaltyBanSeconds;
    }

    @GetMapping("/{shortCode}")
    public ResponseEntity<?> redirect(@PathVariable("shortCode") String shortCode, HttpServletRequest request) {
        String clientIp = extractClientIp(request);

        // 1. Rate Limiting Check
        if (!rateLimiterService.allowRequest("redirect", clientIp, redirectRateLimit, redirectWindowSeconds)) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded for IP: " + clientIp);
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(problem);
        }

        // 2. Lookup Link Metadata from Multi-Tier Cache
        Optional<CachedLinkDto> linkOpt = linkCacheService.getLink(shortCode);
        if (linkOpt.isEmpty()) {
            rateLimiterService.recordNotFound(clientIp, penaltyThreshold, penaltyWindowSeconds, penaltyBanSeconds);
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.NOT_FOUND, "Short link not found: " + shortCode);
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
        }

        CachedLinkDto link = linkOpt.get();

        // 3. Two-Tier Expiration & maxClicks Enforcement
        if (expirationService.isExpiredOrCapped(link)) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.GONE, "Short link is expired or has reached its click limit");
            return ResponseEntity.status(HttpStatus.GONE).body(problem);
        }

        // 4. Asynchronously Fire Telemetry Event to Kafka (<1 ms)
        dispatchClickEvent(link, request, clientIp);

        // 5. Send HTTP 307 Temporary Redirect with Non-Cacheable Headers
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.LOCATION, link.originalUrl());
        headers.set(HttpHeaders.CACHE_CONTROL, "private, max-age=0, no-cache, no-store, must-revalidate");
        headers.set(HttpHeaders.PRAGMA, "no-cache");
        headers.set(HttpHeaders.EXPIRES, "0");

        return new ResponseEntity<>(headers, HttpStatus.TEMPORARY_REDIRECT);
    }

    private void dispatchClickEvent(CachedLinkDto link, HttpServletRequest request, String clientIp) {
        String userAgent = Optional.ofNullable(request.getHeader(HttpHeaders.USER_AGENT)).orElse("Unknown");
        String referer = Optional.ofNullable(request.getHeader(HttpHeaders.REFERER)).orElse("Direct");
        String ipHash = hashIp(clientIp);

        // Parse basic device type from User-Agent
        String lowerUa = userAgent.toLowerCase();
        String deviceType = "DESKTOP";
        if (lowerUa.contains("mobile") || lowerUa.contains("android") || lowerUa.contains("iphone")) {
            deviceType = "MOBILE";
        } else if (lowerUa.contains("ipad") || lowerUa.contains("tablet")) {
            deviceType = "TABLET";
        }

        LinkClickEvent event = new LinkClickEvent(
                UUID.randomUUID(),
                link.id(),
                link.shortCode(),
                Instant.now(),
                ipHash,
                userAgent,
                referer,
                "US", // Default or resolved GeoIP
                "Unknown",
                deviceType,
                "Browser",
                "OS",
                request.getParameter("utm_source"),
                request.getParameter("utm_medium"),
                request.getParameter("utm_campaign")
        );

        clickEventProducer.publishClickEvent(event);
    }

    private String extractClientIp(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            return xForwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private String hashIp(String ip) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest((ip + "_linkly_salt").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            return "anonymous";
        }
    }
}
