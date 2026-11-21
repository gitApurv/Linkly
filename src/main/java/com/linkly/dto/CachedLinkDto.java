package com.linkly.dto;

import com.linkly.domain.LinkStatus;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

public record CachedLinkDto(
        UUID id,
        String shortCode,
        String originalUrl,
        LinkStatus status,
        Long maxClicks,
        Instant expiresAt,
        boolean hasMaxClicks
) implements Serializable {

    public static final CachedLinkDto NULL_MARKER = new CachedLinkDto(
            null,
            null,
            null,
            null,
            null,
            null,
            false
    );

    public boolean isNullMarker() {
        return this.originalUrl == null;
    }
}
