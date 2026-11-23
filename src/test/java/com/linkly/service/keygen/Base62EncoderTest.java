package com.linkly.service.keygen;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Base62EncoderTest {

    @Test
    @DisplayName("Should encode positive IDs to exactly 7-character Base62 strings")
    void shouldEncodeToSevenCharacters() {
        String code1 = Base62Encoder.encode(1L);
        String code1000 = Base62Encoder.encode(1000L);
        String code1000000 = Base62Encoder.encode(1_000_000L);

        assertThat(code1).hasSize(7);
        assertThat(code1000).hasSize(7);
        assertThat(code1000000).hasSize(7);
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException for non-positive IDs")
    void shouldRejectNonPositiveIds() {
        assertThatThrownBy(() -> Base62Encoder.encode(0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Base62Encoder.encode(-5L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Should produce unique Base62 codes without collisions across consecutive numbers")
    void shouldProduceUniqueCodes() {
        Set<String> generatedCodes = new HashSet<>();
        int count = 10_000;
        for (long i = 1; i <= count; i++) {
            String code = Base62Encoder.encode(i);
            assertThat(generatedCodes.add(code))
                    .as("Collision detected for ID %d -> code %s", i, code)
                    .isTrue();
        }
        assertThat(generatedCodes).hasSize(count);
    }

    @Test
    @DisplayName("Consecutive IDs should produce scattered, non-sequential codes due to Feistel permutation")
    void shouldScatterSequentialIds() {
        String code1 = Base62Encoder.encode(100_000L);
        String code2 = Base62Encoder.encode(100_001L);

        // Codes should not simply be incremented
        assertThat(code1).isNotEqualTo(code2);
        // Prefix should differ significantly
        assertThat(code1.substring(0, 3)).isNotEqualTo(code2.substring(0, 3));
    }
}
