package com.linkly.dto;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

public record LinkClickEvent(
        UUID clickId,
        UUID linkId,
        String shortCode,
        Instant timestamp,
        String ipHash,
        String userAgent,
        String referer,
        String country,
        String city,
        String deviceType,
        String browser,
        String os,
        String utmSource,
        String utmMedium,
        String utmCampaign
) implements Serializable {
}
