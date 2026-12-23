package com.dailyforge.workout.domain;

import java.util.UUID;

/** Reaches the package-private build step, for tests outside the package. */
public final class TestStarter {

    private TestStarter() {}

    public static WorkoutPlan give(StarterPlanService starter, UUID userId) {
        return starter.give(userId);
    }

    public static WorkoutPlan giveFourPlusTwo(StarterPlanService starter, UUID userId) {
        return starter.giveFourPlusTwo(userId);
    }

    public static WorkoutPlan giveHomeTwoDay(StarterPlanService starter, UUID userId) {
        return starter.giveHomeTwoDay(userId);
    }

    public static WorkoutPlan giveHomePpl(StarterPlanService starter, UUID userId) {
        return starter.giveHomePpl(userId);
    }

    public static int updateFourPlusTwo(StarterPlanService starter, UUID userId) {
        return starter.updateFourPlusTwo(userId);
    }
}
