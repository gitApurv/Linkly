package com.linkly.controller;

import com.linkly.domain.LinkStatus;
import com.linkly.dto.CachedLinkDto;
import com.linkly.security.RateLimiterService;
import com.linkly.service.cache.LinkCacheService;
import com.linkly.service.expiration.ExpirationService;
import com.linkly.service.kafka.ClickEventProducer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(RedirectController.class)
class RedirectControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LinkCacheService linkCacheService;
    @MockitoBean
    private ExpirationService expirationService;
    @MockitoBean
    private ClickEventProducer clickEventProducer;
    @MockitoBean
    private RateLimiterService rateLimiterService;

    @BeforeEach
    void setUp() {
        when(rateLimiterService.allowRequest(anyString(), anyString(), anyInt(), anyInt())).thenReturn(true);
    }

    @Test
    @DisplayName("Should return 307 Temporary Redirect with non-cacheable headers for active link")
    void shouldReturn307Redirect() throws Exception {
        String shortCode = "k9xL2aP";
        String originalUrl = "https://example.com/target";
        CachedLinkDto link = new CachedLinkDto(UUID.randomUUID(), shortCode, originalUrl, LinkStatus.ACTIVE, null, null, false);

        when(linkCacheService.getLink(shortCode)).thenReturn(Optional.of(link));
        when(expirationService.isExpiredOrCapped(link)).thenReturn(false);

        mockMvc.perform(get("/" + shortCode)
                        .header("User-Agent", "Mozilla/5.0")
                        .header("Referer", "https://twitter.com/"))
                .andExpect(status().isTemporaryRedirect())
                .andExpect(header().string(HttpHeaders.LOCATION, originalUrl))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, max-age=0, no-cache, no-store, must-revalidate"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(header().string(HttpHeaders.EXPIRES, "0"));

        verify(clickEventProducer).publishClickEvent(any());
    }

    @Test
    @DisplayName("Should return 404 Not Found when short code does not exist")
    void shouldReturn404ForMissingLink() throws Exception {
        String shortCode = "unknown";
        when(linkCacheService.getLink(shortCode)).thenReturn(Optional.empty());

        mockMvc.perform(get("/" + shortCode))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Short link not found: " + shortCode));

        verify(rateLimiterService).recordNotFound(anyString(), anyInt(), anyInt(), anyInt());
        verifyNoInteractions(clickEventProducer);
    }

    @Test
    @DisplayName("Should return 410 Gone when link is expired or click limit reached")
    void shouldReturn410ForExpiredLink() throws Exception {
        String shortCode = "expired-link";
        CachedLinkDto link = new CachedLinkDto(UUID.randomUUID(), shortCode, "https://example.com", LinkStatus.EXPIRED, null, null, false);

        when(linkCacheService.getLink(shortCode)).thenReturn(Optional.of(link));
        when(expirationService.isExpiredOrCapped(link)).thenReturn(true);

        mockMvc.perform(get("/" + shortCode))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.detail").value("Short link is expired or has reached its click limit"));

        verifyNoInteractions(clickEventProducer);
    }

    @Test
    @DisplayName("Should return 429 Too Many Requests when rate limit is exceeded")
    void shouldReturn429WhenRateLimited() throws Exception {
        String shortCode = "fast-click";
        when(rateLimiterService.allowRequest(eq("redirect"), anyString(), anyInt(), anyInt())).thenReturn(false);

        mockMvc.perform(get("/" + shortCode))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Rate limit exceeded")));

        verifyNoInteractions(linkCacheService);
    }
}
