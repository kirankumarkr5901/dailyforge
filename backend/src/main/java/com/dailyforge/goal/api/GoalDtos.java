package com.dailyforge.goal.api;

import com.dailyforge.goal.domain.Goal;
import com.dailyforge.goal.domain.GoalKind;
import com.dailyforge.goal.domain.GoalPeriodType;
import com.dailyforge.goal.domain.GoalStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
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
            Goal.NutritionMetric nutritionMetric) {}

    public record AdjustProgressRequest(@NotNull BigDecimal delta) {}

    public record ExtendGoalRequest(@NotNull LocalDate newEndDate) {}

    /** Every field optional: a PATCH changes only what it names. */
    public record UpdateGoalRequest(
            @Size(max = 120) String title,
            @Size(max = 500) String description,
            LocalDate targetDate,
            Integer rewardPoints,
            BigDecimal targetValue) {}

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
            int missPenalty) {

        public static GoalResponse of(Goal goal, LocalDate today) {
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
                    goal.getMissPenalty());
        }
    }
}
