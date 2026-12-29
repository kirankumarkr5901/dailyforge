package com.dailyforge.habit.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.domain.IdentityService;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pausing habits for a holiday or an injury (owner decision 2026-12-29): free, for all habits or
 * one, up to 30 days. It starts today or later, so a day already missed still needs a streak
 * freeze. The streak maths read paused days through {@code FrozenDays}, exactly like frozen ones.
 */
@Service
public class HabitPauseService {

    static final int MAX_DAYS = 30;
    private static final int MAX_AHEAD_DAYS = 180;

    /** {@code habitId} and {@code habitName} are null when it covers every habit. */
    public record Pause(UUID id, UUID habitId, String habitName, LocalDate from, LocalDate to, boolean started) {}

    /** What is paused on one day. */
    public record Paused(boolean all, Set<UUID> habitIds) {
        public boolean covers(UUID habitId) {
            return all || habitIds.contains(habitId);
        }
    }

    private final JdbcTemplate jdbc;
    private final HabitService habits;
    private final IdentityService identity;

    public HabitPauseService(JdbcTemplate jdbc, HabitService habits, IdentityService identity) {
        this.jdbc = jdbc;
        this.habits = habits;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public Paused on(UUID userId, LocalDate date) {
        Set<UUID> ids = new HashSet<>();
        boolean[] all = {false};
        jdbc.query("SELECT habit_id FROM habit_pause WHERE user_id = ? AND from_date <= ? AND to_date >= ?", rs -> {
            UUID id = rs.getObject(1, UUID.class);
            if (id == null) {
                all[0] = true;
            } else {
                ids.add(id);
            }
        }, userId, Date.valueOf(date), Date.valueOf(date));
        return new Paused(all[0], ids);
    }

    /** Running and coming pauses, soonest first. */
    @Transactional(readOnly = true)
    public List<Pause> list(UUID userId) {
        LocalDate today = identity.today(userId);
        return jdbc.query(
                "SELECT p.id, p.habit_id, h.name, p.from_date, p.to_date FROM habit_pause p LEFT JOIN habit h ON h.id = p.habit_id "
                        + "WHERE p.user_id = ? AND p.to_date >= ? AND h.archived_at IS NULL ORDER BY p.from_date, p.created_at",
                (rs, i) -> {
                    LocalDate from = rs.getDate(4).toLocalDate();
                    return new Pause(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), from,
                            rs.getDate(5).toLocalDate(), !from.isAfter(today));
                },
                userId, Date.valueOf(today));
    }

    @Transactional
    public List<Pause> pause(UUID userId, UUID habitId, LocalDate from, LocalDate to) {
        LocalDate today = identity.today(userId);
        if (habitId != null && habits.requireOwned(habitId, userId).isArchived()) {
            throw ApiException.notFound("That habit");
        }
        if (from.isBefore(today)) {
            throw ApiException.outOfRange("from", "A pause starts today or later. A streak freeze can save a day you've missed.");
        }
        if (from.isAfter(today.plusDays(MAX_AHEAD_DAYS))) {
            throw ApiException.outOfRange("from", "Pick a start in the next 6 months.");
        }
        if (to.isBefore(from) || to.isAfter(from.plusDays(MAX_DAYS - 1L))) {
            throw ApiException.outOfRange("to", "A pause can last 1 to " + MAX_DAYS + " days.");
        }
        Integer overlapping = jdbc.queryForObject(
                "SELECT COUNT(*) FROM habit_pause WHERE user_id = ? AND from_date <= ? AND to_date >= ? AND (habit_id IS NULL OR habit_id = ?)",
                Integer.class, userId, Date.valueOf(to), Date.valueOf(from), habitId);
        if (overlapping != null && overlapping > 0) {
            throw ApiException.outOfRange("from", "Some of those days are already paused. End that pause first.");
        }
        jdbc.update("INSERT INTO habit_pause (id, user_id, habit_id, from_date, to_date, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), userId, habitId, Date.valueOf(from), Date.valueOf(to), Timestamp.from(Instant.now()));
        return list(userId);
    }

    /** Ends it from today on; days already paused stay paused. One that hasn't run yet is removed. */
    @Transactional
    public List<Pause> end(UUID userId, UUID id) {
        LocalDate today = identity.today(userId);
        int removed = jdbc.update("DELETE FROM habit_pause WHERE id = ? AND user_id = ? AND from_date >= ?", id, userId, Date.valueOf(today));
        if (removed == 0) {
            jdbc.update("UPDATE habit_pause SET to_date = ? WHERE id = ? AND user_id = ? AND to_date >= ?",
                    Date.valueOf(today.minusDays(1)), id, userId, Date.valueOf(today));
        }
        return list(userId);
    }
}
