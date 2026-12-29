package com.dailyforge.habit.domain;

import java.sql.Date;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** How many times a week a weekly habit asked for, week by week. */
@Component
public class HabitWeekTargets {

    private final JdbcTemplate jdbc;

    public HabitWeekTargets(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public static LocalDate monday(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** By the Monday each target starts on. */
    public TreeMap<LocalDate, Integer> of(UUID habitId) {
        TreeMap<LocalDate, Integer> out = new TreeMap<>();
        jdbc.query("SELECT from_week, times FROM habit_week_target WHERE habit_id = ?", rs -> {
            out.put(rs.getDate(1).toLocalDate(), rs.getInt(2));
        }, habitId);
        return out;
    }

    /** The target for one week: the last one set by then, or the first one ever. */
    public static int on(TreeMap<LocalDate, Integer> targets, LocalDate date) {
        var set = targets.floorEntry(monday(date));
        return set != null ? set.getValue() : targets.firstEntry().getValue();
    }

    /** From this Monday on. Replaces anything set for then or later. */
    void set(UUID habitId, LocalDate fromMonday, int times) {
        jdbc.update("DELETE FROM habit_week_target WHERE habit_id = ? AND from_week >= ?", habitId, Date.valueOf(fromMonday));
        jdbc.update("INSERT INTO habit_week_target (habit_id, from_week, times) VALUES (?, ?, ?)", habitId, Date.valueOf(fromMonday), times);
    }
}
