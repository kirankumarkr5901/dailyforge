package com.dailyforge.ai;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The backup AI (owner request: free, used when Gemini is blocked, busy or used up): any
 * OpenAI-style chat API. Groq by default; OpenRouter works too by setting AI_BACKUP_URL to
 * https://openrouter.ai/api/v1/chat/completions and its model codes. A blank key leaves it
 * off. Two lists of model codes, tried in order: one for text, one that reads images (meal
 * photos, scale screenshots), changeable on the server when a provider retires a model.
 */
@ConfigurationProperties(prefix = "dailyforge.ai-backup")
public record GroqProperties(String apiKey, String url, List<String> models, List<String> visionModels) {

    public static final String DEFAULT_URL = "https://api.groq.com/openai/v1/chat/completions";

    public static final List<String> DEFAULT_MODELS = List.of("openai/gpt-oss-120b", "llama-3.3-70b-versatile");

    /** Groq retired Llama 4 Scout (owner log: 404); Qwen 3.8 reads images. Qwen 3.6 isn't served to this account. */
    public static final List<String> DEFAULT_VISION_MODELS = List.of("qwen/qwen3.8-27b");

    public GroqProperties {
        apiKey = apiKey == null ? "" : apiKey.trim();
        url = url == null || url.isBlank() ? DEFAULT_URL : url.trim();
        models = clean(models, DEFAULT_MODELS);
        visionModels = clean(visionModels, DEFAULT_VISION_MODELS);
    }

    public boolean enabled() {
        return !apiKey.isEmpty();
    }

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
