package com.dailyforge.body.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * How much the user burns in a day (owner request: count what they actually do).
 *
 * <p>Two estimates over the last 28 days:
 * <ul>
 *   <li><b>From activity</b>: resting burn (BMR) × 1.2 for ordinary living, plus what the
 *       logged steps (above an everyday 2,000), strength sets and runs add.</li>
 *   <li><b>Learned</b>: the calories logged eating, minus what the weight trend says was
 *       stored or lost (about 7,700 kcal a kg). This sees everything (training, steps,
 *       work, a scale's BMR being off), but needs most meals logged and a few weigh-ins.</li>
 * </ul>
 * The learned one is used once there's enough data and it makes sense; until then the
 * activity one.
 */
@Service
public class EnergyService {

    static final int WINDOW_DAYS = 28;
    static final int STEPS_BASELINE = 2000;
    /** kcal per step per kg of body weight: about 40 kcal per 1,000 steps at 75 kg. */
    static final double KCAL_PER_STEP_KG = 0.0005;
    /** kcal per strength set per kg, the work and the rest around it: ~225 kcal for 20 sets at 75 kg. */
    static final double KCAL_PER_SET_KG = 0.15;
    /** kcal per km run per kg, above resting. */
    static final double KCAL_PER_KM_KG = 0.9;
    static final double KCAL_PER_KG_BODY = 7700;
    /** A day with less than this logged is taken as not fully logged, and left out. */
    static final int MIN_LOGGED_KCAL = 1000;
    static final int MIN_LOGGED_DAYS = 14;
    static final int MIN_WEIGHINS = 4;
    static final int MIN_WEIGHT_SPAN_DAYS = 14;

    public enum Method { LEARNED, ACTIVITY }

    public enum BmrSource { SCALE, LEAN_MASS, WEIGHT }

    public record Energy(
            /** The burn used: learned when ready, otherwise from activity. */
            int tdeeKcal,
            Method method,
            int bmrKcal,
            BmrSource bmrSource,
            double weightKg,
            /** From activity: the parts, per day. */
            int activityTdeeKcal,
            int stepsKcal,
            int workoutKcal,
            int runKcal,
            int avgSteps,
            int stepDays,
            double workoutSessionsPerWeek,
            double runKmPerWeek,
            /** Learned: null until ready. */
            Integer learnedTdeeKcal,
            Integer avgIntakeKcal,
            int loggedDays,
            Double weightKgPerWeek,
            /** Why the learned one isn't used yet, or null when it is. */
            String learnedNote) {}

    private final JdbcTemplate jdbc;
    private final ScaleReadingService scale;
    private final DayService days;
    private final IdentityService identity;

    public EnergyService(JdbcTemplate jdbc, ScaleReadingService scale, DayService days, IdentityService identity) {
        this.jdbc = jdbc;
        this.scale = scale;
        this.days = days;
        this.identity = identity;
    }

    /** Null when there's no weight yet to work from. */
    @Transactional(readOnly = true)
    public Energy estimate(UUID userId) {
        LocalDate today = days.today(days.zoneOf(identity.requireSettings(userId).getTimeZone()));
        // Complete days only: today is still going.
        LocalDate to = today.minusDays(1);
        LocalDate from = today.minusDays(WINDOW_DAYS);

        Map<LocalDate, Double> weights = weights(userId, from, today);
        Double weight = weights.isEmpty() ? latestWeight(userId) : ((TreeMap<LocalDate, Double>) weights).lastEntry().getValue();
        if (weight == null) {
            return null;
        }
        var latestScan = scale.list(userId, 1).stream().findFirst().orElse(null);
        int bmr;
        BmrSource source;
        Integer scaleBmr = scale.latestBmr(userId);
        if (scaleBmr != null) {
            bmr = scaleBmr;
            source = BmrSource.SCALE;
        } else if (latestScan != null && latestScan.bodyFatPct() != null) {
            // Katch-McArdle, from lean mass.
            double lean = weight * (1 - latestScan.bodyFatPct().doubleValue() / 100);
            bmr = (int) Math.round(370 + 21.6 * lean);
            source = BmrSource.LEAN_MASS;
        } else {
            bmr = (int) Math.round(22 * weight);
            source = BmrSource.WEIGHT;
        }

        Map<LocalDate, Integer> steps = new TreeMap<>();
        jdbc.query("SELECT occurred_on, steps FROM daily_steps WHERE user_id = ? AND occurred_on BETWEEN ? AND ?",
                rs -> {
                    steps.put(rs.getDate(1).toLocalDate(), rs.getInt(2));
                }, userId, from, to);
        Integer sets = jdbc.queryForObject(
                "SELECT COUNT(*) FROM workout_set ws JOIN workout_session s ON s.id = ws.session_id "
                        + "WHERE s.user_id = ? AND s.occurred_on BETWEEN ? AND ? AND ws.deleted_at IS NULL",
                Integer.class, userId, from, to);
        Integer sessions = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT s.occurred_on) FROM workout_set ws JOIN workout_session s ON s.id = ws.session_id "
                        + "WHERE s.user_id = ? AND s.occurred_on BETWEEN ? AND ? AND ws.deleted_at IS NULL",
                Integer.class, userId, from, to);
        Integer meters = jdbc.queryForObject(
                "SELECT COALESCE(SUM(distance_meters), 0) FROM run WHERE user_id = ? AND occurred_on BETWEEN ? AND ? "
                        + "AND deleted_at IS NULL",
                Integer.class, userId, from, to);
        Map<LocalDate, Integer> intake = new TreeMap<>();
        jdbc.query("SELECT occurred_on, SUM(kcal) FROM protein_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? "
                        + "GROUP BY occurred_on",
                rs -> {
                    intake.put(rs.getDate(1).toLocalDate(), rs.getInt(2));
                }, userId, from, to);

        return compute(bmr, source, weight, steps, nz(sets), nz(sessions), nz(meters) / 1000.0, intake, weights);
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    /** The sums, separate from the database so they can be checked on their own. */
    static Energy compute(
            int bmr,
            BmrSource source,
            double weight,
            Map<LocalDate, Integer> steps,
            int sets,
            int sessions,
            double runKm,
            Map<LocalDate, Integer> intake,
            Map<LocalDate, Double> weights) {
        double stepsExtra = steps.values().stream().mapToDouble(s -> Math.max(0, s - STEPS_BASELINE)).sum();
        int stepsKcal = (int) Math.round(stepsExtra * KCAL_PER_STEP_KG * weight / WINDOW_DAYS);
        int workoutKcal = (int) Math.round(sets * KCAL_PER_SET_KG * weight / WINDOW_DAYS);
        int runKcal = (int) Math.round(runKm * KCAL_PER_KM_KG * weight / WINDOW_DAYS);
        int activityTdee = (int) Math.round(bmr * 1.2) + stepsKcal + workoutKcal + runKcal;
        int avgSteps = steps.isEmpty() ? 0 : (int) Math.round(steps.values().stream().mapToInt(i -> i).average().orElse(0));

        // Learned.
        List<Integer> complete = intake.values().stream().filter(k -> k >= MIN_LOGGED_KCAL).toList();
        Integer avgIntake = complete.isEmpty() ? null : (int) Math.round(complete.stream().mapToInt(i -> i).average().orElse(0));
        Double kgPerDay = slope(weights);
        Integer learned = null;
        String note;
        if (complete.size() < MIN_LOGGED_DAYS) {
            note = "Log your meals on " + (MIN_LOGGED_DAYS - complete.size())
                    + " more days to learn your real burn.";
        } else if (kgPerDay == null) {
            note = "Weigh in a few more times over two weeks to learn your real burn.";
        } else {
            int candidate = (int) Math.round(avgIntake - kgPerDay * KCAL_PER_KG_BODY);
            if (candidate < activityTdee * 0.7 || candidate > activityTdee * 1.5) {
                note = "Your logged food and weight don't add up yet (some meals may be missing), so this uses your activity.";
            } else {
                learned = candidate;
                note = null;
            }
        }
        return new Energy(
                learned != null ? learned : activityTdee,
                learned != null ? Method.LEARNED : Method.ACTIVITY,
                bmr,
                source,
                Math.round(weight * 100) / 100.0,
                activityTdee,
                stepsKcal,
                workoutKcal,
                runKcal,
                avgSteps,
                steps.size(),
                Math.round(sessions * 7.0 / WINDOW_DAYS * 100) / 100.0,
                Math.round(runKm * 7.0 / WINDOW_DAYS * 100) / 100.0,
                learned,
                avgIntake,
                complete.size(),
                kgPerDay == null ? null : Math.round(kgPerDay * 7 * 100) / 100.0,
                note);
    }

    /** Weight change per day through the weigh-ins (least squares), or null with too few. */
    static Double slope(Map<LocalDate, Double> weights) {
        if (weights.size() < MIN_WEIGHINS) {
            return null;
        }
        List<LocalDate> dates = new ArrayList<>(weights.keySet());
        LocalDate first = dates.get(0);
        if (ChronoUnit.DAYS.between(first, dates.get(dates.size() - 1)) < MIN_WEIGHT_SPAN_DAYS) {
            return null;
        }
        double n = weights.size(), sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (var e : weights.entrySet()) {
            double x = ChronoUnit.DAYS.between(first, e.getKey());
            sx += x;
            sy += e.getValue();
            sxx += x * x;
            sxy += x * e.getValue();
        }
        double denom = n * sxx - sx * sx;
        return denom == 0 ? null : (n * sxy - sx * sy) / denom;
    }

    /** Weigh-ins and scale weights in the window; a weigh-in wins on a day with both. */
    private Map<LocalDate, Double> weights(UUID userId, LocalDate from, LocalDate to) {
        Map<LocalDate, Double> out = new TreeMap<>();
        jdbc.query("SELECT measured_on, weight_kg FROM body_scale_reading WHERE user_id = ? AND measured_on BETWEEN ? AND ? "
                        + "AND weight_kg IS NOT NULL",
                rs -> {
                    out.put(rs.getDate(1).toLocalDate(), rs.getDouble(2));
                }, userId, from, to);
        jdbc.query("SELECT occurred_on, weight_kg FROM body_metric WHERE user_id = ? AND occurred_on BETWEEN ? AND ?",
                rs -> {
                    out.put(rs.getDate(1).toLocalDate(), rs.getDouble(2));
                }, userId, from, to);
        return out;
    }

    private Double latestWeight(UUID userId) {
        List<Double> w = jdbc.queryForList(
                "SELECT weight_kg FROM body_metric WHERE user_id = ? ORDER BY occurred_on DESC LIMIT 1", Double.class, userId);
        if (!w.isEmpty()) {
            return w.get(0);
        }
        List<Double> s = jdbc.queryForList(
                "SELECT weight_kg FROM body_scale_reading WHERE user_id = ? AND weight_kg IS NOT NULL "
                        + "ORDER BY measured_on DESC LIMIT 1", Double.class, userId);
        return s.isEmpty() ? null : s.get(0);
    }
}
