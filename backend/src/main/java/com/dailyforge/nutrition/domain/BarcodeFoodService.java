package com.dailyforge.nutrition.domain;

import static com.dailyforge.ai.GeminiClient.object;
import static com.dailyforge.ai.GeminiClient.string;

import com.dailyforge.ai.GeminiClient;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.nutrition.domain.BarcodeLookupService.Product;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Packs Open Food Facts doesn't know, or knows without nutrition (owner request,
 * 2026-12-14; many Indian packs). The user photographs the nutrition table, checks
 * what the AI read, and the values are kept against the barcode for them, so the
 * next scan fills in at once.
 */
@Service
public class BarcodeFoodService {

    private final JdbcTemplate jdbc;
    private final GeminiClient gemini;

    public BarcodeFoodService(JdbcTemplate jdbc, GeminiClient gemini) {
        this.jdbc = jdbc;
        this.gemini = gemini;
    }

    /** The barcode's digits, or a 400 when it isn't one. */
    public static String code(String raw) {
        String code = raw == null ? "" : raw.replaceAll("\\D", "");
        if (code.length() < 8 || code.length() > 14) {
            throw ApiException.outOfRange("code", "A barcode has 8 to 14 digits.");
        }
        return code;
    }

    /** What this user saved for the barcode, or null. */
    @Transactional(readOnly = true)
    public Product find(UUID userId, String rawCode) {
        String code = code(rawCode);
        List<Product> rows = jdbc.query(
                "SELECT code, name, protein_g, kcal, fat_g, carbs_g, fiber_g, sugar_g, serving_g, pack_g"
                        + " FROM barcode_food WHERE user_id = ? AND code = ?",
                (rs, i) -> new Product(
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getDouble("protein_g"),
                        rs.getDouble("kcal"),
                        rs.getDouble("fat_g"),
                        rs.getDouble("carbs_g"),
                        rs.getDouble("fiber_g"),
                        rs.getDouble("sugar_g"),
                        // NUMERIC columns: PostgreSQL won't hand them over as Double.
                        grams(rs.getBigDecimal("serving_g")),
                        grams(rs.getBigDecimal("pack_g"))),
                userId, code);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Keeps the checked per-100 g values against the barcode; a second save replaces the first. */
    @Transactional
    public Product save(UUID userId, String rawCode, Product values) {
        String code = code(rawCode);
        String name = values.name() == null ? "" : values.name().strip();
        if (name.isEmpty()) {
            throw ApiException.outOfRange("name", "Give the food a name.");
        }
        if (name.length() > 60) {
            name = name.substring(0, 60).strip();
        }
        Product p = new Product(code, name,
                per100("proteinG", values.proteinG(), 100),
                per100("kcal", values.kcal(), 950),
                per100("fatG", values.fatG(), 100),
                per100("carbsG", values.carbsG(), 100),
                per100("fiberG", values.fiberG(), 100),
                per100("sugarG", values.sugarG(), 100),
                grams(values.servingG()),
                grams(values.packG()));
        if (p.proteinG() + p.fatG() + p.carbsG() > 100.5) {
            throw ApiException.outOfRange("values", "Protein, fat and carbs add up to more than 100 g per 100 g. Check the label.");
        }
        Timestamp now = Timestamp.from(Instant.now());
        // Checked first, never insert-and-catch: a failed insert aborts the whole
        // PostgreSQL transaction.
        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM barcode_food WHERE user_id = ? AND code = ?", Integer.class, userId, code);
        if (existing != null && existing > 0) {
            jdbc.update("UPDATE barcode_food SET name = ?, protein_g = ?, kcal = ?, fat_g = ?, carbs_g = ?,"
                            + " fiber_g = ?, sugar_g = ?, serving_g = ?, pack_g = ?, updated_at = ?"
                            + " WHERE user_id = ? AND code = ?",
                    p.name(), p.proteinG(), p.kcal(), p.fatG(), p.carbsG(), p.fiberG(), p.sugarG(),
                    p.servingG(), p.packG(), now, userId, code);
        } else {
            jdbc.update("INSERT INTO barcode_food (user_id, code, name, protein_g, kcal, fat_g, carbs_g, fiber_g,"
                            + " sugar_g, serving_g, pack_g, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    userId, code, p.name(), p.proteinG(), p.kcal(), p.fatG(), p.carbsG(), p.fiberG(), p.sugarG(),
                    p.servingG(), p.packG(), now);
        }
        return p;
    }

    /**
     * The AI's reading of a nutrition table, per 100 g. Nothing is saved: the user
     * checks the numbers first. Counts toward the same daily limit as meal photos.
     */
    public Product readLabel(UUID userId, String rawCode, String photoBase64) {
        String code = code(rawCode);
        gemini.requireEnabled();
        MealPhotoService.Photo photo = MealPhotoService.decodePhoto(photoBase64);
        gemini.countUse(userId, "meal", MealPhotoService.DAILY_LIMIT_PER_USER, "meal reads");
        return label(code, gemini.generateMeal(LABEL_PROMPT, photo.bytes(), photo.mimeType(), labelSchema()));
    }

    static final String LABEL_PROMPT = """
            The photo shows a packaged food's nutrition table (it may be an Indian pack).
            Read the values PER 100 g (or per 100 ml). If the table only gives values per
            serving, convert them to per 100 g using the serving size printed on it.
            Energy is in kcal; if only kJ is printed, divide by 4.184.
            Fields: name (the product name if visible on the photo, else a short description
            like "Chocolate cake"), proteinG, kcal, fatG, carbsG, fiberG, sugarG (use 0 when a
            value isn't printed), servingG (one serving in grams, 0 if not printed), packG (net
            weight of the pack in grams, 0 if not visible), readable (false when the photo
            doesn't show a nutrition table you can read).
            Report only what is printed; never guess values that aren't on the label.
            """;

    static Map<String, Object> labelSchema() {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("name", string());
        f.put("proteinG", Map.of("type", "number"));
        f.put("kcal", Map.of("type", "number"));
        f.put("fatG", Map.of("type", "number"));
        f.put("carbsG", Map.of("type", "number"));
        f.put("fiberG", Map.of("type", "number"));
        f.put("sugarG", Map.of("type", "number"));
        f.put("servingG", Map.of("type", "number"));
        f.put("packG", Map.of("type", "number"));
        f.put("readable", Map.of("type", "boolean"));
        return object(f);
    }

    /** The AI's answer as a product, or a 400 asking for a clearer photo. */
    public static Product label(String code, JsonNode a) {
        if (!a.path("readable").asBoolean(true)) {
            throw ApiException.outOfRange("photo", "Couldn't read a nutrition table in that photo. Try a closer, straight-on photo.");
        }
        String name = a.path("name").asString("").strip();
        double serving = MealPhotoService.clamp2(a.path("servingG"), 5000);
        double pack = MealPhotoService.clamp2(a.path("packG"), 20000);
        return new Product(code,
                name.length() > 60 ? name.substring(0, 60).strip() : name,
                MealPhotoService.clamp2(a.path("proteinG"), 100),
                Math.round(MealPhotoService.clamp2(a.path("kcal"), 950) * 10) / 10.0,
                MealPhotoService.clamp2(a.path("fatG"), 100),
                MealPhotoService.clamp2(a.path("carbsG"), 100),
                MealPhotoService.clamp2(a.path("fiberG"), 100),
                MealPhotoService.clamp2(a.path("sugarG"), 100),
                serving > 0 ? serving : null,
                pack > 0 ? pack : null);
    }

    private static double per100(String field, double value, int max) {
        if (Double.isNaN(value) || value < 0 || value > max) {
            throw ApiException.outOfRange(field, "Per 100 g, that has to be between 0 and " + max + ".");
        }
        return Math.round(value * 100) / 100.0;
    }

    private static Double grams(java.math.BigDecimal g) {
        return g == null ? null : g.doubleValue();
    }

    private static Double grams(Double g) {
        if (g == null || g <= 0) {
            return null;
        }
        if (g > 20000) {
            throw ApiException.outOfRange("grams", "That's more than 20 kg.");
        }
        return Math.round(g * 100) / 100.0;
    }
}
