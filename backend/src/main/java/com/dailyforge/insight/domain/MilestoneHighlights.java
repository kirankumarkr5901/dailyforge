package com.dailyforge.insight.domain;

import com.dailyforge.nutrition.domain.NutritionHistoryService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The recap's highlights and the areas it used to leave out (owner request): PRs, the
 * longest run, the longest habit streak, nutrition days on target, the weight change and
 * Forge 66 quests. Read-only, straight from what each tracker already logged.
 */
@Component
public class MilestoneHighlights {

    /** The longest stretch of consecutive done days for one habit inside the period. */
    public record Streak(String habit, int days) {}

    public record Figures(
            int prsSet,
            int longestRunMeters,
            Streak longestStreak,
            int foodLoggedDays,
            int caloriesOnTargetDays,
            int proteinOnTargetDays,
            BigDecimal weightStartKg,
            BigDecimal weightEndKg,
            int weighIns,
            int forgeQuestsDone,
            int forgeActiveDays) {}

    private final JdbcTemplate jdbc;
    private final NutritionHistoryService nutrition;

    public MilestoneHighlights(JdbcTemplate jdbc, NutritionHistoryService nutrition) {
        this.jdbc = jdbc;
        this.nutrition = nutrition;
    }

    public Figures figures(UUID userId, LocalDate from, LocalDate to) {
        int prs = count("""
                SELECT COUNT(*) FROM points_entry WHERE user_id = ? AND occurred_on BETWEEN ? AND ?
                AND rule_code = 'WORKOUT_PR' AND reversed = FALSE AND reverses_id IS NULL AND amount > 0""", userId, from, to);
        int longestRun = count(
                "SELECT COALESCE(MAX(distance_meters), 0) FROM run WHERE user_id = ? AND occurred_on BETWEEN ? AND ? AND deleted_at IS NULL",
                userId, from, to);
        NutritionHistoryService.DaysOnTarget food = nutrition.daysOnTarget(userId, from, to);
        List<BigDecimal> weights = jdbc.queryForList(
                "SELECT weight_kg FROM body_metric WHERE user_id = ? AND occurred_on BETWEEN ? AND ? ORDER BY occurred_on",
                BigDecimal.class, userId, from, to);
        int quests = count("""
                SELECT COUNT(*) FROM forge_quest WHERE user_id = ? AND quest_date BETWEEN ? AND ? AND completed_at IS NOT NULL""",
                userId, from, to);
        int forgeDays = count("""
                SELECT COUNT(DISTINCT quest_date) FROM forge_quest WHERE user_id = ? AND quest_date BETWEEN ? AND ?
                AND completed_at IS NOT NULL""", userId, from, to);
        return new Figures(prs, longestRun, longestStreak(userId, from, to), food.logged(), food.caloriesOnTarget(),
                food.proteinOnTarget(), weights.isEmpty() ? null : weights.get(0),
                weights.isEmpty() ? null : weights.get(weights.size() - 1), weights.size(), quests, forgeDays);
    }

    private Streak longestStreak(UUID userId, LocalDate from, LocalDate to) {
        record Done(UUID habit, String name, LocalDate on) {}
        List<Done> done = new ArrayList<>();
        jdbc.query("""
                SELECT h.id, h.name, l.occurred_on FROM habit_log l JOIN habit h ON h.id = l.habit_id
                WHERE h.user_id = ? AND l.occurred_on BETWEEN ? AND ? AND l.state = 'DONE'
                ORDER BY h.id, l.occurred_on""",
                rs -> {
                    done.add(new Done(rs.getObject(1, UUID.class), rs.getString(2), rs.getDate(3).toLocalDate()));
                }, userId, from, to);
        return longest(done.stream().map(d -> new Day(d.habit(), d.name(), d.on())).toList());
    }

    /** One habit's done day; the list comes sorted by habit, then date. */
    record Day(UUID habit, String name, LocalDate on) {}

    static Streak longest(List<Day> days) {
        Streak best = null;
        int run = 0;
        Day prev = null;
        for (Day d : days) {
            boolean continues = prev != null && prev.habit().equals(d.habit()) && prev.on().plusDays(1).equals(d.on());
            boolean same = prev != null && prev.habit().equals(d.habit()) && prev.on().equals(d.on());
            if (same) continue;
            run = continues ? run + 1 : 1;
            if (best == null || run > best.days()) best = new Streak(d.name(), run);
            prev = d;
        }
        return best;
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
