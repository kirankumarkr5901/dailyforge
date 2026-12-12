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
                + "WHERE h.user_id = ? AND h.archived_at IS NULL", Integer.class, userId);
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

    /** Incline treadmill walk minutes turned into metres, plus metres logged by hand. */
    public int climbMetres(UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Long seconds = jdbc.queryForObject(
                "SELECT COALESCE(SUM(s.reps), 0) FROM workout_set s JOIN workout_session sess ON sess.id = s.session_id "
                        + "JOIN exercise e ON e.id = s.exercise_id WHERE sess.user_id = ? AND s.deleted_at IS NULL "
                        + "AND sess.occurred_on BETWEEN ? AND ? AND LOWER(e.name) LIKE '%incline%' AND e.kind = 'CARDIO'",
                Long.class, userId, Date.valueOf(from), Date.valueOf(to));
        Long manual = jdbc.queryForObject("SELECT COALESCE(SUM(metres), 0) FROM climb_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ?",
                Long.class, userId, Date.valueOf(from), Date.valueOf(to));
        long fromTreadmill = (seconds == null ? 0 : seconds) * CLIMB_METRES_PER_MINUTE / 60;
        return (int) (fromTreadmill + (manual == null ? 0 : manual));
    }

    private int count(String sql, UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) return 0;
        Integer n = jdbc.queryForObject(sql, Integer.class, userId, Date.valueOf(from), Date.valueOf(to));
        return n == null ? 0 : n;
    }
}
