package com.linkly.dto;

import java.util.Map;

public record AnalyticsResponseDto(
        String shortCode,
        long totalClicks,
        long uniqueVisitors,
        Map<String, Long> countries,
        Map<String, Long> devices,
        Map<String, Long> topReferrers
) {
}
