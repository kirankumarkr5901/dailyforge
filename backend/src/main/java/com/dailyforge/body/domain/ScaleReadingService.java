package com.dailyforge.body.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Smart-scale readings (owner request): body-composition figures from a scale, logged
 * weekly or so, one a day. Only what the scale measures is kept; anything it works out
 * from those (BMI, fat mass, lean mass) the app can work out too.
 */
@Service
public class ScaleReadingService {

    /** One day's reading; any figure may be missing. */
    public record Reading(
            LocalDate date,
            BigDecimal weightKg,
            BigDecimal bodyFatPct,
            BigDecimal muscleMassKg,
            BigDecimal muscleRatePct,
            BigDecimal bodyWaterPct,
            BigDecimal boneMassKg,
            Integer bmrKcal,
            BigDecimal proteinPct,
            Integer visceralFat,
            BigDecimal subcutaneousFatPct,
            Integer bodyAge) {

        public Reading withDate(LocalDate d) {
            return new Reading(d, weightKg, bodyFatPct, muscleMassKg, muscleRatePct, bodyWaterPct, boneMassKg,
                    bmrKcal, proteinPct, visceralFat, subcutaneousFatPct, bodyAge);
        }
    }

    /** A figure: its column, the range a real scale can show, and how many decimals it keeps. */
    record Field(String name, String column, double min, double max, int scale, Function<Reading, Number> get) {}

    static final List<Field> FIELDS = List.of(
            new Field("weightKg", "weight_kg", 20, 400, 2, Reading::weightKg),
            new Field("bodyFatPct", "body_fat_pct", 2, 75, 2, Reading::bodyFatPct),
            new Field("muscleMassKg", "muscle_mass_kg", 5, 200, 2, Reading::muscleMassKg),
            new Field("muscleRatePct", "muscle_rate_pct", 5, 95, 2, Reading::muscleRatePct),
            new Field("bodyWaterPct", "body_water_pct", 20, 85, 2, Reading::bodyWaterPct),
            new Field("boneMassKg", "bone_mass_kg", 0.5, 10, 2, Reading::boneMassKg),
            new Field("bmrKcal", "bmr_kcal", 500, 5000, 0, Reading::bmrKcal),
            new Field("proteinPct", "protein_pct", 3, 40, 2, Reading::proteinPct),
            new Field("visceralFat", "visceral_fat", 1, 60, 0, Reading::visceralFat),
            new Field("subcutaneousFatPct", "subcutaneous_fat_pct", 1, 70, 2, Reading::subcutaneousFatPct),
            new Field("bodyAge", "body_age", 10, 120, 0, Reading::bodyAge));

    private static final String COLUMNS = String.join(", ", FIELDS.stream().map(Field::column).toList());

    private final JdbcTemplate jdbc;
    private final DayService days;
    private final IdentityService identity;

    private final BodyMetricService bodyMetrics;

    public ScaleReadingService(JdbcTemplate jdbc, DayService days, IdentityService identity, BodyMetricService bodyMetrics) {
        this.bodyMetrics = bodyMetrics;
        this.jdbc = jdbc;
        this.days = days;
        this.identity = identity;
    }

    /** Newest first. */
    @Transactional(readOnly = true)
    public List<Reading> list(UUID userId, int limit) {
        return jdbc.query(
                "SELECT measured_on, " + COLUMNS + " FROM body_scale_reading WHERE user_id = ? "
                        + "ORDER BY measured_on DESC LIMIT ?",
                (rs, i) -> new Reading(
                        rs.getDate("measured_on").toLocalDate(),
                        rs.getBigDecimal("weight_kg"),
                        rs.getBigDecimal("body_fat_pct"),
                        rs.getBigDecimal("muscle_mass_kg"),
                        rs.getBigDecimal("muscle_rate_pct"),
                        rs.getBigDecimal("body_water_pct"),
                        rs.getBigDecimal("bone_mass_kg"),
                        (Integer) rs.getObject("bmr_kcal", Integer.class),
                        rs.getBigDecimal("protein_pct"),
                        (Integer) rs.getObject("visceral_fat", Integer.class),
                        rs.getBigDecimal("subcutaneous_fat_pct"),
                        (Integer) rs.getObject("body_age", Integer.class)),
                userId, Math.max(1, Math.min(limit, 200)));
    }

    /** The latest reading's BMR, or null when none has one. */
    @Transactional(readOnly = true)
    public Integer latestBmr(UUID userId) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT bmr_kcal FROM body_scale_reading WHERE user_id = ? AND bmr_kcal IS NOT NULL "
                        + "ORDER BY measured_on DESC LIMIT 1",
                Integer.class, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Saves the day's reading, replacing one already there. */
    @Transactional
    public Reading save(UUID userId, Reading reading) {
        LocalDate today = days.today(days.zoneOf(identity.requireSettings(userId).getTimeZone()));
        if (reading.date() == null || reading.date().isAfter(today)) {
            throw ApiException.outOfRange("date", "Pick today or an earlier day.");
        }
        List<Object> values = new ArrayList<>();
        boolean any = false;
        for (Field f : FIELDS) {
            Number n = f.get().apply(reading);
            if (n == null) {
                values.add(null);
                continue;
            }
            double v = n.doubleValue();
            if (v < f.min() || v > f.max()) {
                throw ApiException.outOfRange(f.name(), "That " + label(f.name()) + " doesn't look right.");
            }
            any = true;
            values.add(f.scale() == 0
                    ? (Object) (int) Math.round(v)
                    : BigDecimal.valueOf(v).setScale(f.scale(), RoundingMode.HALF_UP));
        }
        if (!any) {
            throw ApiException.outOfRange("reading", "Fill in at least one figure.");
        }
        Timestamp now = Timestamp.from(Instant.now());
        // Update, else insert: two saves at once can't collide on the key the way a
        // delete-then-insert could. Every figure is written, so a missing one is cleared.
        String sets = String.join(", ", FIELDS.stream().map(f -> f.column() + " = ?").toList());
        List<Object> updateArgs = new ArrayList<>(values);
        updateArgs.addAll(List.of(now, userId, reading.date()));
        String update = "UPDATE body_scale_reading SET " + sets + ", updated_at = ? WHERE user_id = ? AND measured_on = ?";
        if (jdbc.update(update, updateArgs.toArray()) == 0) {
            List<Object> args = new ArrayList<>(List.of(userId, reading.date()));
            args.addAll(values);
            args.add(now);
            args.add(now);
            // ON CONFLICT, not a caught error: on PostgreSQL a failed INSERT aborts the whole
            // transaction, so the update after a lost race would fail too.
            int inserted = jdbc.update(
                    "INSERT INTO body_scale_reading (user_id, measured_on, " + COLUMNS + ", created_at, updated_at) VALUES ("
                            + "?, ?, " + "?, ".repeat(FIELDS.size()) + "?, ?) ON CONFLICT DO NOTHING",
                    args.toArray());
            if (inserted == 0) {
                jdbc.update(update, updateArgs.toArray());
            }
        }
        // The scale's weight is the day's weight on the Body page too (owner request).
        if (reading.weightKg() != null) {
            bodyMetrics.setWeight(userId, reading.date(),
                    BigDecimal.valueOf(reading.weightKg().doubleValue()).setScale(2, RoundingMode.HALF_UP));
        }
        return list(userId, 200).stream().filter(r -> r.date().equals(reading.date())).findFirst().orElseThrow();
    }

    /** The other way: a weight logged for a day that has a scale reading updates the reading's weight. */
    @Transactional
    public void matchWeight(UUID userId, LocalDate date, BigDecimal weightKg) {
        if (weightKg != null) {
            jdbc.update("UPDATE body_scale_reading SET weight_kg = ? WHERE user_id = ? AND measured_on = ? AND weight_kg IS NOT NULL",
                    weightKg, userId, date);
        }
    }

    /**
     * Readings saved before weights were kept in step: each one with a weight and no
     * weight log that day gets one. Safe to run any number of times.
     */
    @Transactional
    public int backfillWeights() {
        List<Object[]> missing = jdbc.query(
                "SELECT r.user_id, r.measured_on, r.weight_kg FROM body_scale_reading r "
                        + "WHERE r.weight_kg IS NOT NULL AND NOT EXISTS (SELECT 1 FROM body_metric m "
                        + "WHERE m.user_id = r.user_id AND m.occurred_on = r.measured_on)",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getBigDecimal(3)});
        for (Object[] row : missing) {
            bodyMetrics.setWeight((UUID) row[0], (LocalDate) row[1], ((BigDecimal) row[2]).setScale(2, RoundingMode.HALF_UP));
        }
        return missing.size();
    }

    @Transactional
    public void delete(UUID userId, LocalDate date) {
        jdbc.update("DELETE FROM body_scale_reading WHERE user_id = ? AND measured_on = ?", userId, date);
    }

    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("weightKg", "weight"),
            Map.entry("bodyFatPct", "body fat"),
            Map.entry("muscleMassKg", "muscle mass"),
            Map.entry("muscleRatePct", "muscle rate"),
            Map.entry("bodyWaterPct", "body water"),
            Map.entry("boneMassKg", "bone mass"),
            Map.entry("bmrKcal", "BMR"),
            Map.entry("proteinPct", "protein"),
            Map.entry("visceralFat", "visceral fat"),
            Map.entry("subcutaneousFatPct", "subcutaneous fat"),
            Map.entry("bodyAge", "body age"));

    static String label(String field) {
        return LABELS.getOrDefault(field, field);
    }
}
