package com.dailyforge.body.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Where you're heading" (owner request): body fat, visceral fat, muscle mass and weight,
 * each with its weekly trend over the last 12 weeks and when it reaches its target at
 * that rate. Targets are the app's healthy suggestions unless the user sets their own.
 *
 * <p>The trend is a straight line through the readings (least squares), so one odd
 * reading moves it less than comparing the first and the last would. It needs 3 readings
 * at least 2 weeks apart; home scales are noisy, and fewer would be guessing.
 */
@Service
public class BodyForecastService {

    static final int WINDOW_WEEKS = 12;
    static final int MIN_POINTS = 3;
    static final int MIN_SPAN_DAYS = 14;
    /** A target further away than this at the current rate isn't given a date. */
    static final int MAX_DAYS = 730;
    /** A latest reading older than this is too old to project from: ask for a new one. */
    static final int STALE_DAYS = 28;

    public enum Metric { BODY_FAT, VISCERAL_FAT, MUSCLE_MASS, WEIGHT }

    public enum Status { NOT_ENOUGH_DATA, STALE, REACHED, ON_TRACK, FLAT, AWAY, NO_TARGET }

    /** One reading: when, and the value. */
    record Point(LocalDate date, double value) {}

    /** Straight-line trend: the value it reads for {@code at}, and the change per day. */
    record Trend(double now, double perDay) {}

    public record Targets(BigDecimal bodyFatPct, BigDecimal weightKg, BigDecimal muscleMassKg, Integer visceralFat) {}

    /**
     * "Eating your budget against your burn" (owner request): the weekly change the calorie
     * budget gives at the daily burn, and when that reaches the goal weight: the weight at
     * the body-fat target keeping today's lean mass, or the weight target.
     */
    public record Plan(
            int tdeeKcal,
            EnergyService.Method method,
            int budgetKcal,
            double weightKg,
            double kgPerWeek,
            Double goalWeightKg,
            Double goalBodyFatPct,
            LocalDate reachBy,
            /** Where the burn comes from: steps, workouts, runs, or learned. */
            EnergyService.Energy energy) {}

    public record Forecast(
            Metric metric,
            String label,
            String unit,
            Double current,
            Double perWeek,
            Double target,
            /** True when the target is the user's own, false when it's the app's suggestion. */
            boolean ownTarget,
            /** Smaller is better (fat) or bigger (muscle); null for "either" (weight toward a middle). */
            Boolean lowerIsBetter,
            Status status,
            LocalDate reachBy,
            Double in4Weeks,
            Double in12Weeks,
            int readings) {}

    private final JdbcTemplate jdbc;
    private final ScaleReadingService scale;
    private final BodyMetricService body;
    private final BodyInsightService insights;
    private final IdentityService identity;
    private final DayService days;
    private final EnergyService energy;

    public BodyForecastService(
            JdbcTemplate jdbc,
            ScaleReadingService scale,
            BodyMetricService body,
            BodyInsightService insights,
            IdentityService identity,
            DayService days,
            EnergyService energy) {
        this.energy = energy;
        this.jdbc = jdbc;
        this.scale = scale;
        this.body = body;
        this.insights = insights;
        this.identity = identity;
        this.days = days;
    }

    @Transactional(readOnly = true)
    public List<Forecast> forecast(UUID userId) {
        var settings = identity.requireSettings(userId);
        LocalDate today = days.today(days.zoneOf(settings.getTimeZone()));
        LocalDate from = today.minusWeeks(WINDOW_WEEKS);
        var profile = insights.profile(userId);
        Targets own = targets(userId);

        List<ScaleReadingService.Reading> scans = scale.list(userId, 200).stream()
                .filter(r -> !r.date().isBefore(from))
                .toList();

        // Weight: daily weigh-ins, with a scale reading filling a day that has none.
        Map<LocalDate, Double> weights = new java.util.TreeMap<>();
        scans.stream().filter(r -> r.weightKg() != null).forEach(r -> weights.put(r.date(), r.weightKg().doubleValue()));
        body.list(userId, from, today).forEach(m -> weights.put(m.getOccurredOn(), m.getWeightKg().doubleValue()));

        List<Forecast> out = new ArrayList<>();
        out.add(build(Metric.BODY_FAT, "Body fat", "%", points(scans, ScaleReadingService.Reading::bodyFatPct), today,
                own.bodyFatPct(), suggestedBodyFat(profile.sex()), true));
        out.add(build(Metric.VISCERAL_FAT, "Visceral fat", "", points(scans, ScaleReadingService.Reading::visceralFat), today,
                own.visceralFat(), 9.0, true));
        List<Point> muscle = points(scans, ScaleReadingService.Reading::muscleMassKg);
        out.add(build(Metric.MUSCLE_MASS, "Muscle mass", "kg", muscle, today,
                own.muscleMassKg(), suggestedMuscle(profile.goal(), muscle), false));
        List<Point> weight = weights.entrySet().stream().map(e -> new Point(e.getKey(), e.getValue())).toList();
        out.add(build(Metric.WEIGHT, "Weight", "kg", weight, today,
                own.weightKg(), suggestedWeight(settings.getHeightCm()), null));
        return out;
    }

    /** Null until there's a weight to work from. */
    @Transactional(readOnly = true)
    public Plan plan(UUID userId, List<Forecast> forecasts) {
        EnergyService.Energy e = energy.estimate(userId);
        if (e == null) {
            return null;
        }
        LocalDate today = days.today(days.zoneOf(identity.requireSettings(userId).getTimeZone()));
        List<Integer> budgets = jdbc.queryForList(
                "SELECT calorie_budget FROM nutrition_settings WHERE user_id = ?", Integer.class, userId);
        int budget = budgets.isEmpty() ? 2250 : budgets.get(0);
        Double fatTarget = forecasts.stream().filter(f -> f.metric() == Metric.BODY_FAT).map(Forecast::target)
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        Double weightTarget = forecasts.stream().filter(f -> f.metric() == Metric.WEIGHT).map(Forecast::target)
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
        var scan = scale.list(userId, 1).stream().findFirst().orElse(null);
        Double bodyFat = scan == null || scan.bodyFatPct() == null ? null : scan.bodyFatPct().doubleValue();
        return plan(e, budget, bodyFat, fatTarget, weightTarget, today);
    }

    static Plan plan(EnergyService.Energy e, int budget, Double bodyFatNow, Double fatTarget, Double weightTarget,
            LocalDate today) {
        double weight = e.weightKg();
        double kgPerWeek = Math.round((budget - e.tdeeKcal()) * 7 / EnergyService.KCAL_PER_KG_BODY * 100) / 100.0;
        Double goal = null;
        Double goalFat = null;
        if (bodyFatNow != null && fatTarget != null && fatTarget < 100) {
            double lean = weight * (1 - bodyFatNow / 100);
            goal = Math.round(lean / (1 - fatTarget / 100) * 100) / 100.0;
            goalFat = fatTarget;
        } else if (weightTarget != null) {
            goal = weightTarget;
        }
        LocalDate reachBy = null;
        if (goal != null && kgPerWeek != 0) {
            double weeks = (goal - weight) / kgPerWeek;
            if (weeks > 0 && weeks <= MAX_DAYS / 7.0) {
                reachBy = today.plusDays(Math.round(weeks * 7));
            }
        }
        return new Plan(e.tdeeKcal(), e.method(), budget, weight, kgPerWeek, goal, goalFat, reachBy, e);
    }

    private static <N extends Number> List<Point> points(List<ScaleReadingService.Reading> scans, Function<ScaleReadingService.Reading, N> get) {
        return scans.stream()
                .filter(r -> get.apply(r) != null)
                .map(r -> new Point(r.date(), get.apply(r).doubleValue()))
                .sorted(java.util.Comparator.comparing(Point::date))
                .toList();
    }

    static Forecast build(
            Metric metric, String label, String unit, List<Point> points, LocalDate today,
            Number ownTarget, Double suggested, Boolean lowerIsBetter) {
        Double target = ownTarget != null ? Double.valueOf(ownTarget.doubleValue()) : suggested;
        boolean own = ownTarget != null;
        Double latest = points.isEmpty() ? null : points.get(points.size() - 1).value();
        long span = points.size() < 2 ? 0 : ChronoUnit.DAYS.between(points.get(0).date(), points.get(points.size() - 1).date());
        if (points.size() < MIN_POINTS || span < MIN_SPAN_DAYS) {
            return new Forecast(metric, label, unit, latest, null, target, own, lowerIsBetter,
                    Status.NOT_ENOUGH_DATA, null, null, null, points.size());
        }
        LocalDate last = points.get(points.size() - 1).date();
        long sinceLast = ChronoUnit.DAYS.between(last, today);
        Trend t = trend(points, today);
        double now = t.now();
        double perWeek = t.perDay() * 7;
        if (sinceLast > STALE_DAYS) {
            // Projecting from readings this old would be a guess dressed up as a date.
            return new Forecast(metric, label, unit, latest, round(perWeek), target == null ? null : round(target), own,
                    lowerIsBetter, Status.STALE, null, null, null, points.size());
        }
        // "In 4 / 12 weeks" count from today, carrying the line on from the last reading.
        double fromToday = now + t.perDay() * Math.max(0, sinceLast);
        Double in4 = round(fromToday + perWeek * 4);
        Double in12 = round(fromToday + perWeek * 12);
        if (target == null) {
            return new Forecast(metric, label, unit, latest, round(perWeek), null, own, lowerIsBetter,
                    Status.NO_TARGET, null, in4, in12, points.size());
        }
        double gap = target - now;
        // "Reached": on the good side of the target, or within a hair of a middle target.
        boolean reached = lowerIsBetter == null
                ? Math.abs(gap) <= Math.max(0.5, Math.abs(target) * 0.01)
                : lowerIsBetter ? now <= target : now >= target;
        Status status;
        LocalDate reachBy = null;
        // Below this a week, the line is noise rather than a direction.
        double flat = Math.max(0.02, Math.abs(now) * 0.001);
        if (reached) {
            status = Status.REACHED;
        } else if (Math.abs(perWeek) < flat) {
            status = Status.FLAT;
        } else if (Math.signum(gap) != Math.signum(perWeek)) {
            status = Status.AWAY;
        } else {
            status = Status.ON_TRACK;
            long daysToGo = Math.round(gap / t.perDay());
            // Counted from the last reading, where the line was read (at most 4 weeks ago).
            LocalDate when = last.plusDays(daysToGo);
            reachBy = daysToGo > MAX_DAYS ? null : when.isAfter(today) ? when : today.plusDays(1);
        }
        return new Forecast(metric, label, unit, latest, round(perWeek), round(target), own, lowerIsBetter,
                status, reachBy, in4, in12, points.size());
    }

    /** Least-squares line through the points, read at {@code today}. */
    static Trend trend(List<Point> points, LocalDate today) {
        LocalDate origin = points.get(0).date();
        double n = points.size();
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (Point p : points) {
            double x = ChronoUnit.DAYS.between(origin, p.date());
            sx += x;
            sy += p.value();
            sxx += x * x;
            sxy += x * p.value();
        }
        double denom = n * sxx - sx * sx;
        double slope = denom == 0 ? 0 : (n * sxy - sx * sy) / denom;
        double intercept = (sy - slope * sx) / n;
        // Read at the last reading, not today: a line stretched past the data is a guess.
        double atLast = intercept + slope * ChronoUnit.DAYS.between(origin, points.get(points.size() - 1).date());
        return new Trend(atLast, slope);
    }

    private static Double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    /** The middle of the usual healthy range (owner decision: the app suggests). */
    static Double suggestedBodyFat(BodyInsightService.Sex sex) {
        if (sex == null) {
            return 20.0;
        }
        return sex == BodyInsightService.Sex.FEMALE ? 24.0 : 15.0;
    }

    /** BMI 22 at the user's height, to two decimals; none without a height. */
    static Double suggestedWeight(BigDecimal heightCm) {
        if (heightCm == null || heightCm.doubleValue() < 100) {
            return null;
        }
        double m = heightCm.doubleValue() / 100;
        return Math.round(22 * m * m * 100) / 100.0;
    }

    /**
     * Anchored to the first reading of the 12 weeks, so the target stays put as readings
     * come in (it used to be "latest + 2 kg", which moved away with every reading and could
     * never be reached). Building or recomp: 2 kg more than that; otherwise hold it.
     */
    static Double suggestedMuscle(BodyInsightService.Goal goal, List<Point> muscle) {
        if (muscle.isEmpty()) {
            return null;
        }
        double start = muscle.get(0).value();
        boolean growing = goal == BodyInsightService.Goal.BUILD_MUSCLE || goal == BodyInsightService.Goal.RECOMP;
        return Math.round((growing ? start + 2 : start) * 100) / 100.0;
    }

    @Transactional(readOnly = true)
    public Targets targets(UUID userId) {
        List<Targets> rows = jdbc.query(
                "SELECT body_fat_pct, weight_kg, muscle_mass_kg, visceral_fat FROM body_target WHERE user_id = ?",
                (rs, i) -> new Targets(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                        (Integer) rs.getObject(4, Integer.class)),
                userId);
        return rows.isEmpty() ? new Targets(null, null, null, null) : rows.get(0);
    }

    /** Saves the user's own targets; a null one goes back to the app's suggestion. */
    @Transactional
    public Targets saveTargets(UUID userId, Targets t) {
        check("bodyFatPct", t.bodyFatPct(), 3, 60);
        check("weightKg", t.weightKg(), 30, 300);
        check("muscleMassKg", t.muscleMassKg(), 10, 150);
        check("visceralFat", t.visceralFat(), 1, 30);
        Timestamp now = Timestamp.from(Instant.now());
        // Update, else insert: two saves at once (a double tap, two tabs) can't collide on
        // the key the way a delete-then-insert could.
        int updated = jdbc.update(
                "UPDATE body_target SET body_fat_pct = ?, weight_kg = ?, muscle_mass_kg = ?, visceral_fat = ?, updated_at = ? "
                        + "WHERE user_id = ?",
                t.bodyFatPct(), t.weightKg(), t.muscleMassKg(), t.visceralFat(), now, userId);
        if (updated == 0) {
            // ON CONFLICT, not a caught error: on PostgreSQL a failed INSERT aborts the whole
            // transaction, so the update after a lost race would fail too.
            int inserted = jdbc.update(
                    "INSERT INTO body_target (user_id, body_fat_pct, weight_kg, muscle_mass_kg, visceral_fat, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                    userId, t.bodyFatPct(), t.weightKg(), t.muscleMassKg(), t.visceralFat(), now);
            if (inserted == 0) {
                jdbc.update(
                        "UPDATE body_target SET body_fat_pct = ?, weight_kg = ?, muscle_mass_kg = ?, visceral_fat = ?, "
                                + "updated_at = ? WHERE user_id = ?",
                        t.bodyFatPct(), t.weightKg(), t.muscleMassKg(), t.visceralFat(), now, userId);
            }
        }
        return targets(userId);
    }

    private static void check(String field, Number v, double min, double max) {
        if (v != null && (v.doubleValue() < min || v.doubleValue() > max)) {
            throw ApiException.outOfRange(field, "Pick a target between " + (int) min + " and " + (int) max + ".");
        }
    }
}
