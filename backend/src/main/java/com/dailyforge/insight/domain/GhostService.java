package com.dailyforge.insight.domain;

import com.dailyforge.adventure.domain.AdventureMetrics;
import com.dailyforge.identity.domain.IdentityService;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The ghost of last month (owner request 2026-12-21): this month so far against last month up to
 * the same day, on four numbers. Read only; nothing is stored or paid.
 */
@Service
public class GhostService {

    public record Line(String key, String label, String unit, double now, double then) {}

    /** {@code day} is how many days of each month are compared. */
    public record Ghost(LocalDate monthStart, LocalDate lastMonthStart, int day, List<Line> lines, int ahead) {}

    private final JdbcTemplate jdbc;
    private final AdventureMetrics metrics;
    private final IdentityService identity;

    public GhostService(JdbcTemplate jdbc, AdventureMetrics metrics, IdentityService identity) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public Ghost ghost(UUID userId) {
        return ghost(userId, identity.today(userId));
    }

    Ghost ghost(UUID userId, LocalDate today) {
        LocalDate start = today.withDayOfMonth(1);
        LocalDate lastStart = start.minusMonths(1);
        int day = today.getDayOfMonth();
        // The 31st is compared with the whole of a shorter month.
        LocalDate lastEnd = lastStart.plusDays(Math.min(day, lastStart.lengthOfMonth()) - 1);
        List<Line> lines = List.of(
                new Line("activeDays", "Active days", "", activeDays(userId, start, today), activeDays(userId, lastStart, lastEnd)),
                new Line("workouts", "Workouts", "", metrics.workoutDays(userId, start, today),
                        metrics.workoutDays(userId, lastStart, lastEnd)),
                new Line("runKm", "Run distance", "km", round1(metrics.runKm(userId, start, today)),
                        round1(metrics.runKm(userId, lastStart, lastEnd))),
                new Line("points", "Points earned", "pts", pointsEarned(userId, start, today), pointsEarned(userId, lastStart, lastEnd)));
        int ahead = (int) lines.stream().filter(l -> l.now() > l.then()).count();
        return new Ghost(start, lastStart, day, lines, ahead);
    }

    /** Days on which anything earned points, as the ember counts them. */
    private int activeDays(UUID userId, LocalDate from, LocalDate to) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT occurred_on) FROM points_entry WHERE user_id = ? AND amount > 0 AND reversed = FALSE "
                        + "AND category NOT IN ('REWARD', 'ADJUSTMENT') AND occurred_on BETWEEN ? AND ?",
                Integer.class, userId, Date.valueOf(from), Date.valueOf(to));
        return n == null ? 0 : n;
    }

    /** Points earned; spending and adjustments don't count. */
    private int pointsEarned(UUID userId, LocalDate from, LocalDate to) {
        Number n = jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ? AND amount > 0 AND reversed = FALSE "
                        + "AND reverses_id IS NULL AND category NOT IN ('REWARD', 'ADJUSTMENT') AND occurred_on BETWEEN ? AND ?",
                Number.class, userId, Date.valueOf(from), Date.valueOf(to));
        return n == null ? 0 : n.intValue();
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
