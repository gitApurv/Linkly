package com.linkly.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CreateLinkRequestDto(
        @NotBlank(message = "Original URL is required")
        @Size(max = 2048, message = "Original URL cannot exceed 2048 characters")
        String originalUrl,

        @Size(max = 32, message = "Custom alias cannot exceed 32 characters")
        String customAlias,

        Instant expiresAt,

        Long maxClicks
) {
}
