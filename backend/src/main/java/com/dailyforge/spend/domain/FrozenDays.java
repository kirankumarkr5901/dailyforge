package com.dailyforge.spend.domain;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Reads the days a streak was frozen on (points idea 3). A frozen day neither extends
 * nor breaks a streak: the streak maths skip it as if it were not scheduled. Kept apart
 * from {@link StreakFreezeService} so the habit and Forge modules can read it without
 * depending on the service that sells freezes (which depends on them).
 */
@Component
public class FrozenDays {

    private final JdbcTemplate jdbc;

    public FrozenDays(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Days one habit (or the challenge built on it) was frozen or paused: the streak passes over both. */
    public Set<LocalDate> forHabit(UUID habitId) {
        Set<LocalDate> days = new HashSet<>(jdbc.query(
                "SELECT frozen_on FROM streak_freeze WHERE kind = 'HABIT' AND target_id = ?",
                (rs, i) -> rs.getDate(1).toLocalDate(),
                habitId));
        jdbc.query("SELECT p.from_date, p.to_date FROM habit_pause p JOIN habit h ON h.user_id = p.user_id "
                + "WHERE h.id = ? AND (p.habit_id IS NULL OR p.habit_id = h.id)", rs -> {
            rs.getDate(1).toLocalDate().datesUntil(rs.getDate(2).toLocalDate().plusDays(1)).forEach(days::add);
        }, habitId);
        return days;
    }

    /** Days the user's Forge 66 streak was frozen. */
    public Set<LocalDate> forForge(UUID userId) {
        return new HashSet<>(jdbc.query(
                "SELECT frozen_on FROM streak_freeze WHERE kind = 'FORGE' AND user_id = ?",
                (rs, i) -> rs.getDate(1).toLocalDate(),
                userId));
    }
}
