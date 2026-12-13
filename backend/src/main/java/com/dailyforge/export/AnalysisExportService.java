package com.dailyforge.export;

import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.nutrition.domain.ProteinService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Body, nutrition and training as one Excel file built to be read by people and by AI
 * models (owner request 2026-12-13): a "Read me" sheet that explains every column and
 * unit, a "Daily summary" with one row per day, then the detail behind it. Plain dates,
 * units in the column names, no internal ids. All history.
 *
 * <p>The raw backup ("Export my data" in Settings, {@link ExportService}) stays as it is.
 */
@Service
public class AnalysisExportService {

    /** Column → meaning, per sheet, in sheet order. Every column written below is listed here. */
    static final Map<String, Map<String, String>> DICTIONARY = new LinkedHashMap<>();

    static {
        DICTIONARY.put("Daily summary", columns(
                "date", "Calendar day in your time zone (YYYY-MM-DD).",
                "weekday", "Day of the week.",
                "weight_kg", "Body weight, kg. The day's manual log, else the smart-scale reading.",
                "body_fat_pct", "Body fat, %. Manual log, else smart scale.",
                "muscle_mass_kg", "Muscle mass from the smart scale, kg.",
                "waist_cm", "Waist, cm.",
                "kcal", "Calories eaten, kcal.",
                "kcal_budget", "That day's calorie budget, kcal (only on days with food logged).",
                "protein_g", "Protein eaten, g.",
                "protein_target_g", "That day's protein target, g (only on days with food logged).",
                "carbs_g", "Carbohydrates eaten, g.",
                "fat_g", "Fat eaten, g.",
                "fiber_g", "Fibre eaten, g.",
                "sugar_g", "Sugar eaten, g.",
                "water_ml", "Water drunk, ml.",
                "steps", "Steps.",
                "workout_sets", "Workout sets logged.",
                "exercises", "Different exercises trained.",
                "strength_volume_kg", "Sum of weight × reps over rep-counted sets, kg.",
                "cardio_minutes", "Minutes of timed cardio sets (treadmill, bike...).",
                "workout_minutes", "Time from starting to finishing the day's workouts, minutes (finished sessions only).",
                "plan_day", "The workout plan day trained (e.g. Push).",
                "run_km", "Distance run, km.",
                "run_minutes", "Time running, minutes.",
                "activities", "Other activities logged (sport, walks...), with counts.",
                "mood", "Mood from the journal, 1 (Ash, drained) to 5 (On fire)."));
        DICTIONARY.put("Workout sets", columns(
                "date", "Day of the set.",
                "plan_day", "Workout plan day the session followed, if any.",
                "exercise", "Exercise name.",
                "type", "STRENGTH or CARDIO.",
                "muscles", "Main muscle groups.",
                "secondary_muscles", "Muscles that also work.",
                "equipment", "Barbell, dumbbell, machine, bodyweight or none.",
                "set_no", "Set number within the exercise that day.",
                "weight_kg", "Total weight moved, kg (for bodyweight moves: body weight plus added weight).",
                "added_weight_kg", "Weight added to a bodyweight move, kg.",
                "reps", "Reps (rep-counted exercises only).",
                "seconds", "Seconds held or done (timed exercises only).",
                "metres", "Metres covered (distance exercises only).",
                "incline_pct", "Treadmill incline, %.",
                "speed_kmh", "Treadmill speed, km/h.",
                "distance_km", "Treadmill distance, km.",
                "est_1rm_kg", "Estimated one-rep max (Epley: weight × (1 + reps / 30)), kg. Rep sets with weight only.",
                "volume_kg", "weight_kg × reps, kg."));
        DICTIONARY.put("Current plan", columns(
                "plan", "Name of your active workout plan.",
                "day_no", "Day number in the plan's rotation (0 = extras).",
                "day", "Day label (e.g. Push).",
                "order", "Order of the exercise within the day.",
                "exercise", "Exercise name.",
                "muscles", "Main muscle groups.",
                "target_sets", "Planned sets.",
                "target_reps", "Planned reps, or a range like 8-12 (seconds for timed exercises).",
                "rest_seconds", "Planned rest between sets, seconds.",
                "notes", "Your notes on the exercise."));
        DICTIONARY.put("Runs", columns(
                "date", "Day of the run.",
                "type", "LONG, EASY, INTERVAL or TEMPO.",
                "distance_km", "Distance, km.",
                "minutes", "Duration, minutes.",
                "pace_min_per_km", "Average pace, minutes:seconds per km.",
                "felt_effort", "How hard it felt, 1 (easy) to 10 (max), if given.",
                "note", "Your note."));
        DICTIONARY.put("Activities", columns(
                "date", "Day.",
                "activity", "Activity name.",
                "count", "How many times.",
                "note", "Your note."));
        DICTIONARY.put("Meals", columns(
                "date", "Day eaten.",
                "food", "Food or meal name.",
                "kcal", "Calories, kcal.",
                "protein_g", "Protein, g.",
                "carbs_g", "Carbohydrates, g.",
                "fat_g", "Fat, g.",
                "fiber_g", "Fibre, g.",
                "sugar_g", "Sugar, g."));
        DICTIONARY.put("Body measurements", columns(
                "date", "Day measured. Other columns: weight (kg), body fat (%), and tape measurements (cm), as named."));
        DICTIONARY.put("Smart scale", columns(
                "date", "Day of the reading. Other columns as named: kg, %, kcal; visceral fat is the scale's 1-30 rating."));
    }

    private final JdbcTemplate jdbc;
    private final IdentityService identity;
    private final ProteinService nutrition;

    public AnalysisExportService(JdbcTemplate jdbc, IdentityService identity, ProteinService nutrition) {
        this.jdbc = jdbc;
        this.identity = identity;
        this.nutrition = nutrition;
    }

    @Transactional(readOnly = true)
    public byte[] export(UUID userId) {
        LocalDate today = identity.today(userId);
        Map<LocalDate, Map<String, Object>> days = new TreeMap<>();
        List<XlsxWriter.Sheet> detail = new ArrayList<>();
        detail.add(workoutSets(userId, days));
        detail.add(currentPlan(userId));
        detail.add(runs(userId, days));
        detail.add(activities(userId, days));
        detail.add(meals(userId, days));
        detail.add(generic("Body measurements", "body_metric", "occurred_on", userId));
        detail.add(generic("Smart scale", "body_scale_reading", "measured_on", userId));
        bodyIntoDays(userId, days);
        simpleIntoDays(userId, days);
        List<XlsxWriter.Sheet> sheets = new ArrayList<>();
        sheets.add(readMe(userId, today));
        sheets.add(summary(days));
        sheets.addAll(detail);
        return XlsxWriter.write(sheets);
    }

    // ---- Read me -------------------------------------------------------------------

    private XlsxWriter.Sheet readMe(UUID userId, LocalDate today) {
        List<List<Object>> rows = new ArrayList<>();
        rows.add(row("About", "", "DailyForge export for analysis. Generated " + today
                + ". Metric units throughout; each column's unit is in its name. One sheet per topic; "
                + "'Daily summary' has one row per day and the other sheets hold the detail behind it."));
        Map<String, Object> s = first("SELECT birth_date, height_cm, steps_target FROM user_settings WHERE user_id = ?", userId);
        Map<String, Object> p = first("SELECT sex, goal FROM body_profile WHERE user_id = ?", userId);
        Map<String, Object> t = first("SELECT weight_kg, body_fat_pct, muscle_mass_kg FROM body_target WHERE user_id = ?", userId);
        LocalDate birth = toDate(s.get("birth_date"));
        if (birth != null) rows.add(row("Profile", "age_years", Period.between(birth, today).getYears()));
        if (p.get("sex") != null) rows.add(row("Profile", "sex", p.get("sex")));
        if (s.get("height_cm") != null) rows.add(row("Profile", "height_cm", num(s.get("height_cm"))));
        if (p.get("goal") != null) rows.add(row("Profile", "goal", p.get("goal")));
        var day = nutrition.day(userId, today);
        rows.add(row("Targets now", "kcal_budget", day.calorieBudget()));
        rows.add(row("Targets now", "protein_target_g", day.targetG()));
        rows.add(row("Targets now", "carbs_target_g", day.carbsTargetG()));
        rows.add(row("Targets now", "fat_target_g", day.fatTargetG()));
        rows.add(row("Targets now", "water_target_ml", day.waterTargetMl()));
        if (s.get("steps_target") != null) rows.add(row("Targets now", "steps_target", s.get("steps_target")));
        if (t.get("weight_kg") != null) rows.add(row("Targets now", "target_weight_kg", num(t.get("weight_kg"))));
        if (t.get("body_fat_pct") != null) rows.add(row("Targets now", "target_body_fat_pct", num(t.get("body_fat_pct"))));
        if (t.get("muscle_mass_kg") != null) rows.add(row("Targets now", "target_muscle_mass_kg", num(t.get("muscle_mass_kg"))));
        DICTIONARY.forEach((sheet, cols) -> cols.forEach((col, meaning) -> rows.add(row(sheet, col, meaning))));
        return new XlsxWriter.Sheet("Read me", List.of("sheet", "column", "meaning"), rows);
    }

    // ---- Daily summary -------------------------------------------------------------

    private XlsxWriter.Sheet summary(Map<LocalDate, Map<String, Object>> days) {
        List<String> header = new ArrayList<>(DICTIONARY.get("Daily summary").keySet());
        List<List<Object>> rows = new ArrayList<>();
        days.forEach((date, d) -> {
            if (d.containsKey("protein_g") || d.containsKey("kcal")) {
                var n = nutrition.day(currentUser(d), date);
                d.put("kcal_budget", n.calorieBudget());
                d.put("protein_target_g", n.targetG());
            }
            d.put("date", date.toString());
            d.put("weekday", date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
            List<Object> r = new ArrayList<>();
            for (String col : header) {
                Object v = d.get(col);
                r.add(v instanceof Double x ? tidy(round(x, 1)) : v);
            }
            rows.add(r);
        });
        return new XlsxWriter.Sheet("Daily summary", header, rows);
    }

    /** The day map carries its user so {@link #summary} can ask for that day's targets. */
    private static UUID currentUser(Map<String, Object> d) {
        return (UUID) d.get("_user");
    }

    private Map<String, Object> day(Map<LocalDate, Map<String, Object>> days, LocalDate date, UUID userId) {
        return days.computeIfAbsent(date, k -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("_user", userId);
            return m;
        });
    }

    private static void add(Map<String, Object> d, String key, double value) {
        d.merge(key, value, (a, b) -> ((Number) a).doubleValue() + ((Number) b).doubleValue());
    }

    private void bodyIntoDays(UUID userId, Map<LocalDate, Map<String, Object>> days) {
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT measured_on, weight_kg, body_fat_pct, muscle_mass_kg FROM body_scale_reading "
                        + "WHERE user_id = ? ORDER BY measured_on, updated_at", userId)) {
            Map<String, Object> d = day(days, toDate(r.get("measured_on")), userId);
            putIf(d, "weight_kg", num(r.get("weight_kg")));
            putIf(d, "body_fat_pct", num(r.get("body_fat_pct")));
            putIf(d, "muscle_mass_kg", num(r.get("muscle_mass_kg")));
        }
        // A manual log wins over the scale on the same day.
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT occurred_on, weight_kg, body_fat_pct, waist_cm FROM body_metric "
                        + "WHERE user_id = ? ORDER BY occurred_on, created_at", userId)) {
            Map<String, Object> d = day(days, toDate(r.get("occurred_on")), userId);
            putIf(d, "weight_kg", num(r.get("weight_kg")));
            putIf(d, "body_fat_pct", num(r.get("body_fat_pct")));
            putIf(d, "waist_cm", num(r.get("waist_cm")));
        }
    }

    private void simpleIntoDays(UUID userId, Map<LocalDate, Map<String, Object>> days) {
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT occurred_on, ml FROM water_log WHERE user_id = ?", userId)) {
            day(days, toDate(r.get("occurred_on")), userId).put("water_ml", r.get("ml"));
        }
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT occurred_on, steps FROM daily_steps WHERE user_id = ?", userId)) {
            day(days, toDate(r.get("occurred_on")), userId).put("steps", r.get("steps"));
        }
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT entry_date, mood FROM journal_entry WHERE user_id = ? AND mood IS NOT NULL", userId)) {
            day(days, toDate(r.get("entry_date")), userId).put("mood", r.get("mood"));
        }
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT occurred_on, started_at, completed_at FROM workout_session "
                        + "WHERE user_id = ? AND completed_at IS NOT NULL", userId)) {
            Instant start = instant(r.get("started_at"));
            Instant end = instant(r.get("completed_at"));
            if (start != null && end != null && end.isAfter(start)) {
                long minutes = Duration.between(start, end).toMinutes();
                if (minutes <= 600) {
                    add(day(days, toDate(r.get("occurred_on")), userId), "workout_minutes", minutes);
                }
            }
        }
    }

    // ---- Detail sheets -------------------------------------------------------------

    private XlsxWriter.Sheet workoutSets(UUID userId, Map<LocalDate, Map<String, Object>> days) {
        List<String> header = new ArrayList<>(DICTIONARY.get("Workout sets").keySet());
        List<List<Object>> rows = new ArrayList<>();
        Map<LocalDate, Set<String>> exercisesByDay = new TreeMap<>();
        Map<LocalDate, Set<String>> planDaysByDay = new TreeMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT sess.occurred_on, sess.day_index, p.day_labels, e.name, e.kind, e.muscle_groups, "
                        + "e.secondary_muscles, e.equipment, e.measure, ws.set_number, ws.total_weight_kg, "
                        + "ws.added_weight, ws.reps, ws.incline_pct, ws.speed_kmh, ws.distance_km "
                        + "FROM workout_set ws JOIN workout_session sess ON sess.id = ws.session_id "
                        + "JOIN exercise e ON e.id = ws.exercise_id "
                        + "LEFT JOIN workout_plan p ON p.id = sess.plan_id "
                        + "WHERE sess.user_id = ? AND ws.deleted_at IS NULL "
                        + "ORDER BY sess.occurred_on, ws.logged_at, ws.set_number", userId)) {
            LocalDate date = toDate(r.get("occurred_on"));
            String measure = String.valueOf(r.get("measure"));
            String kind = String.valueOf(r.get("kind"));
            int amount = ((Number) r.get("reps")).intValue();
            Double weight = num(r.get("total_weight_kg"));
            String planDay = planDay((String) r.get("day_labels"), (Integer) intOrNull(r.get("day_index")));
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("date", date.toString());
            out.put("plan_day", planDay);
            out.put("exercise", r.get("name"));
            out.put("type", kind);
            out.put("muscles", r.get("muscle_groups"));
            out.put("secondary_muscles", r.get("secondary_muscles"));
            out.put("equipment", r.get("equipment"));
            out.put("set_no", r.get("set_number"));
            out.put("weight_kg", weight != null && weight > 0 ? weight : null);
            out.put("added_weight_kg", num(r.get("added_weight")));
            Map<String, Object> d = day(days, date, userId);
            add(d, "workout_sets", 1);
            switch (measure) {
                case "TIME" -> {
                    out.put("seconds", amount);
                    if ("CARDIO".equals(kind)) add(d, "cardio_minutes", amount / 60.0);
                }
                case "DISTANCE" -> out.put("metres", amount);
                default -> {
                    out.put("reps", amount);
                    if (weight != null && weight > 0 && amount > 0) {
                        out.put("est_1rm_kg", round(amount <= 1 ? weight : weight * (1 + amount / 30.0), 1));
                        out.put("volume_kg", round(weight * amount, 1));
                        add(d, "strength_volume_kg", weight * amount);
                    }
                }
            }
            out.put("incline_pct", num(r.get("incline_pct")));
            out.put("speed_kmh", num(r.get("speed_kmh")));
            out.put("distance_km", num(r.get("distance_km")));
            exercisesByDay.computeIfAbsent(date, k -> new LinkedHashSet<>()).add(String.valueOf(r.get("name")));
            if (planDay != null) planDaysByDay.computeIfAbsent(date, k -> new LinkedHashSet<>()).add(planDay);
            rows.add(header.stream().map(out::get).toList());
        }
        exercisesByDay.forEach((date, names) -> day(days, date, userId).put("exercises", names.size()));
        planDaysByDay.forEach((date, labels) -> day(days, date, userId).put("plan_day", String.join(", ", labels)));
        days.values().forEach(d -> {
            if (d.get("workout_sets") instanceof Double x) d.put("workout_sets", x.intValue());
        });
        return new XlsxWriter.Sheet("Workout sets", header, rows);
    }

    private XlsxWriter.Sheet currentPlan(UUID userId) {
        List<String> header = new ArrayList<>(DICTIONARY.get("Current plan").keySet());
        List<List<Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT p.name AS plan, p.day_labels, pe.day_index, pe.sort_order, e.name AS exercise, "
                        + "e.muscle_groups, pe.target_sets, pe.target_reps, pe.target_reps_max, pe.rest_seconds, pe.notes "
                        + "FROM workout_plan p JOIN plan_exercise pe ON pe.plan_id = p.id "
                        + "JOIN exercise e ON e.id = pe.exercise_id "
                        + "WHERE p.user_id = ? AND p.is_active = TRUE AND p.archived_at IS NULL "
                        + "ORDER BY pe.day_index, pe.sort_order", userId)) {
            int dayIndex = ((Number) r.get("day_index")).intValue();
            Object min = r.get("target_reps");
            Object max = r.get("target_reps_max");
            String reps = min == null ? null
                    : max == null || max.equals(min) ? String.valueOf(min) : min + "-" + max;
            rows.add(Arrays.asList(r.get("plan"), dayIndex, planDay((String) r.get("day_labels"), dayIndex),
                    ((Number) r.get("sort_order")).intValue() + 1, r.get("exercise"), r.get("muscle_groups"),
                    r.get("target_sets"), reps, r.get("rest_seconds"), r.get("notes")));
        }
        return new XlsxWriter.Sheet("Current plan", header, rows);
    }

    private XlsxWriter.Sheet runs(UUID userId, Map<LocalDate, Map<String, Object>> days) {
        List<List<Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT occurred_on, type, distance_meters, duration_seconds, pace_sec_per_km, felt_effort, note "
                        + "FROM run WHERE user_id = ? AND deleted_at IS NULL ORDER BY occurred_on, created_at", userId)) {
            LocalDate date = toDate(r.get("occurred_on"));
            double km = ((Number) r.get("distance_meters")).intValue() / 1000.0;
            double minutes = ((Number) r.get("duration_seconds")).intValue() / 60.0;
            int pace = ((Number) r.get("pace_sec_per_km")).intValue();
            rows.add(Arrays.asList(date.toString(), r.get("type"), round(km, 2), round(minutes, 1),
                    String.format("%d:%02d", pace / 60, pace % 60), r.get("felt_effort"), r.get("note")));
            Map<String, Object> d = day(days, date, userId);
            add(d, "run_km", km);
            add(d, "run_minutes", minutes);
        }
        return new XlsxWriter.Sheet("Runs", new ArrayList<>(DICTIONARY.get("Runs").keySet()), rows);
    }

    private XlsxWriter.Sheet activities(UUID userId, Map<LocalDate, Map<String, Object>> days) {
        List<List<Object>> rows = new ArrayList<>();
        Map<LocalDate, List<String>> byDay = new TreeMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT a.occurred_on, t.name, a.count, a.note FROM activity_log a "
                        + "JOIN activity_type t ON t.id = a.activity_type_id "
                        + "WHERE a.user_id = ? ORDER BY a.occurred_on, a.created_at", userId)) {
            LocalDate date = toDate(r.get("occurred_on"));
            int count = ((Number) r.get("count")).intValue();
            rows.add(Arrays.asList(date.toString(), r.get("name"), count, r.get("note")));
            byDay.computeIfAbsent(date, k -> new ArrayList<>()).add(count > 1 ? r.get("name") + " ×" + count : (String) r.get("name"));
        }
        byDay.forEach((date, names) -> day(days, date, userId).put("activities", String.join(", ", names)));
        return new XlsxWriter.Sheet("Activities", new ArrayList<>(DICTIONARY.get("Activities").keySet()), rows);
    }

    private XlsxWriter.Sheet meals(UUID userId, Map<LocalDate, Map<String, Object>> days) {
        List<List<Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT occurred_on, food_name, kcal, grams, carbs_g, fat_g, fiber_g, sugar_g FROM protein_log "
                        + "WHERE user_id = ? ORDER BY occurred_on, created_at", userId)) {
            LocalDate date = toDate(r.get("occurred_on"));
            rows.add(Arrays.asList(date.toString(), r.get("food_name"), r.get("kcal"), r.get("grams"),
                    r.get("carbs_g"), r.get("fat_g"), r.get("fiber_g"), r.get("sugar_g")));
            Map<String, Object> d = day(days, date, userId);
            add(d, "kcal", ((Number) r.get("kcal")).doubleValue());
            add(d, "protein_g", ((Number) r.get("grams")).doubleValue());
            add(d, "carbs_g", ((Number) r.get("carbs_g")).doubleValue());
            add(d, "fat_g", ((Number) r.get("fat_g")).doubleValue());
            add(d, "fiber_g", ((Number) r.get("fiber_g")).doubleValue());
            add(d, "sugar_g", ((Number) r.get("sugar_g")).doubleValue());
        }
        return new XlsxWriter.Sheet("Meals", new ArrayList<>(DICTIONARY.get("Meals").keySet()), rows);
    }

    /** A whole table with readable column names; ids, notes and bookkeeping left out. */
    private XlsxWriter.Sheet generic(String name, String table, String dateColumn, UUID userId) {
        List<Map<String, Object>> found = jdbc.queryForList(
                "SELECT * FROM " + table + " WHERE user_id = ? ORDER BY " + dateColumn, userId);
        Set<String> skip = Set.of("id", "user_id", "version", "created_at", "updated_at", "deleted_at", "note");
        List<String> header = new ArrayList<>();
        header.add("date");
        List<List<Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : found) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("date", String.valueOf(toDate(r.get(dateColumn))));
            r.forEach((k, v) -> {
                String col = k.toLowerCase(Locale.ROOT);
                if (skip.contains(col) || col.equals(dateColumn) || col.endsWith("_id")) return;
                if (!header.contains(col)) header.add(col);
                out.put(col, v instanceof BigDecimal b ? b.doubleValue() : v);
            });
            rows.add(new ArrayList<>(out.entrySet().stream().map(Map.Entry::getValue).toList()));
        }
        return new XlsxWriter.Sheet(name, header, rows);
    }

    // ---- Helpers -------------------------------------------------------------------

    static String planDay(String labels, Integer dayIndex) {
        if (dayIndex == null) return null;
        if (dayIndex == 0) return "Extras";
        String[] parts = labels == null ? new String[0] : labels.split("\\|", -1);
        return dayIndex <= parts.length && !parts[dayIndex - 1].isBlank() ? parts[dayIndex - 1] : "Day " + dayIndex;
    }

    private Map<String, Object> first(String sql, UUID userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(sql, userId);
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    private static Map<String, String> columns(String... pairs) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put(pairs[i], pairs[i + 1]);
        return m;
    }

    private static List<Object> row(Object... cells) {
        return Arrays.asList(cells);
    }

    private static void putIf(Map<String, Object> d, String key, Double value) {
        if (value != null) d.put(key, value);
    }

    private static Double num(Object v) {
        return v instanceof Number n ? n.doubleValue() : null;
    }

    private static Object intOrNull(Object v) {
        return v instanceof Number n ? n.intValue() : null;
    }

    /** 5.0 → 5, so whole numbers read as whole numbers. */
    static Number tidy(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? (Number) (long) v : (Number) v;
    }

    private static double round(double v, int places) {
        double f = Math.pow(10, places);
        return Math.round(v * f) / f;
    }

    private static LocalDate toDate(Object value) {
        if (value == null) return null;
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        return (LocalDate) value;
    }

    private static Instant instant(Object v) {
        if (v instanceof Timestamp t) return t.toInstant();
        if (v instanceof OffsetDateTime o) return o.toInstant();
        if (v instanceof Instant i) return i;
        return null;
    }
}
