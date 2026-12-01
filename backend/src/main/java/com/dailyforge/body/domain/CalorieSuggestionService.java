package com.dailyforge.body.domain;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A calorie budget from what the user actually burns (owner request): the daily burn
 * from {@link EnergyService} (learned from food and weight once there's enough of both,
 * otherwise from BMR plus logged steps, workouts and runs), then the Body goal's
 * adjustment. Only suggested; the budget changes when the user says so on Nutrition.
 */
@Service
public class CalorieSuggestionService {

    public record Suggestion(
            int kcal, BodyInsightService.Goal goal, int adjustment, EnergyService.Energy energy) {}

    private final EnergyService energy;
    private final BodyInsightService insights;

    public CalorieSuggestionService(EnergyService energy, BodyInsightService insights) {
        this.energy = energy;
        this.insights = insights;
    }

    /** Null until there's a weight to work from. */
    @Transactional(readOnly = true)
    public Suggestion suggest(UUID userId) {
        EnergyService.Energy e = energy.estimate(userId);
        if (e == null) {
            return null;
        }
        BodyInsightService.Goal goal = insights.profile(userId).goal();
        return new Suggestion(kcal(e.tdeeKcal(), goal), goal, adjustment(goal), e);
    }

    /** Standard adjustments (owner decision): lose fat −500, recomp −250, build +250. */
    static int adjustment(BodyInsightService.Goal goal) {
        if (goal == null) {
            return 0;
        }
        return switch (goal) {
            case LOSE_FAT -> -500;
            case RECOMP -> -250;
            case BUILD_MUSCLE -> 250;
            case MAINTAIN -> 0;
        };
    }

    /** Rounded to the nearest 10 and kept inside the budget's own limits (800–6000). */
    static int kcal(int tdee, BodyInsightService.Goal goal) {
        long rounded = Math.round((tdee + adjustment(goal)) / 10.0) * 10;
        return (int) Math.max(800, Math.min(6000, rounded));
    }
}
