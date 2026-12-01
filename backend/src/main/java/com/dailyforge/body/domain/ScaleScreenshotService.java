package com.dailyforge.body.domain;

import static com.dailyforge.ai.GeminiClient.object;

import com.dailyforge.ai.GeminiClient;
import com.dailyforge.nutrition.domain.MealPhotoService;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Reads a screenshot of a smart-scale app with Gemini (owner request) into a reading for
 * the user to check before saving. Only the screenshot and a fixed instruction are sent.
 */
@Service
public class ScaleScreenshotService {

    public static final int DAILY_LIMIT_PER_USER = 10;

    static final String PROMPT = """
            This is a screenshot of a smart body-composition scale app. Read the numbers it \
            shows into the fields. Use 0 for any figure that isn't on the screen; never guess \
            or work one out yourself. weightKg is body weight in kg; bodyFatPct body fat %; \
            muscleMassKg muscle mass in kg; muscleRatePct muscle rate %; bodyWaterPct body \
            water or moisture %; boneMassKg bone mass in kg; bmrKcal basal metabolic rate in \
            kcal; proteinPct protein rate %; visceralFat the visceral fat level or index; \
            subcutaneousFatPct subcutaneous fat %; bodyAge body age in years. If a figure is \
            shown in pounds, convert it to kg. If this isn't a scale screen, return all 0.""";

    private final GeminiClient gemini;

    public ScaleScreenshotService(GeminiClient gemini) {
        this.gemini = gemini;
    }

    public ScaleReadingService.Reading read(UUID userId, String photoBase64) {
        gemini.requireEnabled();
        MealPhotoService.Photo photo = MealPhotoService.decodePhoto(photoBase64);
        gemini.countUse(userId, "scale", DAILY_LIMIT_PER_USER, "scale reads");
        return reading(gemini.generate(PROMPT, photo.bytes(), photo.mimeType(), schema()));
    }

    static Map<String, Object> schema() {
        Map<String, Object> fields = new LinkedHashMap<>();
        for (ScaleReadingService.Field f : ScaleReadingService.FIELDS) {
            fields.put(f.name(), Map.of("type", "number"));
        }
        return object(fields);
    }

    /** The answer as a reading: 0, missing or out-of-range figures are left empty. */
    static ScaleReadingService.Reading reading(JsonNode a) {
        return new ScaleReadingService.Reading(
                null,
                dec(a, "weightKg"),
                dec(a, "bodyFatPct"),
                dec(a, "muscleMassKg"),
                dec(a, "muscleRatePct"),
                dec(a, "bodyWaterPct"),
                dec(a, "boneMassKg"),
                whole(a, "bmrKcal"),
                dec(a, "proteinPct"),
                whole(a, "visceralFat"),
                dec(a, "subcutaneousFatPct"),
                whole(a, "bodyAge"));
    }

    private static ScaleReadingService.Field field(String name) {
        return ScaleReadingService.FIELDS.stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
    }

    private static Double value(JsonNode a, String name) {
        double v = a.path(name).asDouble(0);
        ScaleReadingService.Field f = field(name);
        return v <= 0 || v < f.min() || v > f.max() ? null : v;
    }

    private static BigDecimal dec(JsonNode a, String name) {
        Double v = value(a, name);
        return v == null ? null : BigDecimal.valueOf(v).setScale(field(name).scale(), java.math.RoundingMode.HALF_UP);
    }

    private static Integer whole(JsonNode a, String name) {
        Double v = value(a, name);
        return v == null ? null : (int) Math.round(v);
    }
}
