package com.dailyforge.nutrition.domain;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The calorie budget for one day: a diet break's maintenance figure while one covers
 * the day, otherwise the saved budget. Database only, so the points calculators can use
 * it without pulling in the energy estimate (see {@link DietBreakService}).
 */
@Component
public class DietBreakBudget {

    public record Break(LocalDate startsOn, LocalDate endsOn, int maintenanceKcal) {}

    private final JdbcTemplate jdbc;

    public DietBreakBudget(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Plus a treat meal's extra calories on the day one was used (see TreatMealService). */
    @Transactional(readOnly = true)
    public int budgetFor(UUID userId, LocalDate date, int savedBudget) {
        return breakOn(userId, date).map(Break::maintenanceKcal).orElse(savedBudget) + treatExtra(userId, date);
    }

    @Transactional(readOnly = true)
    public int treatExtra(UUID userId, LocalDate date) {
        // SUM is a BIGINT on PostgreSQL: read as a Number, never as an Integer (that read
        // passes on H2 and fails in production; owner-reported, 2026-12-19).
        Number extra = jdbc.queryForObject(
                "SELECT COALESCE(SUM(extra_kcal), 0) FROM treat_meal WHERE user_id = ? AND used_on = ?",
                Number.class, userId, java.sql.Date.valueOf(date));
        return extra == null ? 0 : extra.intValue();
    }

    @Transactional(readOnly = true)
    public Optional<Break> breakOn(UUID userId, LocalDate date) {
        return jdbc.query(
                        "SELECT starts_on, ends_on, maintenance_kcal FROM diet_break "
                                + "WHERE user_id = ? AND starts_on <= ? AND ends_on >= ? ORDER BY starts_on DESC LIMIT 1",
                        (rs, i) -> new Break(rs.getDate(1).toLocalDate(), rs.getDate(2).toLocalDate(), rs.getInt(3)),
                        userId, date, date)
                .stream()
                .findFirst();
    }
}
