package com.dailyforge.body.domain;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A calorie budget from the smart scale's BMR (owner request): BMR × 1.55 for training
 * 3-5 days a week, then the Body goal's adjustment. Only suggested; the budget changes
 * when the user says so on Nutrition.
 */
@Service
public class CalorieSuggestionService {

    /** "Moderate": training 3-5 days a week (owner decision). */
    public static final double ACTIVITY = 1.55;

    public record Suggestion(
            int bmrKcal, LocalDate readingDate, double activity, BodyInsightService.Goal goal, int adjustment, int kcal) {}

    private final ScaleReadingService readings;
    private final BodyInsightService insights;

    public CalorieSuggestionService(ScaleReadingService readings, BodyInsightService insights) {
        this.readings = readings;
        this.insights = insights;
    }

    /** Null when no reading has a BMR yet. */
    @Transactional(readOnly = true)
    public Suggestion suggest(UUID userId) {
        ScaleReadingService.Reading latest = readings.list(userId, 60).stream()
                .filter(r -> r.bmrKcal() != null)
                .findFirst()
                .orElse(null);
        if (latest == null) {
            return null;
        }
        BodyInsightService.Goal goal = insights.profile(userId).goal();
        int adjustment = adjustment(goal);
        return new Suggestion(latest.bmrKcal(), latest.date(), ACTIVITY, goal, adjustment, kcal(latest.bmrKcal(), goal));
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
    static int kcal(int bmr, BodyInsightService.Goal goal) {
        long raw = Math.round(bmr * ACTIVITY) + adjustment(goal);
        long rounded = Math.round(raw / 10.0) * 10;
        return (int) Math.max(800, Math.min(6000, rounded));
    }
}
