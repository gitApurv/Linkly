package com.linkly.service.alias;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CustomAliasValidatorTest {

    private CustomAliasValidator validator;

    @BeforeEach
    void setUp() {
        validator = new CustomAliasValidator();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "summer-sale",
            "promo_2026",
            "beta",
            "launch-v1",
            "summer-26",
            "super-cool-brand-launch"
    })
    @DisplayName("Should accept valid custom aliases")
    void shouldAcceptValidAliases(String alias) {
        assertThat(validator.isValid(alias)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "api",
            "admin",
            "health",
            "metrics",
            "actuator",
            "dashboard",
            "robots.txt"
    })
    @DisplayName("Should reject reserved system keywords")
    void shouldRejectReservedKeywords(String keyword) {
        assertThat(validator.isValid(keyword)).isFalse();
    }

    @Test
    @DisplayName("Should reject 7-character pure Base62 string reserved for auto-slugs")
    void shouldRejectPureBase62SevenCharSlugs() {
        // Exactly 7 alphanumeric characters
        assertThat(validator.isValid("k9xL2aP")).isFalse();
        assertThat(validator.isValid("0000001")).isFalse();
        assertThat(validator.isValid("abc1234")).isFalse();
    }

    @Test
    @DisplayName("Should accept 7-character alias if it contains delimiter '-' or '_'")
    void shouldAcceptSevenCharAliasWithDelimiter() {
        assertThat(validator.isValid("sale-26")).isTrue();
        assertThat(validator.isValid("link_v1")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ab",           // too short (< 3)
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", // too long (33 chars > 32)
            "invalid!slug", // special char
            "space in slug",// whitespace
            ""              // empty
    })
    @DisplayName("Should reject invalid lengths or characters")
    void shouldRejectInvalidLengthsOrCharacters(String alias) {
        assertThat(validator.isValid(alias)).isFalse();
    }
}
