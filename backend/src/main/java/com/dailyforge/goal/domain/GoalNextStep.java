package com.dailyforge.goal.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** The target offered after a goal ends: a bit more after a finish, something reachable after a miss. */
public final class GoalNextStep {

    private static final BigDecimal PLATE = new BigDecimal("2.5");
    private static final int[] STREAKS = {7, 14, 21, 30, 66, 100, 180, 365};

    private GoalNextStep() {}

    /** Null where there is nothing sensible to suggest. The user can change it before saving. */
    public static BigDecimal suggest(Goal goal) {
        if (goal.getTargetValue() == null) {
            return null;
        }
        return switch (goal.getStatus()) {
            case COMPLETED -> afterFinish(goal);
            case FAILED -> afterMiss(goal);
            default -> null;
        };
    }

    private static BigDecimal afterFinish(Goal goal) {
        double target = goal.getTargetValue().doubleValue();
        return switch (goal.getKind()) {
            // The app never pushes for more weight change on its own.
            case BODY_METRIC -> null;
            case EXERCISE_TARGET -> {
                double best = Math.max(target, goal.getCurrentValue().doubleValue());
                yield plates(best * 1.05, RoundingMode.CEILING);
            }
            case HABIT_ADHERENCE -> {
                for (int s : STREAKS) {
                    if (s > target) yield BigDecimal.valueOf(s);
                }
                yield null;
            }
            case RUN_DISTANCE, CUSTOM -> whole(Math.ceil(target * 1.1));
            case STEP_DAYS, NUTRITION_DAYS, WORKOUT_DAYS -> {
                double next = Math.min(Math.ceil(target * 1.1), lengthDays(goal));
                yield next > target ? whole(next) : null;
            }
        };
    }

    /** About 10% above what was reached, never above the old target; half of it when nothing was. */
    private static BigDecimal afterMiss(Goal goal) {
        BigDecimal old = goal.getTargetValue();
        double target = old.doubleValue();
        double reached = goal.getCurrentValue().doubleValue();
        if (goal.getKind() == GoalKind.BODY_METRIC) {
            if (goal.getStartValue() == null || reached <= 0) {
                return null;
            }
            // The change managed, plus 10%, counted from today's weight.
            double start = goal.getStartValue().doubleValue();
            double direction = Math.signum(target - start);
            double managed = Math.max(0, (reached - start) * direction);
            double step = managed > 0 ? managed * 1.1 : Math.abs(target - start) / 2;
            double next = direction < 0 ? Math.max(target, reached - step) : Math.min(target, reached + step);
            return BigDecimal.valueOf(next).setScale(1, RoundingMode.HALF_UP);
        }
        if (goal.getKind() == GoalKind.EXERCISE_TARGET) {
            BigDecimal next = plates(reached > 0 ? reached * 1.1 : target / 2, RoundingMode.FLOOR);
            if (next.doubleValue() <= reached) {
                next = plates(reached, RoundingMode.FLOOR).add(PLATE);
            }
            return next.max(PLATE).min(old);
        }
        double next = reached > 0 ? Math.max(Math.round(reached * 1.1), Math.floor(reached) + 1) : Math.ceil(target / 2);
        return whole(next).min(old);
    }

    private static long lengthDays(Goal goal) {
        return goal.getEndDate() == null ? 365 : goal.getEndDate().toEpochDay() - goal.getStartDate().toEpochDay() + 1;
    }

    private static BigDecimal whole(double v) {
        return BigDecimal.valueOf(Math.max(1, (long) v));
    }

    private static BigDecimal plates(double kg, RoundingMode mode) {
        // Rounded to grams first, so 80 * 1.05 is 84 and not 84.00000000000001.
        return BigDecimal.valueOf(kg).setScale(3, RoundingMode.HALF_UP).divide(PLATE, 0, mode).multiply(PLATE);
    }
}
