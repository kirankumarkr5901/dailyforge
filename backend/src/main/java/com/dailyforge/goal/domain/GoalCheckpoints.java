package com.dailyforge.goal.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * A year goal's four quarterly checkpoints. When each is due and what it asks follow from
 * the goal (so editing the target moves them); only the ones reached are stored.
 */
@Component
public class GoalCheckpoints {

    public record Checkpoint(int quarter, LocalDate dueOn, BigDecimal target) {}

    private final JdbcTemplate jdbc;

    public GoalCheckpoints(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** An even quarter of the way each time, from where the goal started; none unless it is a year goal. */
    public static List<Checkpoint> of(Goal goal) {
        List<Checkpoint> all = new ArrayList<>();
        if (!goal.isYearGoal() || goal.getTargetValue() == null) {
            return all;
        }
        boolean weight = goal.getKind() == GoalKind.BODY_METRIC || goal.getKind() == GoalKind.EXERCISE_TARGET;
        BigDecimal start = weight && goal.getStartValue() != null ? goal.getStartValue() : BigDecimal.ZERO;
        BigDecimal way = goal.getTargetValue().subtract(start);
        for (int q = 1; q <= 4; q++) {
            BigDecimal target = start.add(way.multiply(BigDecimal.valueOf(q)).divide(BigDecimal.valueOf(4), 4, RoundingMode.HALF_UP));
            boolean measuredInDecimals = weight || goal.getKind() == GoalKind.RUN_DISTANCE;
            target = q == 4 ? goal.getTargetValue()
                    : measuredInDecimals ? target.setScale(1, RoundingMode.HALF_UP) : target.setScale(0, RoundingMode.CEILING);
            all.add(new Checkpoint(q, LocalDate.of(goal.getStartDate().getYear(), q * 3, 1).plusMonths(1).minusDays(1), target));
        }
        return all;
    }

    /** Quarter to the day it was reached. */
    public Map<Integer, LocalDate> reached(UUID goalId) {
        Map<Integer, LocalDate> days = new TreeMap<>();
        jdbc.query("SELECT quarter, reached_on FROM goal_checkpoint WHERE goal_id = ?",
                rs -> {
                    days.put(rs.getInt(1), rs.getDate(2).toLocalDate());
                },
                goalId);
        return days;
    }

    /** True for the one caller that recorded it: two reads at once must not both pay. */
    boolean mark(UUID goalId, int quarter, LocalDate on) {
        return jdbc.update("INSERT INTO goal_checkpoint (goal_id, quarter, reached_on) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                goalId, quarter, Date.valueOf(on)) == 1;
    }
}
