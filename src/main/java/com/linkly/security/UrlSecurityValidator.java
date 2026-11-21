package com.linkly.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Set;

@Component
public class UrlSecurityValidator {

    private static final Logger log = LoggerFactory.getLogger(UrlSecurityValidator.class);

    private static final Set<String> BLOCKED_HOSTS = Set.of(
            "localhost",
            "metadata.google.internal",
            "169.254.169.254",
            "bit.ly",
            "tinyurl.com",
            "t.co",
            "goo.gl",
            "ow.ly"
    );

    private final String linklyDomain;

    public UrlSecurityValidator(@Value("${linkly.domain:https://link.ly}") String linklyDomain) {
        this.linklyDomain = linklyDomain;
    }

    public boolean isSafe(String urlString) {
        if (urlString == null || urlString.isBlank()) {
            return false;
        }

        try {
            URI uri = URI.create(urlString.trim());
            String scheme = uri.getScheme();

            // Only http and https permitted
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                return false;
            }

            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return false;
            }

            String lowerHost = host.toLowerCase();

            // Reject internal and known recursive loop domains
            if (BLOCKED_HOSTS.contains(lowerHost) || lowerHost.endsWith(".internal") || lowerHost.endsWith(".local") || lowerHost.endsWith(".lan")) {
                return false;
            }

            // Reject self-redirection (Linkly's own domain)
            URI linklyUri = URI.create(linklyDomain);
            if (lowerHost.equalsIgnoreCase(linklyUri.getHost())) {
                return false;
            }

            // Resolve DNS and inspect target IP addresses for private CIDR blocks
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress addr : addresses) {
                if (isPrivateOrRestrictedIp(addr)) {
                    log.warn("Blocked SSRF attempt targeting private IP: {} for host: {}", addr.getHostAddress(), host);
                    return false;
                }
            }

            return true;
        } catch (UnknownHostException e) {
            log.warn("DNS resolution failed for host: {}", urlString);
            return false;
        } catch (Exception e) {
            log.warn("Invalid URL syntax: {}", urlString);
            return false;
        }
    }

    private boolean isPrivateOrRestrictedIp(InetAddress address) {
        return address.isLoopbackAddress()
                || address.isAnyLocalAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || "169.254.169.254".equals(address.getHostAddress());
    }
}
