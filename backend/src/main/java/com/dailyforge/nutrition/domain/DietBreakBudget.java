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

    @Transactional(readOnly = true)
    public int budgetFor(UUID userId, LocalDate date, int savedBudget) {
        return breakOn(userId, date).map(Break::maintenanceKcal).orElse(savedBudget);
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
