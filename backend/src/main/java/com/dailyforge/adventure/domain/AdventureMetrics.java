package com.dailyforge.adventure.domain;

import com.dailyforge.goal.domain.BenchmarkService;
import java.sql.Date;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The counts adventures are measured in, all over an inclusive date range. Read straight
 * from what each tracker already logged; nothing here is stored twice.
 */
@Component
public class AdventureMetrics {

    /** Metres an incline treadmill walk climbs a minute (about 12% at a brisk walk). */
    public static final int CLIMB_METRES_PER_MINUTE = 8;

    private static final String LEG_MUSCLES =
            "(LOWER(e.muscle_groups) LIKE '%quad%' OR LOWER(e.muscle_groups) LIKE '%glute%' "
                    + "OR LOWER(e.muscle_groups) LIKE '%hamstring%' OR LOWER(e.muscle_groups) LIKE '%calves%')";

    private final JdbcTemplate jdbc;
    private final BenchmarkService benchmarks;

    public AdventureMetrics(JdbcTemplate jdbc, BenchmarkService benchmarks) {
        this.jdbc = jdbc;
        this.benchmarks = benchmarks;
    }

    public int workoutDays(UUID userId, LocalDate from, LocalDate to) {
        return count("SELECT COUNT(DISTINCT sess.occurred_on) FROM workout_set s JOIN workout_session sess ON sess.id = s.session_id "
                + "WHERE sess.user_id = ? AND s.deleted_at IS NULL AND sess.occurred_on BETWEEN ? AND ?", userId, from, to);
    }

    public int legWorkoutDays(UUID userId, LocalDate from, LocalDate to) {
        return count("SELECT COUNT(DISTINCT sess.occurred_on) FROM workout_set s JOIN workout_session sess ON sess.id = s.session_id "
                + "JOIN exercise e ON e.id = s.exercise_id WHERE sess.user_id = ? AND s.deleted_at IS NULL "
                + "AND sess.occurred_on BETWEEN ? AND ? AND " + LEG_MUSCLES, userId, from, to);
    }

    /** Reps of exercises whose name contains the word, e.g. "squat". */
    public int repsOf(UUID userId, String nameContains, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Integer n = jdbc.queryForObject(
                "SELECT COALESCE(SUM(s.reps), 0) FROM workout_set s JOIN workout_session sess ON sess.id = s.session_id "
                        + "JOIN exercise e ON e.id = s.exercise_id WHERE sess.user_id = ? AND s.deleted_at IS NULL "
                        + "AND sess.occurred_on BETWEEN ? AND ? AND LOWER(e.name) LIKE ?",
                Integer.class, userId, Date.valueOf(from), Date.valueOf(to), "%" + nameContains.toLowerCase() + "%");
        return n == null ? 0 : n;
    }

    public double runKm(UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Long m = jdbc.queryForObject("SELECT COALESCE(SUM(distance_meters), 0) FROM run WHERE user_id = ? AND deleted_at IS NULL "
                + "AND occurred_on BETWEEN ? AND ?", Long.class, userId, Date.valueOf(from), Date.valueOf(to));
        return m == null ? 0 : m / 1000.0;
    }

    public double longestRunKm(UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Long m = jdbc.queryForObject("SELECT COALESCE(MAX(distance_meters), 0) FROM run WHERE user_id = ? AND deleted_at IS NULL "
                + "AND occurred_on BETWEEN ? AND ?", Long.class, userId, Date.valueOf(from), Date.valueOf(to));
        return m == null ? 0 : m / 1000.0;
    }

    public int steps(UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Long n = jdbc.queryForObject("SELECT COALESCE(SUM(steps), 0) FROM daily_steps WHERE user_id = ? AND occurred_on BETWEEN ? AND ?",
                Long.class, userId, Date.valueOf(from), Date.valueOf(to));
        return n == null ? 0 : n.intValue();
    }

    public int mobilitySessions(UUID userId, LocalDate from, LocalDate to) {
        return count("SELECT COUNT(*) FROM mobility_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ?", userId, from, to);
    }

    public int habitTicks(UUID userId, LocalDate from, LocalDate to) {
        return count("SELECT COUNT(*) FROM habit_log l JOIN habit h ON h.id = l.habit_id WHERE h.user_id = ? AND l.state = 'DONE' "
                + "AND l.occurred_on BETWEEN ? AND ?", userId, from, to);
    }

    /** The most days any single habit was done in the range. */
    public int bestHabitDays(UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Integer n = jdbc.query("SELECT COUNT(*) AS c FROM habit_log l JOIN habit h ON h.id = l.habit_id WHERE h.user_id = ? "
                        + "AND l.state = 'DONE' AND l.occurred_on BETWEEN ? AND ? GROUP BY l.habit_id ORDER BY c DESC",
                rs -> rs.next() ? rs.getInt(1) : 0, userId, Date.valueOf(from), Date.valueOf(to));
        return n == null ? 0 : n;
    }

    public int longestCurrentHabitStreak(UUID userId) {
        Integer n = jdbc.queryForObject("SELECT COALESCE(MAX(s.current_streak), 0) FROM habit_streak s JOIN habit h ON h.id = s.habit_id "
                + "WHERE h.user_id = ? AND h.archived_at IS NULL AND h.times_per_week IS NULL", Integer.class, userId);
        return n == null ? 0 : n;
    }

    public int journalDays(UUID userId, LocalDate from, LocalDate to) {
        return count("SELECT COUNT(*) FROM journal_entry WHERE user_id = ? AND first_written_on IS NOT NULL AND entry_date BETWEEN ? AND ?",
                userId, from, to);
    }

    /** Benchmark targets reached on or after a day. */
    public int benchmarkTargets(UUID userId, LocalDate from) {
        return (int) benchmarks.awards(userId).stream()
                .filter(a -> a.kind().equals("target") && !a.on().isBefore(from))
                .count();
    }

    /**
     * Metres climbed on the treadmill plus metres logged by hand. A set with incline and
     * distance climbs exactly that (distance x incline); without them, an exercise named
     * "incline" falls back to the minutes estimate.
     */
    public int climbMetres(UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Number treadmill = jdbc.queryForObject(
                "SELECT COALESCE(SUM(CASE WHEN s.incline_pct IS NOT NULL AND s.distance_km IS NOT NULL "
                        + "THEN s.distance_km * 10 * s.incline_pct "
                        + "WHEN LOWER(e.name) LIKE '%incline%' THEN s.reps * " + CLIMB_METRES_PER_MINUTE + " / 60.0 ELSE 0 END), 0) "
                        + "FROM workout_set s JOIN workout_session sess ON sess.id = s.session_id "
                        + "JOIN exercise e ON e.id = s.exercise_id WHERE sess.user_id = ? AND s.deleted_at IS NULL "
                        + "AND sess.occurred_on BETWEEN ? AND ? AND e.kind = 'CARDIO' "
                        + "AND (LOWER(e.name) LIKE '%incline%' OR LOWER(e.name) LIKE '%treadmill%')",
                Number.class, userId, Date.valueOf(from), Date.valueOf(to));
        Long manual = jdbc.queryForObject("SELECT COALESCE(SUM(metres), 0) FROM climb_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ?",
                Long.class, userId, Date.valueOf(from), Date.valueOf(to));
        long fromTreadmill = treadmill == null ? 0 : (long) Math.floor(treadmill.doubleValue());
        return (int) (fromTreadmill + (manual == null ? 0 : manual));
    }

    /** Kilograms moved on rep-counted strength sets: weight times reps. */
    public int volumeKg(UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Number kg = jdbc.queryForObject(
                "SELECT COALESCE(SUM(s.total_weight_kg * s.reps), 0) FROM workout_set s JOIN workout_session sess ON sess.id = s.session_id "
                        + "JOIN exercise e ON e.id = s.exercise_id WHERE sess.user_id = ? AND s.deleted_at IS NULL "
                        + "AND e.measure = 'REPS' AND sess.occurred_on BETWEEN ? AND ?",
                Number.class, userId, Date.valueOf(from), Date.valueOf(to));
        return kg == null ? 0 : (int) Math.round(kg.doubleValue());
    }

    /** Days a skill was practised. */
    public int skillDays(UUID userId, LocalDate from, LocalDate to) {
        return count("SELECT COUNT(DISTINCT occurred_on) FROM skill_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ?",
                userId, from, to);
    }

    /** Days the protein target paid its points (and wasn't taken back). */
    public int proteinTargetDays(UUID userId, LocalDate from, LocalDate to) {
        return count("SELECT COUNT(DISTINCT occurred_on) FROM points_entry WHERE user_id = ? AND rule_code = 'PROTEIN_TARGET' "
                + "AND amount > 0 AND reversed = FALSE AND reverses_id IS NULL AND occurred_on BETWEEN ? AND ?", userId, from, to);
    }

    /**
     * Days with movement: a workout set, a run, a mobility session, a skill practised or an
     * activity (a sport, a walk). Habits alone don't count (owner request 2026-12-21).
     */
    public java.util.Set<LocalDate> movementDays(UUID userId, LocalDate from, LocalDate to) {
        java.util.Set<LocalDate> days = new java.util.TreeSet<>();
        if (from.isAfter(to)) return days;
        Date f = Date.valueOf(from);
        Date t = Date.valueOf(to);
        jdbc.query("SELECT DISTINCT sess.occurred_on FROM workout_set s JOIN workout_session sess ON sess.id = s.session_id "
                        + "WHERE sess.user_id = ? AND s.deleted_at IS NULL AND sess.occurred_on BETWEEN ? AND ? "
                        + "UNION SELECT DISTINCT occurred_on FROM run WHERE user_id = ? AND deleted_at IS NULL AND occurred_on BETWEEN ? AND ? "
                        + "UNION SELECT DISTINCT occurred_on FROM mobility_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? "
                        + "UNION SELECT DISTINCT occurred_on FROM skill_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? "
                        + "UNION SELECT DISTINCT occurred_on FROM activity_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ?",
                rs -> {
                    days.add(rs.getDate(1).toLocalDate());
                },
                userId, f, t, userId, f, t, userId, f, t, userId, f, t, userId, f, t);
        return days;
    }

    /** Days with a full planned workout (every planned exercise done) or a run. */
    public java.util.Set<LocalDate> fullWorkoutOrRunDays(UUID userId, LocalDate from, LocalDate to) {
        java.util.Set<LocalDate> days = new java.util.TreeSet<>();
        if (from.isAfter(to)) return days;
        Date f = Date.valueOf(from);
        Date t = Date.valueOf(to);
        jdbc.query("SELECT DISTINCT occurred_on FROM workout_session WHERE user_id = ? AND completed_at IS NOT NULL "
                        + "AND occurred_on BETWEEN ? AND ? "
                        + "UNION SELECT DISTINCT occurred_on FROM run WHERE user_id = ? AND deleted_at IS NULL AND occurred_on BETWEEN ? AND ?",
                rs -> {
                    days.add(rs.getDate(1).toLocalDate());
                },
                userId, f, t, userId, f, t);
        return days;
    }

    private int count(String sql, UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Integer n = jdbc.queryForObject(sql, Integer.class, userId, Date.valueOf(from), Date.valueOf(to));
        return n == null ? 0 : n;
    }
}
