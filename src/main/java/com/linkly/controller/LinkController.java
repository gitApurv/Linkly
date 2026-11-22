package com.linkly.controller;

import com.linkly.dto.CreateLinkRequestDto;
import com.linkly.dto.CreateLinkResponseDto;
import com.linkly.security.RateLimiterService;
import com.linkly.service.LinkService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/links")
public class LinkController {

    private final LinkService linkService;
    private final RateLimiterService rateLimiterService;
    private final int creationRateLimit;
    private final int creationWindowSeconds;

    public LinkController(LinkService linkService,
                          RateLimiterService rateLimiterService,
                          @Value("${linkly.rate-limit.link-creation.limit:20}") int creationRateLimit,
                          @Value("${linkly.rate-limit.link-creation.window-seconds:60}") int creationWindowSeconds) {
        this.linkService = linkService;
        this.rateLimiterService = rateLimiterService;
        this.creationRateLimit = creationRateLimit;
        this.creationWindowSeconds = creationWindowSeconds;
    }

    @PostMapping
    public ResponseEntity<?> createLink(@Valid @RequestBody CreateLinkRequestDto request, HttpServletRequest httpRequest) {
        String clientIp = extractClientIp(httpRequest);

        // 1. IP Sliding-Window Rate Limiting Check
        if (!rateLimiterService.allowRequest("creation", clientIp, creationRateLimit, creationWindowSeconds)) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.TOO_MANY_REQUESTS, "Link creation rate limit exceeded (max " + creationRateLimit + " per minute)");
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(problem);
        }

        try {
            CreateLinkResponseDto response = linkService.createShortLink(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (IllegalArgumentException e) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(problem);
        } catch (IllegalStateException e) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
        }
    }

    private String extractClientIp(HttpServletRequest request) {
        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor != null && !xForwardedFor.isBlank()) {
            return xForwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
