package com.dailyforge.insight.domain;

import com.dailyforge.goal.domain.Goal;
import com.dailyforge.goal.domain.GoalKind;
import com.dailyforge.goal.domain.GoalStatus;
import com.dailyforge.goal.repo.GoalRepository;
import com.dailyforge.habit.domain.Habit;
import com.dailyforge.habit.domain.HabitLog;
import com.dailyforge.habit.domain.HabitLogState;
import com.dailyforge.habit.domain.HabitStreakCalculator;
import com.dailyforge.habit.repo.HabitLogRepository;
import com.dailyforge.habit.repo.HabitRepository;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.insight.domain.MilestoneService.RecapPeriod;
import com.dailyforge.run.domain.Run;
import com.dailyforge.run.repo.RunRepository;
import com.dailyforge.spend.domain.FrozenDays;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The fun stats (owner decisions 2026-12-12): totals in silly units, a strength forecast,
 * "on this day", the ember on Home and the monthly Wrapped. Every figure is read from the
 * logs; nothing here earns or costs points.
 */
@Service
public class FunService {

    /** A thing to measure by: its name, its plural, and what one of it weighs (kg) or spans (km). */
    record Unit(String one, String many, double size) {}

    /** Volume lifted, smallest first. The largest one that fits at least once is used. */
    static final List<Unit> WEIGHTS = List.of(
            new Unit("golden retriever", "golden retrievers", 30),
            new Unit("Royal Enfield", "Royal Enfields", 195),
            new Unit("grand piano", "grand pianos", 450),
            new Unit("car", "cars", 1200),
            new Unit("elephant", "elephants", 5000),
            new Unit("city bus", "city buses", 12000),
            new Unit("blue whale", "blue whales", 150000));

    /** Distance run, smallest first; road distances are approximate. */
    static final List<Unit> DISTANCES = List.of(
            new Unit("5K", "5Ks", 5),
            new Unit("marathon", "marathons", 42.195),
            new Unit("trip from Bengaluru to Nandi Hills", "trips from Bengaluru to Nandi Hills", 60),
            new Unit("trip from Bengaluru to Mysuru", "trips from Bengaluru to Mysuru", 145),
            new Unit("trip from Bengaluru to Chennai", "trips from Bengaluru to Chennai", 345),
            new Unit("trip from Bengaluru to Goa", "trips from Bengaluru to Goa", 560));

    /** The lifts the forecast follows, by the names they are logged under. */
    static final Map<String, List<String>> MAIN_LIFTS = Map.of(
            "Bench press", List.of("bench press", "flat barbell bench press", "barbell bench press"),
            "Squat", List.of("squat", "back squat", "barbell back squat", "barbell squat"),
            "Deadlift", List.of("deadlift", "conventional deadlift", "barbell deadlift"),
            "Overhead press", List.of("overhead press", "barbell overhead press", "standing overhead press", "military press", "ohp"));

    public record FunTotals(LocalDate month, double volumeKg, String volumeLine, double distanceKm, String distanceLine) {}

    public record LiftForecast(String lift, double currentKg, double targetKg, boolean fromGoal, LocalDate reachBy, String note) {}

    public record Forecast(LocalDate asOf, List<LiftForecast> lifts) {}

    public record OnThisDay(String label, LocalDate date, String then, String now) {}

    public record Ember(int activeDays, boolean todayActive) {}

    public record WrappedCard(String key, String eyebrow, String headline, String detail) {}

    public record Wrapped(LocalDate month, String title, List<WrappedCard> cards) {}

    record SetRow(LocalDate on, String exercise, double kg, int reps) {
        double e1rm() {
            return reps <= 1 ? kg : kg * (1 + reps / 30.0);
        }
    }

    private final JdbcTemplate jdbc;
    private final RunRepository runs;
    private final GoalRepository goals;
    private final HabitRepository habits;
    private final HabitLogRepository habitLogs;
    private final FrozenDays frozenDays;
    private final MilestoneService milestones;
    private final IdentityService identity;
    private final com.dailyforge.play.domain.FitnessAgeService fitnessAge;

    public FunService(
            JdbcTemplate jdbc,
            RunRepository runs,
            GoalRepository goals,
            HabitRepository habits,
            HabitLogRepository habitLogs,
            FrozenDays frozenDays,
            MilestoneService milestones,
            IdentityService identity,
            com.dailyforge.play.domain.FitnessAgeService fitnessAge) {
        this.fitnessAge = fitnessAge;
        this.jdbc = jdbc;
        this.runs = runs;
        this.goals = goals;
        this.habits = habits;
        this.habitLogs = habitLogs;
        this.frozenDays = frozenDays;
        this.milestones = milestones;
        this.identity = identity;
    }

    public LocalDate today(UUID userId) {
        return identity.today(userId);
    }

    // ------------------------------------------------------------------ fun-sized totals

    /** The month's volume lifted and distance run, each in the unit that gives the nicest number. */
    @Transactional(readOnly = true)
    public FunTotals totals(UUID userId, LocalDate anyDayInMonth) {
        LocalDate start = anyDayInMonth.withDayOfMonth(1);
        return totalsBetween(userId, start, min(start.with(TemporalAdjusters.lastDayOfMonth()), today(userId)));
    }

    FunTotals totalsBetween(UUID userId, LocalDate start, LocalDate end) {
        double kg = sets(userId, start, end, null).stream().mapToDouble(s -> s.kg() * s.reps()).sum();
        double km = runsBetween(userId, start, end).stream().mapToInt(Run::getDistanceMeters).sum() / 1000.0;
        return new FunTotals(start, round1(kg), kg > 0 ? "You lifted " + inUnits(kg, WEIGHTS) + "." : null,
                round1(km), km > 0 ? "You ran " + inUnits(km, DISTANCES) + "." : null);
    }

    /** "3.2 elephants": the largest unit that fits at least once, else a share of the smallest. */
    static String inUnits(double amount, List<Unit> units) {
        Unit pick = units.get(0);
        for (Unit u : units) {
            if (amount >= u.size()) {
                pick = u;
            }
        }
        double n = amount / pick.size();
        String count = n >= 10 ? String.valueOf(Math.round(n)) : String.format(Locale.ROOT, "%.1f", n).replace(".0", "");
        boolean single = count.equals("1");
        String article = count.equals("1") ? (startsWithVowel(pick.one()) ? "an " : "a ") : count + " ";
        return article + (single ? pick.one() : pick.many());
    }

    private static boolean startsWithVowel(String s) {
        return "aeiouAEIOU".indexOf(s.charAt(0)) >= 0;
    }

    // ------------------------------------------------------------------ strength forecast

    /**
     * For each main lift with a rising trend: when its estimated one-rep max reaches the
     * next 5 kg, or the target of an active lift goal. Worked out from weekly bests over
     * the 12 weeks to last Sunday, so the dates hold still for the week (owner decision:
     * refreshed each Monday).
     */
    @Transactional(readOnly = true)
    public Forecast forecast(UUID userId) {
        LocalDate today = today(userId);
        LocalDate asOf = today.with(TemporalAdjusters.previous(DayOfWeek.SUNDAY));
        LocalDate from = asOf.minusWeeks(12).plusDays(1);
        List<String> allNames = MAIN_LIFTS.values().stream().flatMap(List::stream).toList();
        List<SetRow> rows = sets(userId, from, asOf, allNames);

        Map<UUID, Goal> liftGoals = goals.findAllByUserIdAndStatusOrderByCreatedAtDesc(userId, GoalStatus.ACTIVE).stream()
                .filter(g -> g.getKind() == GoalKind.EXERCISE_TARGET && g.getExerciseId() != null && g.getTargetValue() != null)
                .collect(Collectors.toMap(Goal::getExerciseId, g -> g, (a, b) -> a));
        Map<String, List<UUID>> exerciseIds = exerciseIdsByName(userId, allNames);

        List<LiftForecast> out = new ArrayList<>();
        for (String lift : List.of("Bench press", "Squat", "Deadlift", "Overhead press")) {
            List<String> names = MAIN_LIFTS.get(lift);
            List<SetRow> mine = rows.stream().filter(r -> names.contains(r.exercise().toLowerCase(Locale.ROOT))).toList();
            if (mine.isEmpty()) {
                continue;
            }
            Map<Long, Double> weeklyBest = new HashMap<>();
            for (SetRow r : mine) {
                long week = ChronoUnit.WEEKS.between(from, r.on());
                weeklyBest.merge(week, r.e1rm(), Math::max);
            }
            double current = mine.stream().filter(r -> !r.on().isBefore(asOf.minusWeeks(4))).mapToDouble(SetRow::e1rm).max()
                    .orElse(weeklyBest.values().stream().mapToDouble(d -> d).max().orElse(0));
            Optional<Goal> goal = names.stream().flatMap(n -> exerciseIds.getOrDefault(n, List.of()).stream())
                    .map(liftGoals::get).filter(java.util.Objects::nonNull)
                    .filter(g -> g.getTargetValue().doubleValue() > current).findFirst();
            double target = goal.map(g -> g.getTargetValue().doubleValue()).orElse(Math.floor(current / 5) * 5 + 5);
            if (weeklyBest.size() < 3) {
                out.add(new LiftForecast(lift, round1(current), target, goal.isPresent(), null, "Needs 3 weeks of logs for a trend."));
                continue;
            }
            List<double[]> points = weeklyBest.entrySet().stream()
                    .map(e -> new double[] {e.getKey() * 7.0, e.getValue()}).toList();
            double perDay = FutureYouService.slopePerDay(points);
            if (perDay <= 0.001) {
                out.add(new LiftForecast(lift, round1(current), target, goal.isPresent(), null, "Holding steady, no rise to forecast."));
                continue;
            }
            long days = (long) Math.ceil((target - current) / perDay);
            if (days > 365) {
                out.add(new LiftForecast(lift, round1(current), target, goal.isPresent(), null, "More than a year away at this pace."));
                continue;
            }
            out.add(new LiftForecast(lift, round1(current), target, goal.isPresent(), asOf.plusDays(Math.max(1, days)), null));
        }
        return new Forecast(asOf, out);
    }

    private Map<String, List<UUID>> exerciseIdsByName(UUID userId, List<String> names) {
        Map<String, List<UUID>> out = new HashMap<>();
        jdbc.query("SELECT id, name FROM exercise WHERE owner_user_id IS NULL OR owner_user_id = ?",
                rs -> {
                    String n = rs.getString(2).toLowerCase(Locale.ROOT);
                    if (names.contains(n)) {
                        out.computeIfAbsent(n, k -> new ArrayList<>()).add(rs.getObject(1, UUID.class));
                    }
                },
                userId);
        return out;
    }

    // ------------------------------------------------------------------ on this day

    /** A year ago today, else a month ago today: one result then, and the same thing now. Null when neither day has one. */
    @Transactional(readOnly = true)
    public OnThisDay onThisDay(UUID userId) {
        LocalDate today = today(userId);
        for (boolean year : List.of(true, false)) {
            LocalDate day = year ? today.minusYears(1) : today.minusMonths(1);
            String label = year ? "A year ago today" : "A month ago today";
            Optional<OnThisDay> found = liftThen(userId, day, today, label)
                    .or(() -> runThen(userId, day, label))
                    .or(() -> weightThen(userId, day, today, label));
            if (found.isPresent()) {
                return found.get();
            }
        }
        return null;
    }

    private Optional<OnThisDay> liftThen(UUID userId, LocalDate day, LocalDate today, String label) {
        return sets(userId, day, day, null).stream().max(Comparator.comparingDouble(SetRow::e1rm)).map(then -> {
            Optional<SetRow> now = sets(userId, today.minusDays(29), today, List.of(then.exercise().toLowerCase(Locale.ROOT)))
                    .stream().max(Comparator.comparingDouble(SetRow::e1rm));
            return new OnThisDay(label, day, then.exercise() + ": " + kg(then.kg()) + " × " + then.reps(),
                    now.map(n -> "Your best in the last 30 days: " + kg(n.kg()) + " × " + n.reps())
                            .orElse("Not logged in the last 30 days."));
        });
    }

    private Optional<OnThisDay> runThen(UUID userId, LocalDate day, String label) {
        return runsBetween(userId, day, day).stream().max(Comparator.comparingInt(Run::getDistanceMeters)).map(then -> {
            Optional<Run> latest = runs.findAllByUserIdAndDeletedAtIsNullOrderByOccurredOnDescCreatedAtDesc(userId).stream().findFirst();
            return new OnThisDay(label, day, "You ran " + km(then.getDistanceMeters()) + " at " + pace(then.getPaceSecPerKm()),
                    latest.map(l -> "Your latest run: " + km(l.getDistanceMeters()) + " at " + pace(l.getPaceSecPerKm()))
                            .orElse(""));
        });
    }

    private Optional<OnThisDay> weightThen(UUID userId, LocalDate day, LocalDate today, String label) {
        List<BigDecimal> then = jdbc.queryForList(
                "SELECT weight_kg FROM body_metric WHERE user_id = ? AND occurred_on = ?", BigDecimal.class, userId, Date.valueOf(day));
        if (then.isEmpty()) {
            return Optional.empty();
        }
        List<BigDecimal> now = jdbc.queryForList(
                "SELECT weight_kg FROM body_metric WHERE user_id = ? AND occurred_on <= ? ORDER BY occurred_on DESC LIMIT 1",
                BigDecimal.class, userId, Date.valueOf(today));
        return Optional.of(new OnThisDay(label, day, "You weighed " + kg(then.get(0).doubleValue()),
                now.isEmpty() ? "" : "Now: " + kg(now.get(0).doubleValue())));
    }

    // ------------------------------------------------------------------ ember

    /** Days in the last 7 (today included) on which anything earned points. Spending and adjustments don't count. */
    @Transactional(readOnly = true)
    public Ember ember(UUID userId) {
        LocalDate today = today(userId);
        List<LocalDate> days = jdbc.query(
                "SELECT DISTINCT occurred_on FROM points_entry WHERE user_id = ? AND amount > 0 AND reversed = FALSE "
                        + "AND category NOT IN ('REWARD', 'ADJUSTMENT') AND occurred_on BETWEEN ? AND ?",
                (rs, i) -> rs.getDate(1).toLocalDate(),
                userId, Date.valueOf(today.minusDays(6)), Date.valueOf(today));
        return new Ember(days.size(), days.contains(today));
    }

    // ------------------------------------------------------------------ wrapped

    /** A month as story cards. Only cards with something to say are included. */
    @Transactional(readOnly = true)
    public Wrapped wrapped(UUID userId, LocalDate anyDayInMonth) {
        LocalDate start = anyDayInMonth.withDayOfMonth(1);
        LocalDate today = today(userId);
        LocalDate end = min(start.with(TemporalAdjusters.lastDayOfMonth()), today);
        String monthName = start.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH));
        List<WrappedCard> cards = new ArrayList<>();
        if (start.isAfter(today)) {
            return new Wrapped(start, "Your " + monthName, cards);
        }
        var recap = milestones.recap(userId, RecapPeriod.MONTH, start);
        FunTotals fun = totals(userId, start);

        if (recap.totalPoints() > 0) {
            cards.add(new WrappedCard("points", monthName, recap.totalPoints() + " points",
                    recap.workoutDays() + " workout days · " + recap.runDays() + " run days · " + recap.habitsCompleted() + " habits done"));
        }
        sets(userId, start, end, null).stream().max(Comparator.comparingDouble(SetRow::e1rm)).ifPresent(top -> cards.add(
                new WrappedCard("lift", "Top lift", top.exercise(),
                        kg(top.kg()) + " × " + top.reps() + " (about " + kg(top.e1rm()) + " for one rep)")));
        if (fun.volumeLine() != null) {
            cards.add(new WrappedCard("volume", "Moved", kg(fun.volumeKg()), fun.volumeLine()));
        }
        if (fun.distanceLine() != null) {
            cards.add(new WrappedCard("distance", "Ran", String.format(Locale.ROOT, "%.1f km", fun.distanceKm()), fun.distanceLine()));
        }
        longestStreak(userId, start, end).ifPresent(s -> cards.add(
                new WrappedCard("streak", "Longest streak", s.getValue() + " days", s.getKey())));
        mostSkipped(userId, start, end).ifPresent(s -> cards.add(new WrappedCard("skipped", "Most skipped", s.getKey(),
                "Skipped " + s.getValue() + (s.getValue() == 1 ? " time" : " times") + ". Maybe next month?")));
        if (recap.bestDay() != null) {
            cards.add(new WrappedCard("bestday", "Best day",
                    recap.bestDay().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)),
                    recap.bestDayPoints() + " points in one day"));
        }
        // Fun idea F3: fitness age as it stood at the end of that month. Never the only card:
        // a month with nothing logged has no story.
        var fa = cards.isEmpty() ? null : fitnessAge.asOf(userId, end);
        if (fa != null && fa.fitnessAge() != null) {
            int diff = fa.actualAge() - fa.fitnessAge();
            cards.add(new WrappedCard("fitnessage", "Fitness age", String.valueOf(fa.fitnessAge()),
                    diff > 0 ? diff + (diff == 1 ? " year" : " years") + " younger than your birthday says."
                            : diff < 0 ? -diff + (diff == -1 ? " year" : " years") + " to unlock with your next benchmarks."
                            : "Right on your actual age."));
        }
        return new Wrapped(start, "Your " + monthName, cards);
    }

    Optional<Map.Entry<String, Integer>> longestStreak(UUID userId, LocalDate start, LocalDate end) {
        Map.Entry<String, Integer> best = null;
        for (Habit habit : habits.findAllByUserIdOrderBySortOrderAsc(userId)) {
            LocalDate from = habit.getActiveFrom().isAfter(start) ? habit.getActiveFrom() : start;
            if (from.isAfter(end) || habit.isWeekly()) { // told in days, so week streaks stay out
                continue;
            }
            Map<LocalDate, HabitLogState> logs = habitLogs.findAllByHabitIdAndOccurredOnGreaterThanEqualOrderByOccurredOnAsc(habit.getId(), from)
                    .stream().collect(Collectors.toMap(HabitLog::getOccurredOn, HabitLog::getState));
            Set<LocalDate> frozen = frozenDays.forHabit(habit.getId());
            int streak = HabitStreakCalculator.compute(habit.getScheduleDays(), from, end, logs, frozen).bestStreak();
            if (streak >= 2 && (best == null || streak > best.getValue())) {
                best = Map.entry(habit.getName(), streak);
            }
        }
        return Optional.ofNullable(best);
    }

    private Optional<Map.Entry<String, Integer>> mostSkipped(UUID userId, LocalDate start, LocalDate end) {
        List<Map.Entry<String, Integer>> rows = jdbc.query(
                "SELECT e.name, COUNT(*) FROM workout_exercise_completion c JOIN workout_session s ON s.id = c.session_id "
                        + "JOIN exercise e ON e.id = c.exercise_id WHERE s.user_id = ? AND c.skipped = TRUE "
                        + "AND s.occurred_on BETWEEN ? AND ? GROUP BY e.name ORDER BY COUNT(*) DESC, e.name",
                (rs, i) -> Map.entry(rs.getString(1), rs.getInt(2)),
                userId, Date.valueOf(start), Date.valueOf(end));
        return rows.stream().findFirst();
    }

    // ------------------------------------------------------------------ shared reads

    /** Weighted sets between two days (inclusive), optionally only for exercises with these lower-case names. */
    List<SetRow> sets(UUID userId, LocalDate from, LocalDate to, List<String> names) {
        List<SetRow> rows = jdbc.query(
                "SELECT s.occurred_on, e.name, ws.total_weight_kg, ws.reps FROM workout_set ws "
                        + "JOIN workout_session s ON s.id = ws.session_id JOIN exercise e ON e.id = ws.exercise_id "
                        + "WHERE s.user_id = ? AND ws.deleted_at IS NULL AND s.occurred_on BETWEEN ? AND ? "
                        + "AND ws.total_weight_kg > 0 AND ws.reps > 0",
                (rs, i) -> new SetRow(rs.getDate(1).toLocalDate(), rs.getString(2), rs.getDouble(3), rs.getInt(4)),
                userId, Date.valueOf(from), Date.valueOf(to));
        return names == null ? rows : rows.stream().filter(r -> names.contains(r.exercise().toLowerCase(Locale.ROOT))).toList();
    }

    private List<Run> runsBetween(UUID userId, LocalDate from, LocalDate to) {
        return runs.findAllByUserIdAndDeletedAtIsNullAndOccurredOnBetweenOrderByOccurredOnDescCreatedAtDesc(userId, from, to);
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    private static double round1(double v) {
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    static String kg(double v) {
        if (v >= 1000) {
            return String.format(Locale.ROOT, "%,d kg", Math.round(v));
        }
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + " kg";
    }

    private static String km(int meters) {
        return BigDecimal.valueOf(meters / 1000.0).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + " km";
    }

    private static String pace(int secPerKm) {
        return secPerKm / 60 + ":" + String.format(Locale.ROOT, "%02d", secPerKm % 60) + "/km";
    }
}
