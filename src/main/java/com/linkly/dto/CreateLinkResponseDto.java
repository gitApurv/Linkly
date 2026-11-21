package com.linkly.dto;

import java.time.Instant;

public record CreateLinkResponseDto(
        String shortCode,
        String shortUrl,
        String originalUrl,
        Instant expiresAt,
        Long maxClicks,
        Instant createdAt
) {
}
