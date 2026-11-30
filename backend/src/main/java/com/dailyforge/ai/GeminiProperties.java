package com.dailyforge.ai;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Google Gemini. A blank key switches the AI features off: screens then hide them instead
 * of failing. See docs/meal-photos.md for getting a free key.
 *
 * <p>Two lists of models, each tried in order (owner decision): reading a meal (photo or
 * words) goes to the Flash models first, the better readers with a small free allowance
 * each, and only then to the Lite models; every other AI feature uses the Lite models,
 * which have far more free room. Each model has its own free allowance, so a list adds
 * them up. Both can be changed on the server as comma-separated model codes
 * (GEMINI_MEAL_MODELS, GEMINI_MODELS) without a code change.
 */
@ConfigurationProperties(prefix = "dailyforge.gemini")
public record GeminiProperties(String apiKey, List<String> models, List<String> mealModels) {

    public static final List<String> DEFAULT_MODELS = List.of("gemini-3.5-flash-lite", "gemini-3.1-flash-lite");

    public static final List<String> DEFAULT_MEAL_MODELS = List.of(
            "gemini-3.8-flash",
            "gemini-3.6-flash",
            "gemini-3-flash",
            "gemini-3.5-flash-lite",
            "gemini-3.1-flash-lite");

    public GeminiProperties {
        apiKey = apiKey == null ? "" : apiKey.trim();
        models = clean(models, DEFAULT_MODELS);
        mealModels = clean(mealModels, DEFAULT_MEAL_MODELS);
    }

    public boolean enabled() {
        return !apiKey.isEmpty();
    }

    /** Trimmed, blanks and repeats dropped; the defaults when nothing is left. */
    private static List<String> clean(List<String> codes, List<String> defaults) {
        if (codes == null) {
            return defaults;
        }
        List<String> kept = codes.stream()
                .filter(c -> c != null && !c.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        return kept.isEmpty() ? defaults : kept;
    }
}
