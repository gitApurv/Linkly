package com.linkly.controller;

import com.linkly.dto.AnalyticsResponseDto;
import com.linkly.security.RateLimiterService;
import com.linkly.service.analytics.AnalyticsService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@RestController
@RequestMapping("/api/v1/links")
public class AnalyticsController {

    private final AnalyticsService analyticsService;
    private final RateLimiterService rateLimiterService;
    private final int analyticsRateLimit;
    private final int analyticsWindowSeconds;

    public AnalyticsController(AnalyticsService analyticsService,
                               RateLimiterService rateLimiterService,
                               @Value("${linkly.rate-limit.analytics.limit:60}") int analyticsRateLimit,
                               @Value("${linkly.rate-limit.analytics.window-seconds:60}") int analyticsWindowSeconds) {
        this.analyticsService = analyticsService;
        this.rateLimiterService = rateLimiterService;
        this.analyticsRateLimit = analyticsRateLimit;
        this.analyticsWindowSeconds = analyticsWindowSeconds;
    }

    @GetMapping("/{shortCode}/analytics")
    public ResponseEntity<?> getAnalytics(
            @PathVariable("shortCode") String shortCode,
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            HttpServletRequest request) {

        String clientIp = extractClientIp(request);

        // Rate Limiting Check
        if (!rateLimiterService.allowRequest("analytics", clientIp, analyticsRateLimit, analyticsWindowSeconds)) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.TOO_MANY_REQUESTS, "Analytics rate limit exceeded for IP: " + clientIp);
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(problem);
        }

        // Default to last 30 days if omitted
        Instant effectiveTo = (to != null) ? to : Instant.now();
        Instant effectiveFrom = (from != null) ? from : effectiveTo.minus(30, ChronoUnit.DAYS);

        AnalyticsResponseDto analytics = analyticsService.getAnalytics(shortCode, effectiveFrom, effectiveTo);
        return ResponseEntity.ok(analytics);
    }

    private String extractClientIp(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            return xForwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
