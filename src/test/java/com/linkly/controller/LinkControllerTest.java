package com.linkly.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.linkly.dto.CreateLinkRequestDto;
import com.linkly.dto.CreateLinkResponseDto;
import com.linkly.security.RateLimiterService;
import com.linkly.service.LinkService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(LinkController.class)
class LinkControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private LinkService linkService;

    @MockitoBean
    private RateLimiterService rateLimiterService;

    @BeforeEach
    void setUp() {
        when(rateLimiterService.allowRequest(anyString(), anyString(), anyInt(), anyInt())).thenReturn(true);
    }

    @Test
    @DisplayName("POST /api/v1/links should return 201 Created with shortUrl")
    void shouldCreateShortLink() throws Exception {
        CreateLinkRequestDto request = new CreateLinkRequestDto("https://example.com/test", null, null, null);
        CreateLinkResponseDto response = new CreateLinkResponseDto(
                "k9xL2aP", "https://link.ly/k9xL2aP", "https://example.com/test", null, null, Instant.now()
        );

        when(linkService.createShortLink(any())).thenReturn(response);

        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").value("k9xL2aP"))
                .andExpect(jsonPath("$.shortUrl").value("https://link.ly/k9xL2aP"))
                .andExpect(jsonPath("$.originalUrl").value("https://example.com/test"));
    }

    @Test
    @DisplayName("POST /api/v1/links should return 409 Conflict when alias is taken")
    void shouldReturn409WhenAliasConflict() throws Exception {
        CreateLinkRequestDto request = new CreateLinkRequestDto("https://example.com", "summer-sale", null, null);

        when(linkService.createShortLink(any())).thenThrow(new IllegalStateException("Custom alias already in use"));

        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Custom alias already in use"));
    }

    @Test
    @DisplayName("POST /api/v1/links should return 400 Bad Request when validation fails")
    void shouldReturn400WhenUrlInvalid() throws Exception {
        CreateLinkRequestDto request = new CreateLinkRequestDto("http://localhost:8080/admin", null, null, null);

        when(linkService.createShortLink(any())).thenThrow(new IllegalArgumentException("Destination URL failed security validation"));

        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("security validation")));
    }

    @Test
    @DisplayName("POST /api/v1/links should return 429 Too Many Requests when rate limited")
    void shouldReturn429WhenRateLimited() throws Exception {
        CreateLinkRequestDto request = new CreateLinkRequestDto("https://example.com", null, null, null);

        when(rateLimiterService.allowRequest(eq("creation"), anyString(), anyInt(), anyInt())).thenReturn(false);

        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("rate limit exceeded")));
    }
}
