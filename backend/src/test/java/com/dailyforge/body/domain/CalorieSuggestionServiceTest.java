package com.dailyforge.body.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** BMR × 1.55, the goal's adjustment, to the nearest 10. */
class CalorieSuggestionServiceTest {

    @Test
    void bmrTimesModerateActivityPlusTheGoal() {
        // 1596 × 1.55 = 2473.8 -> 2474
        assertThat(CalorieSuggestionService.kcal(1596, BodyInsightService.Goal.MAINTAIN)).isEqualTo(2470);
        assertThat(CalorieSuggestionService.kcal(1596, BodyInsightService.Goal.LOSE_FAT)).isEqualTo(1970);
        assertThat(CalorieSuggestionService.kcal(1596, BodyInsightService.Goal.RECOMP)).isEqualTo(2220);
        assertThat(CalorieSuggestionService.kcal(1596, BodyInsightService.Goal.BUILD_MUSCLE)).isEqualTo(2720);
        assertThat(CalorieSuggestionService.kcal(1596, null)).isEqualTo(2470);
        assertThat(CalorieSuggestionService.kcal(500, BodyInsightService.Goal.LOSE_FAT)).isEqualTo(800);
    }
}
