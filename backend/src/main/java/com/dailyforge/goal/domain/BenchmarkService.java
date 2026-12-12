package com.dailyforge.goal.domain;

import com.dailyforge.body.domain.BodyMetricService;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.run.domain.Run;
import com.dailyforge.run.repo.RunRepository;
import com.dailyforge.workout.domain.Exercise;
import com.dailyforge.workout.domain.WorkoutSet;
import com.dailyforge.workout.repo.ExerciseRepository;
import com.dailyforge.workout.repo.WorkoutSetRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The plan doc's benchmarks, tested every 4 weeks (the 5 km every 8): the lifts, pull-ups and
 * the dead hang come from logged sets, the 5 km from runs, and the two mobility tests are
 * entered by hand. Each shows its best in the last 4 weeks against the 4 weeks before, the
 * doc's target, and when it is next due (from the last day it was done).
 */
@Service
public class BenchmarkService {

    /** How a test is measured and where its numbers come from. */
    public enum Kind {
        /** Heaviest weight for 5 reps or more. */
        LIFT_5,
        /** Most reps with no added weight. */
        REPS,
        /** Longest hold, in seconds. */
        HOLD,
        /** Fastest 5 km, in seconds (lower is better). */
        RUN_5K,
        /** Entered by hand. */
        MANUAL
    }

    public record Test(String key, String title, String how, Kind kind, String unit, int everyDays,
            List<String> exerciseNames, boolean lowerIsBetter) {}

    public static final List<Test> TESTS = List.of(
            new Test("bench", "Bench press", "Best clean set of 5", Kind.LIFT_5, "kg", 28,
                    List.of("bench press", "flat barbell bench press"), false),
            new Test("squat", "Back squat", "Best clean set of 5", Kind.LIFT_5, "kg", 28,
                    List.of("squat", "back squat"), false),
            new Test("pullups", "Pull-ups", "Max strict reps", Kind.REPS, "reps", 28,
                    List.of("pull-ups", "pull-up", "pull ups"), false),
            new Test("hang", "Dead hang", "Max hold", Kind.HOLD, "s", 28,
                    List.of("passive dead hang", "dead hang"), false),
            new Test("kneewall", "Knee-to-wall", "Toe-to-wall distance, heel down (worse side)", Kind.MANUAL, "cm", 28,
                    List.of(), false),
            new Test("squathold", "Deep squat hold", "Heels down, no support", Kind.MANUAL, "s", 28, List.of(), false),
            new Test("run5k", "5 km time trial", "Every 8 weeks, on a Thursday", Kind.RUN_5K, "time", 56, List.of(), true));

    private static final Set<String> MANUAL_KEYS = Set.of("kneewall", "squathold");

    /** Reward windows count from this Monday, so a window never moves when an old result is deleted. */
    static final LocalDate EPOCH = LocalDate.of(2024, 1, 1);

    /** An exercise whose sets feed a benchmark: logging one re-checks the rewards. */
    public static boolean feedsBenchmark(String exerciseName) {
        String n = Exercise.normalise(exerciseName);
        return TESTS.stream().anyMatch(t -> t.exerciseNames().contains(n));
    }

    /** One reward a test's results earn. {@code kind}: target, best or ontime; {@code window} for the last two. */
    public record Award(Test test, String kind, int window, LocalDate on) {}

    /** One dated number: kilos, reps, seconds or centimetres. */
    public record Result(LocalDate on, double value) {}

    public record View(Test test, Result best, Result previous, LocalDate lastDone, LocalDate dueOn, String target) {}

    private final ExerciseRepository exercises;
    private final WorkoutSetRepository sets;
    private final RunRepository runs;
    private final BodyMetricService body;
    private final JdbcTemplate jdbc;

    public BenchmarkService(ExerciseRepository exercises, WorkoutSetRepository sets, RunRepository runs,
            BodyMetricService body, JdbcTemplate jdbc) {
        this.exercises = exercises;
        this.sets = sets;
        this.runs = runs;
        this.body = body;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<View> all(UUID userId, LocalDate today) {
        BigDecimal weight = body.latestWeightKg(userId, today);
        List<Exercise> visible = exercises.findAllVisible(userId);
        List<View> out = new ArrayList<>();
        for (Test t : TESTS) {
            List<Result> results = results(userId, t, visible);
            out.add(view(t, results, today, weight));
        }
        return out;
    }

    /** Every result of every test, newest first; for the trophy shelf. */
    @Transactional(readOnly = true)
    public java.util.Map<Test, List<Result>> history(UUID userId) {
        List<Exercise> visible = exercises.findAllVisible(userId);
        java.util.Map<Test, List<Result>> out = new java.util.LinkedHashMap<>();
        for (Test t : TESTS) {
            out.put(t, results(userId, t, visible));
        }
        return out;
    }

    /**
     * Every reward the results earn now, recomputed from them (never from the ledger):
     * <ul>
     *   <li>target: the first result to reach the doc's target (bench and squat against
     *       the body weight logged on or before that day);
     *   <li>best: a window (4 weeks, 8 for the 5 km) whose best beats the window before;
     *   <li>ontime: a window with a result when the window before had one too.
     * </ul>
     */
    @Transactional(readOnly = true)
    public List<Award> awards(UUID userId) {
        List<Exercise> visible = exercises.findAllVisible(userId);
        java.util.TreeMap<LocalDate, Double> weights = new java.util.TreeMap<>();
        jdbc.query("SELECT occurred_on, weight_kg FROM body_metric WHERE user_id = ? AND weight_kg IS NOT NULL",
                rs -> {
                    weights.put(rs.getDate(1).toLocalDate(), rs.getBigDecimal(2).doubleValue());
                },
                userId);
        List<Award> out = new ArrayList<>();
        for (Test t : TESTS) {
            List<Result> asc = new ArrayList<>(results(userId, t, visible));
            asc.sort(java.util.Comparator.comparing(Result::on));
            out.addAll(awardsFor(t, asc, weights));
        }
        return out;
    }

    static List<Award> awardsFor(Test t, List<Result> ascending, java.util.NavigableMap<LocalDate, Double> weights) {
        List<Award> out = new ArrayList<>();
        for (Result r : ascending) {
            Double target = targetValue(t, weights.floorEntry(r.on()) == null ? null : weights.floorEntry(r.on()).getValue());
            if (target != null && (t.lowerIsBetter() ? r.value() <= target : r.value() >= target)) {
                out.add(new Award(t, "target", 0, r.on()));
                break;
            }
        }
        java.util.TreeMap<Integer, List<Result>> byWindow = new java.util.TreeMap<>();
        for (Result r : ascending) {
            byWindow.computeIfAbsent(window(t, r.on()), k -> new ArrayList<>()).add(r);
        }
        for (var e : byWindow.entrySet()) {
            List<Result> before = byWindow.get(e.getKey() - 1);
            if (before == null) {
                continue;
            }
            out.add(new Award(t, "ontime", e.getKey(), e.getValue().get(0).on()));
            Result previousBest = null;
            for (Result r : before) {
                previousBest = better(t, previousBest, r);
            }
            for (Result r : e.getValue()) {
                if (better(t, previousBest, r) == r && r.value() != previousBest.value()) {
                    out.add(new Award(t, "best", e.getKey(), r.on()));
                    break;
                }
            }
        }
        return out;
    }

    static int window(Test t, LocalDate on) {
        return (int) Math.floorDiv(java.time.temporal.ChronoUnit.DAYS.between(EPOCH, on), (long) t.everyDays());
    }

    /** The doc's target as a number, or null when it has none (the 5 km) or needs an unknown body weight. */
    static Double targetValue(Test t, Double weightKg) {
        return switch (t.key()) {
            case "bench" -> weightKg == null ? null : Math.round(weightKg / 2.5) * 2.5;
            case "squat" -> weightKg == null ? null : Math.round(weightKg * 1.25 / 2.5) * 2.5;
            case "pullups" -> 10.0;
            case "hang", "squathold" -> 60.0;
            case "kneewall" -> 10.0;
            default -> null;
        };
    }

    /** A hand-entered result; a second one the same day replaces the first. */
    @Transactional
    public void record(UUID userId, String key, BigDecimal value, LocalDate on, LocalDate today) {
        if (!MANUAL_KEYS.contains(key)) {
            throw ApiException.outOfRange("key", "That test fills in from your logs.");
        }
        if (value == null || value.signum() <= 0 || value.compareTo(BigDecimal.valueOf(999)) > 0) {
            throw ApiException.outOfRange("value", "Enter a number between 0 and 999.");
        }
        if (on.isAfter(today)) {
            throw ApiException.outOfRange("testedOn", "That day hasn't happened yet.");
        }
        // Delete then insert, not a caught duplicate: on PostgreSQL a failed INSERT aborts the transaction.
        jdbc.update("DELETE FROM benchmark_result WHERE user_id = ? AND test_key = ? AND tested_on = ?", userId, key, Date.valueOf(on));
        jdbc.update("INSERT INTO benchmark_result (id, user_id, test_key, result_value, tested_on, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), userId, key, value.setScale(2, RoundingMode.HALF_UP), Date.valueOf(on), Timestamp.from(Instant.now()));
    }

    /** Every result, newest first. */
    private List<Result> results(UUID userId, Test t, List<Exercise> visible) {
        List<Result> out = new ArrayList<>();
        switch (t.kind()) {
            case MANUAL -> jdbc.query(
                    "SELECT tested_on, result_value FROM benchmark_result WHERE user_id = ? AND test_key = ? ORDER BY tested_on DESC",
                    rs -> {
                        out.add(new Result(rs.getDate(1).toLocalDate(), rs.getBigDecimal(2).doubleValue()));
                    },
                    userId, t.key());
            case RUN_5K -> {
                for (Run r : runs.findAllByUserIdAndDeletedAtIsNullOrderByOccurredOnDescCreatedAtDesc(userId)) {
                    if (r.getDistanceMeters() >= 5000 && r.getDurationSeconds() > 0) {
                        out.add(new Result(r.getOccurredOn(), Math.round(r.getDurationSeconds() * 5000.0 / r.getDistanceMeters())));
                    }
                }
            }
            default -> {
                for (Exercise e : visible) {
                    if (!t.exerciseNames().contains(Exercise.normalise(e.getName()))) {
                        continue;
                    }
                    for (Object[] row : sets.findHistory(userId, e.getId())) {
                        WorkoutSet s = (WorkoutSet) row[0];
                        LocalDate on = (LocalDate) row[1];
                        Double value = switch (t.kind()) {
                            case LIFT_5 -> s.getReps() >= 5 && s.getTotalWeightKg() != null && s.getTotalWeightKg().signum() > 0
                                    ? s.getTotalWeightKg().doubleValue() : null;
                            case REPS -> s.getAddedWeight() == null || s.getAddedWeight().signum() == 0 ? (double) s.getReps() : null;
                            case HOLD -> (double) s.getReps();
                            default -> null;
                        };
                        if (value != null) {
                            out.add(new Result(on, value));
                        }
                    }
                }
                out.sort((a, b) -> b.on().compareTo(a.on()));
            }
        }
        return out;
    }

    public static View view(Test t, List<Result> results, LocalDate today, BigDecimal weight) {
        LocalDate windowStart = today.minusDays(27);
        LocalDate previousStart = windowStart.minusDays(28);
        Result best = null;
        Result previous = null;
        for (Result r : results) {
            if (!r.on().isBefore(windowStart)) {
                best = better(t, best, r);
            } else if (!r.on().isBefore(previousStart)) {
                previous = better(t, previous, r);
            }
        }
        // Nothing in the last 4 weeks: show the latest result there is, so a test done once still reads.
        if (best == null && !results.isEmpty()) {
            best = results.get(0);
            previous = null;
        }
        LocalDate lastDone = results.isEmpty() ? null : results.get(0).on();
        return new View(t, best, previous, lastDone, lastDone == null ? null : lastDone.plusDays(t.everyDays()), target(t, weight));
    }

    private static Result better(Test t, Result current, Result r) {
        if (current == null) {
            return r;
        }
        boolean wins = t.lowerIsBetter() ? r.value() < current.value() : r.value() > current.value();
        return wins ? r : current;
    }

    /** The doc's targets for a fit lifter-runner; the lifts scale with body weight when it's known. */
    static String target(Test t, BigDecimal weight) {
        return switch (t.key()) {
            case "bench" -> weight == null ? "body weight × 5" : kg(weight.doubleValue()) + " × 5 (body weight)";
            case "squat" -> weight == null ? "1.25 × body weight × 5" : kg(weight.doubleValue() * 1.25) + " × 5";
            case "pullups" -> "10, then 5 with +10 kg";
            case "hang", "squathold" -> "60 s";
            case "kneewall" -> "10 cm or more each side";
            default -> "Faster each test";
        };
    }

    /** To the nearest 2.5 kg, the way a bar is loaded. */
    private static String kg(double kg) {
        double rounded = Math.round(kg / 2.5) * 2.5;
        return (rounded == Math.floor(rounded) ? String.valueOf((long) rounded) : String.valueOf(rounded)) + " kg";
    }
}
