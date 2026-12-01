package com.dailyforge.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** A server still set up with the older GEMINI_MODEL / GEMINI_FALLBACK_MODEL keeps using them. */
@SpringBootTest(properties = {"GEMINI_MODEL=legacy-main", "GEMINI_FALLBACK_MODEL=legacy-backup"})
@ActiveProfiles("test")
class GeminiLegacySettingsTest {

    @Autowired private GeminiProperties props;

    @Test
    void theOlderSettingsStillChooseTheModels() {
        assertThat(props.models()).containsExactly("legacy-main", "legacy-backup");
        assertThat(props.mealModels()).isEqualTo(GeminiProperties.DEFAULT_MEAL_MODELS);
    }
}
