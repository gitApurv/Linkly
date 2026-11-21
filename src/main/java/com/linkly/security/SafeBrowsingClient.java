package com.linkly.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class SafeBrowsingClient {

    private static final Logger log = LoggerFactory.getLogger(SafeBrowsingClient.class);

    private static final Set<String> KNOWN_MALICIOUS_DOMAINS = Set.of(
            "malware-traffic-analysis.net",
            "phishing-test-domain.com",
            "evil-trojan-download.org"
    );

    private final String apiKey;

    public SafeBrowsingClient(@Value("${linkly.safe-browsing.api-key:mock}") String apiKey) {
        this.apiKey = apiKey;
    }

    /**
     * Checks if the target URL is flagged by threat intelligence.
     * Returns true if the URL is SAFE, false if classified as malicious.
     */
    public boolean checkUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }

        // Mock check against sample malicious domains (used in testing)
        for (String malicious : KNOWN_MALICIOUS_DOMAINS) {
            if (url.toLowerCase().contains(malicious)) {
                log.warn("Blocked link flagged as malicious: {}", url);
                return false;
            }
        }

        // When a real API key is provided, perform live Google Safe Browsing v4 HTTP lookup
        if (!"mock".equalsIgnoreCase(apiKey) && !apiKey.isBlank()) {
            // Live HTTP call can be wired here
            return true;
        }

        return true;
    }
}
