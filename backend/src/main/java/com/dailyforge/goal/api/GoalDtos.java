package com.dailyforge.goal.api;

import com.dailyforge.goal.domain.Goal;
import com.dailyforge.goal.domain.GoalCheckpoints;
import com.dailyforge.goal.domain.GoalKind;
import com.dailyforge.goal.domain.GoalNextStep;
import com.dailyforge.goal.domain.GoalPeriodType;
import com.dailyforge.goal.domain.GoalStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class GoalDtos {

    private GoalDtos() {}

    public record CreateGoalRequest(
            @NotBlank @Size(max = 120) String title,
            @Size(max = 500) String description,
            @NotNull GoalKind kind,
            @NotNull GoalPeriodType periodType,
            @NotNull LocalDate startDate,
            LocalDate targetDate,
            Integer rewardPoints,
            UUID habitId,
            UUID exerciseId,
            BigDecimal targetValue,
            @Size(max = 20) String unit,
            Goal.NutritionMetric nutritionMetric,
            @Size(max = 200) String why,
            Boolean yearGoal) {}

    /** What got in the way of a missed goal; null when it wasn't said. */
    public record EndingRequest(Goal.MissReason missReason) {}

    /** {@code missed}: its date passed without reaching the target. */
    public record CheckpointView(int quarter, LocalDate dueOn, BigDecimal target, LocalDate reachedOn, boolean missed) {}

    public record AdjustProgressRequest(@NotNull BigDecimal delta) {}

    public record ExtendGoalRequest(@NotNull LocalDate newEndDate) {}

    /** Every field optional: a PATCH changes only what it names. */
    public record UpdateGoalRequest(
            @Size(max = 120) String title,
            @Size(max = 500) String description,
            LocalDate targetDate,
            Integer rewardPoints,
            BigDecimal targetValue,
            @Size(max = 200) String why) {}

    /**
     * {@code startValue}: a weight goal's starting weight ({@code lowering} when the target
     * is below it). {@code reached}: a habit goal at its streak, waiting to be claimed.
     * {@code expectedValue}: where an even pace would be by today, null where pace means
     * nothing. {@code daysLeft}: counting today, so 1 on the last day.
     */
    public record GoalResponse(
            UUID id,
            String title,
            String description,
            GoalKind kind,
            GoalPeriodType periodType,
            LocalDate startDate,
            LocalDate endDate,
            int rewardPoints,
            GoalStatus status,
            UUID habitId,
            UUID exerciseId,
            BigDecimal targetValue,
            BigDecimal currentValue,
            double progressFraction,
            BigDecimal startValue,
            boolean lowering,
            boolean reached,
            String unit,
            Goal.NutritionMetric nutritionMetric,
            BigDecimal expectedValue,
            Integer daysLeft,
            /** What missing the deadline costs; 0 for none. */
            int missPenalty,
            String why,
            boolean yearGoal,
            /** False for a goal set ahead, before its first day. */
            boolean started,
            /** The day it was finished, or the deadline it missed. */
            LocalDate endedOn,
            boolean endingSeen,
            Goal.MissReason missReason,
            /** The target offered for the next goal once this one has ended; null for none. */
            BigDecimal nextTarget,
            List<CheckpointView> checkpoints) {

        /** Without the days a year goal's checkpoints were reached, for lists that don't show them. */
        public static GoalResponse of(Goal goal, LocalDate today) {
            return of(goal, today, Map.of());
        }

        /** {@code reached}: a year goal's quarters and the days they were reached. */
        public static GoalResponse of(Goal goal, LocalDate today, Map<Integer, LocalDate> reached) {
            return new GoalResponse(
                    goal.getId(),
                    goal.getTitle(),
                    goal.getDescription(),
                    goal.getKind(),
                    goal.getPeriodType(),
                    goal.getStartDate(),
                    goal.getEndDate(),
                    goal.getRewardPoints(),
                    goal.getStatus(),
                    goal.getHabitId(),
                    goal.getExerciseId(),
                    goal.getTargetValue(),
                    goal.getCurrentValue(),
                    goal.progressFraction(),
                    goal.getStartValue(),
                    goal.lowering(),
                    goal.getKind() == GoalKind.HABIT_ADHERENCE && goal.getReachedOn() != null,
                    goal.getUnit(),
                    goal.getNutritionMetric(),
                    goal.expectedValue(today),
                    goal.daysLeft(today),
                    goal.getMissPenalty(),
                    goal.getWhy(),
                    goal.isYearGoal(),
                    !goal.notStarted(today),
                    goal.getEndedOn(),
                    goal.isEndingSeen(),
                    goal.getMissReason(),
                    GoalNextStep.suggest(goal),
                    GoalCheckpoints.of(goal).stream()
                            .map(c -> new CheckpointView(c.quarter(), c.dueOn(), c.target(), reached.get(c.quarter()),
                                    reached.get(c.quarter()) == null && c.dueOn().isBefore(today)))
                            .toList());
        }
    }
}
