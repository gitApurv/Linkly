package com.linkly.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class UrlSecurityValidatorTest {

    private UrlSecurityValidator validator;

    @BeforeEach
    void setUp() {
        validator = new UrlSecurityValidator("https://link.ly");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://www.google.com",
            "https://github.com/torvalds/linux",
            "https://en.wikipedia.org/wiki/URL_shortening",
            "http://example.com/test?param=value"
    })
    @DisplayName("Should accept valid public HTTP/HTTPS URLs")
    void shouldAcceptValidPublicUrls(String url) {
        assertThat(validator.isSafe(url)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://localhost:8080/admin",
            "http://127.0.0.1:5432",
            "http://10.0.0.1/secrets",
            "http://192.168.1.1/router",
            "http://172.16.0.1/",
            "http://169.254.169.254/latest/meta-data/",
            "http://service.internal/api",
            "http://printer.local/"
    })
    @DisplayName("Should reject private IPs, loopbacks, and cloud metadata (SSRF)")
    void shouldRejectPrivateAndSsrfUrls(String url) {
        assertThat(validator.isSafe(url)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://link.ly/loop",
            "http://link.ly/abc",
            "https://bit.ly/recursive",
            "https://tinyurl.com/loop"
    })
    @DisplayName("Should reject self-redirection and known URL shortener loops")
    void shouldRejectRecursiveShorteningLoops(String url) {
        assertThat(validator.isSafe(url)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ftp://files.example.com/data",
            "file:///etc/passwd",
            "javascript:alert(1)",
            "data:text/html;base64,PHNjcmlwdD4=",
            "invalid-url-string",
            ""
    })
    @DisplayName("Should reject non-HTTP/HTTPS schemes and invalid syntax")
    void shouldRejectInvalidSchemes(String url) {
        assertThat(validator.isSafe(url)).isFalse();
    }
}
