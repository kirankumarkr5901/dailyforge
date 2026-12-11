package com.dailyforge.goal.domain;

/** Spec §8.6. */
public enum GoalKind {
    HABIT_ADHERENCE,
    EXERCISE_TARGET,
    RUN_DISTANCE,
    BODY_METRIC,
    CUSTOM,
    /** Days the step target was reached. */
    STEP_DAYS,
    /** Days the protein target was reached, or the calorie budget kept (see Goal.NutritionMetric). */
    NUTRITION_DAYS,
    /** Days with at least one workout set logged. */
    WORKOUT_DAYS
}
