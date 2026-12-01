package com.dailyforge.body.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The daily burn plus the goal's adjustment, to the nearest 10. */
class CalorieSuggestionServiceTest {

    @Test
    void burnPlusTheGoal() {
        assertThat(CalorieSuggestionService.kcal(2474, BodyInsightService.Goal.MAINTAIN)).isEqualTo(2470);
        assertThat(CalorieSuggestionService.kcal(2474, BodyInsightService.Goal.LOSE_FAT)).isEqualTo(1970);
        assertThat(CalorieSuggestionService.kcal(2474, BodyInsightService.Goal.RECOMP)).isEqualTo(2220);
        assertThat(CalorieSuggestionService.kcal(2474, BodyInsightService.Goal.BUILD_MUSCLE)).isEqualTo(2720);
        assertThat(CalorieSuggestionService.kcal(2474, null)).isEqualTo(2470);
        assertThat(CalorieSuggestionService.kcal(1000, BodyInsightService.Goal.LOSE_FAT)).isEqualTo(800);
    }
}
