package com.dailyforge.goal.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The even-pace line: only finished days count, and day counts come whole. */
class GoalPaceTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 1);

    private static Goal goal(GoalKind kind, String target) {
        return Goal.create(UUID.randomUUID(), "g", null, kind, GoalPeriodType.TARGET_DATE, START, START.plusDays(9), 10, null, null,
                new BigDecimal(target));
    }

    @Test
    void nothingIsExpectedOnTheFirstDay() {
        assertThat(goal(GoalKind.RUN_DISTANCE, "30").expectedValue(START)).isNull();
    }

    @Test
    void aDistanceGoalExpectsItsShareOfFinishedDays() {
        assertThat(goal(GoalKind.RUN_DISTANCE, "30").expectedValue(START.plusDays(3))).isEqualByComparingTo("9.0");
    }

    @Test
    void aDayCountGoalExpectsWholeDays() {
        assertThat(goal(GoalKind.WORKOUT_DAYS, "4").expectedValue(START.plusDays(4))).isEqualByComparingTo("1");
    }

    @Test
    void aWeightLossExpectsTheWeightToComeDownEvenly() {
        Goal g = goal(GoalKind.BODY_METRIC, "70");
        g.setExtras(new BigDecimal("80"), null, null);
        assertThat(g.lowering()).isTrue();
        assertThat(g.expectedValue(START.plusDays(5))).isEqualByComparingTo("75.0");
    }

    @Test
    void daysLeftCountsToday() {
        assertThat(goal(GoalKind.RUN_DISTANCE, "30").daysLeft(START.plusDays(9))).isEqualTo(1);
    }
}
