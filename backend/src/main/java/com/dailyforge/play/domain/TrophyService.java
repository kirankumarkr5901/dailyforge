package com.dailyforge.play.domain;

import com.dailyforge.goal.domain.BenchmarkService;
import com.dailyforge.run.domain.Run;
import com.dailyforge.run.repo.RunRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trophy shelf (fun idea F6, owner decision 2026-12-12): one trophy per exercise PR (best
 * estimated one-rep max), per run record (fastest 5K and 10K, longest run) and per benchmark
 * test. Gold is the best ever; silver is the best before the gold was set.
 */
@Service
public class TrophyService {

    public enum Group { LIFT, RUN, BENCHMARK }

    public record Mark(LocalDate on, double value, String text) {}

    public record Trophy(String key, Group group, String title, Mark gold, Mark silver) {}

    private record Point(LocalDate on, double value, String text) {}

    private final JdbcTemplate jdbc;
    private final RunRepository runs;
    private final BenchmarkService benchmarks;

    public TrophyService(JdbcTemplate jdbc, RunRepository runs, BenchmarkService benchmarks) {
        this.jdbc = jdbc;
        this.runs = runs;
        this.benchmarks = benchmarks;
    }

    @Transactional(readOnly = true)
    public List<Trophy> shelf(UUID userId) {
        List<Trophy> out = new ArrayList<>();
        out.addAll(lifts(userId));
        out.addAll(runTrophies(userId));
        out.addAll(benchmarkTrophies(userId));
        return out;
    }

    /** Gold: the best point; silver: the best point dated before the gold. */
    static Trophy trophy(String key, Group group, String title, List<Point> points, boolean lowerIsBetter) {
        Comparator<Point> better = Comparator.comparingDouble(Point::value);
        if (lowerIsBetter) better = better.reversed();
        // Ties go to the earlier day: the record was set then.
        Comparator<Point> order = better.thenComparing(Point::on, Comparator.reverseOrder());
        Point gold = points.stream().max(order).orElse(null);
        if (gold == null) return null;
        Point silver = points.stream().filter(p -> p.on().isBefore(gold.on())).max(order).orElse(null);
        return new Trophy(key, group, title, mark(gold), silver == null ? null : mark(silver));
    }

    private static Mark mark(Point p) {
        return new Mark(p.on(), p.value(), p.text());
    }

    private List<Trophy> lifts(UUID userId) {
        Map<String, List<Point>> byExercise = new LinkedHashMap<>();
        jdbc.query("SELECT e.name, sess.occurred_on, s.total_weight_kg, s.reps FROM workout_set s "
                        + "JOIN workout_session sess ON sess.id = s.session_id JOIN exercise e ON e.id = s.exercise_id "
                        + "WHERE sess.user_id = ? AND s.deleted_at IS NULL AND e.kind = 'STRENGTH' "
                        + "AND s.reps BETWEEN 1 AND 12 AND s.total_weight_kg > 0 ORDER BY e.name",
                rs -> {
                    double kg = rs.getDouble(3);
                    int reps = rs.getInt(4);
                    double e1rm = reps == 1 ? kg : kg * (1 + reps / 30.0);
                    byExercise.computeIfAbsent(rs.getString(1), k -> new ArrayList<>())
                            .add(new Point(rs.getDate(2).toLocalDate(), Math.round(e1rm * 10) / 10.0,
                                    kg(kg) + " × " + reps + " (about " + kg(e1rm) + " for one)"));
                },
                userId);
        return byExercise.entrySet().stream()
                .map(e -> trophy("lift:" + e.getKey(), Group.LIFT, e.getKey(), e.getValue(), false))
                .sorted(Comparator.comparing((Trophy t) -> t.gold().on()).reversed())
                .toList();
    }

    private List<Trophy> runTrophies(UUID userId) {
        List<Run> all = runs.findAllByUserIdAndDeletedAtIsNullOrderByDistanceMetersDescPaceSecPerKmAsc(userId);
        List<Trophy> out = new ArrayList<>();
        for (int metres : new int[] {5000, 10000}) {
            List<Point> points = all.stream().filter(r -> r.getDistanceMeters() >= metres && r.getPaceSecPerKm() > 0)
                    .map(r -> {
                        int est = r.getPaceSecPerKm() * metres / 1000;
                        return new Point(r.getOccurredOn(), est, time(est) + " pace over " + km(r.getDistanceMeters()));
                    }).toList();
            Trophy t = trophy("run:" + metres, Group.RUN, "Fastest " + (metres / 1000) + "K", points, true);
            if (t != null) out.add(t);
        }
        List<Point> longest = all.stream()
                .map(r -> new Point(r.getOccurredOn(), r.getDistanceMeters() / 1000.0, km(r.getDistanceMeters())))
                .toList();
        Trophy t = trophy("run:longest", Group.RUN, "Longest run", longest, false);
        if (t != null) out.add(t);
        return out;
    }

    private List<Trophy> benchmarkTrophies(UUID userId) {
        List<Trophy> out = new ArrayList<>();
        benchmarks.history(userId).forEach((test, results) -> {
            List<Point> points = results.stream()
                    .map(r -> new Point(r.on(), r.value(), benchmarkText(test, r.value()))).toList();
            Trophy t = trophy("bench:" + test.key(), Group.BENCHMARK, test.title(), points, test.lowerIsBetter());
            if (t != null) out.add(t);
        });
        return out;
    }

    private static String benchmarkText(BenchmarkService.Test t, double v) {
        return switch (t.unit()) {
            case "time" -> time((int) v);
            case "kg" -> kg(v) + " × 5";
            case "reps" -> (int) v + " reps";
            default -> fmt(v) + " " + t.unit();
        };
    }

    static String time(int seconds) {
        int h = seconds / 3600;
        int m = (seconds % 3600) / 60;
        int s = seconds % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%d:%02d", m, s);
    }

    private static String kg(double v) {
        return fmt(Math.round(v * 2) / 2.0) + " kg";
    }

    private static String km(int metres) {
        return fmt(Math.round(metres / 100.0) / 10.0) + " km";
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}
