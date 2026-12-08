package com.dailyforge.nutrition.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Calories, protein, fat, carbs, fiber, sugar, water and steps over time, with their
 * targets (owner request): by
 * day (90), week (26, Monday start) or month (12). A week or month is the total of the
 * days logged in it, and its target is the daily target for each of those days, so a day
 * with nothing logged is a gap, not a zero. A diet-break day's calorie target is its
 * maintenance figure.
 */
@Service
public class NutritionHistoryService {

    public enum Metric { CALORIES, PROTEIN, FAT, CARBS, FIBER, SUGAR, WATER, STEPS }

    public enum Period { DAY, WEEK, MONTH }

    public record Point(
            LocalDate start,
            LocalDate end,
            /** Total of the days logged; null when none was. */
            Double value,
            /** The daily target for each logged day, added up; null when none was logged. */
            Double target,
            int daysLogged,
            /** Days in the period so far (today counts; the future doesn't). */
            int days,
            /** One day's target at the period's last day so far: the Day view's line through empty days. */
            double dailyTarget) {}

    public record History(Metric metric, Period period, String unit, boolean targetIsLimit, List<Point> points) {}

    static final int DAYS = 90;
    static final int WEEKS = 26;
    static final int MONTHS = 12;

    private final JdbcTemplate jdbc;
    private final DayService dayService;
    private final IdentityService identity;
    private final ProteinService protein;
    private final TargetHistoryService targetHistory;

    public NutritionHistoryService(
            JdbcTemplate jdbc,
            DayService dayService,
            IdentityService identity,
            ProteinService protein,
            TargetHistoryService targetHistory) {
        this.targetHistory = targetHistory;
        this.jdbc = jdbc;
        this.dayService = dayService;
        this.identity = identity;
        this.protein = protein;
    }

    @Transactional
    public History history(UUID userId, Metric metric, Period period) {
        LocalDate today = dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
        LocalDate from = switch (period) {
            case DAY -> today.minusDays(DAYS - 1L);
            case WEEK -> mondayOf(today).minusWeeks(WEEKS - 1L);
            case MONTH -> today.withDayOfMonth(1).minusMonths(MONTHS - 1L);
        };
        Map<LocalDate, Double> values = dailyValues(userId, metric, from, today);
        Map<LocalDate, Double> targets = dailyTargets(userId, metric, from, today);
        return new History(metric, period, unitOf(metric), isLimit(metric), group(values, targets, period, from, today));
    }

    /** Days with food logged, and how many of them kept to the calorie budget and reached the protein target. */
    public record DaysOnTarget(int logged, int caloriesOnTarget, int proteinOnTarget) {}

    @Transactional(readOnly = true)
    public DaysOnTarget daysOnTarget(UUID userId, LocalDate from, LocalDate to) {
        Map<LocalDate, Double> kcal = dailyValues(userId, Metric.CALORIES, from, to);
        Map<LocalDate, Double> kcalTarget = dailyTargets(userId, Metric.CALORIES, from, to);
        Map<LocalDate, Double> protein = dailyValues(userId, Metric.PROTEIN, from, to);
        Map<LocalDate, Double> proteinTarget = dailyTargets(userId, Metric.PROTEIN, from, to);
        int calories = 0;
        int proteinDays = 0;
        for (Map.Entry<LocalDate, Double> day : kcal.entrySet()) {
            if (day.getValue() > 0 && day.getValue() <= kcalTarget.getOrDefault(day.getKey(), 0.0)) calories++;
            Double g = protein.get(day.getKey());
            double target = proteinTarget.getOrDefault(day.getKey(), 0.0);
            if (g != null && target > 0 && g >= target) proteinDays++;
        }
        return new DaysOnTarget(kcal.size(), calories, proteinDays);
    }

    /** The days in buckets: totals and targets of the logged days only. */
    static List<Point> group(Map<LocalDate, Double> values, Map<LocalDate, Double> targets, Period period, LocalDate from, LocalDate today) {
        List<Point> points = new ArrayList<>();
        LocalDate start = from;
        while (!start.isAfter(today)) {
            LocalDate end = switch (period) {
                case DAY -> start;
                case WEEK -> start.plusDays(6);
                case MONTH -> start.plusMonths(1).minusDays(1);
            };
            LocalDate last = end.isAfter(today) ? today : end;
            double value = 0;
            double target = 0;
            int logged = 0;
            for (LocalDate d = start; !d.isAfter(last); d = d.plusDays(1)) {
                Double v = values.get(d);
                if (v != null) {
                    value += v;
                    target += targets.getOrDefault(d, 0.0);
                    logged++;
                }
            }
            points.add(new Point(start, end, logged == 0 ? null : round(value), logged == 0 ? null : round(target), logged,
                    (int) (last.toEpochDay() - start.toEpochDay() + 1), round(targets.getOrDefault(last, 0.0))));
            start = end.plusDays(1);
        }
        return points;
    }

    private Map<LocalDate, Double> dailyValues(UUID userId, Metric metric, LocalDate from, LocalDate to) {
        String sql = switch (metric) {
            case CALORIES -> "SELECT occurred_on, SUM(kcal) FROM protein_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? GROUP BY occurred_on";
            case PROTEIN -> "SELECT occurred_on, SUM(grams) FROM protein_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? GROUP BY occurred_on";
            case FAT -> "SELECT occurred_on, SUM(fat_g) FROM protein_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? GROUP BY occurred_on";
            case CARBS -> "SELECT occurred_on, SUM(carbs_g) FROM protein_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? GROUP BY occurred_on";
            case FIBER -> "SELECT occurred_on, SUM(fiber_g) FROM protein_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? GROUP BY occurred_on";
            case SUGAR -> "SELECT occurred_on, SUM(sugar_g) FROM protein_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? GROUP BY occurred_on";
            case WATER -> "SELECT occurred_on, ml FROM water_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? AND ml > 0";
            case STEPS -> "SELECT occurred_on, steps FROM daily_steps WHERE user_id = ? AND occurred_on BETWEEN ? AND ?";
        };
        Map<LocalDate, Double> out = new TreeMap<>();
        jdbc.query(sql, rs -> {
            out.put(rs.getDate(1).toLocalDate(), rs.getDouble(2));
        }, userId, from, to);
        return out;
    }

    private Map<LocalDate, Double> dailyTargets(UUID userId, Metric metric, LocalDate from, LocalDate to) {
        NutritionSettings settings = protein.settings(userId);
        double base = switch (metric) {
            case CALORIES -> settings.getCalorieBudget();
            case PROTEIN -> settings.getProteinTargetG();
            case FAT -> settings.getFatTargetG();
            case CARBS -> settings.getCarbsTargetG();
            case FIBER -> settings.getFiberTargetG();
            case SUGAR -> settings.getSugarLimitG();
            case WATER -> settings.getWaterTargetMl();
            case STEPS -> identity.requireSettings(userId).getStepsTarget();
        };
        // Each day gets the target it had then; before any recorded change, the current one.
        java.util.NavigableMap<LocalDate, Integer> changes = targetHistory.changes(userId, metric);
        Map<LocalDate, Double> out = new HashMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            Map.Entry<LocalDate, Integer> then = changes.floorEntry(d);
            out.put(d, then == null ? base : then.getValue());
        }
        if (metric == Metric.CALORIES) {
            // Diet-break days are judged against maintenance.
            jdbc.query("SELECT starts_on, ends_on, maintenance_kcal FROM diet_break WHERE user_id = ? AND ends_on >= ? AND starts_on <= ?",
                    rs -> {
                        LocalDate s = rs.getDate(1).toLocalDate();
                        LocalDate e = rs.getDate(2).toLocalDate();
                        for (LocalDate d = s; !d.isAfter(e); d = d.plusDays(1)) {
                            if (out.containsKey(d)) out.put(d, (double) rs.getInt(3));
                        }
                    }, userId, from, to);
        }
        return out;
    }

    /** Calories and sugar are ceilings to stay under; the rest are targets to reach. */
    static boolean isLimit(Metric metric) {
        return metric == Metric.CALORIES || metric == Metric.SUGAR;
    }

    static String unitOf(Metric metric) {
        return switch (metric) {
            case CALORIES -> "kcal";
            case PROTEIN, FAT, CARBS, FIBER, SUGAR -> "g";
            case WATER -> "ml";
            case STEPS -> "steps";
        };
    }

    static LocalDate mondayOf(LocalDate date) {
        return date.minusDays(date.getDayOfWeek().getValue() - 1L);
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
