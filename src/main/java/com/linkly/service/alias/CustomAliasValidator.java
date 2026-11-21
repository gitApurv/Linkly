package com.linkly.service.alias;

import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Pattern;

@Component
public class CustomAliasValidator {

    private static final Pattern VALID_ALIAS_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{3,32}$");
    private static final Pattern AUTO_GENERATED_PATTERN = Pattern.compile("^[a-zA-Z0-9]{7}$");

    private static final Set<String> RESERVED_SLUGS = Set.of(
            "api",
            "admin",
            "login",
            "register",
            "health",
            "metrics",
            "actuator",
            "swagger-ui",
            "v3",
            "robots.txt",
            "favicon.ico",
            "dashboard",
            "auth",
            "docs",
            "analytics"
    );

    public boolean isValid(String alias) {
        if (alias == null || alias.isBlank()) {
            return false;
        }

        String lower = alias.trim().toLowerCase();

        // 1. Check reserved slugs
        if (RESERVED_SLUGS.contains(lower)) {
            return false;
        }

        // 2. Validate overall regex and length (3 - 32 chars)
        if (!VALID_ALIAS_PATTERN.matcher(alias).matches()) {
            return false;
        }

        // 3. Namespace Isolation: A 7-character alias cannot be pure Base62 (reserved for auto-slugs)
        if (alias.length() == 7 && AUTO_GENERATED_PATTERN.matcher(alias).matches()) {
            return false;
        }

        return true;
    }
}
