package com.dailyforge.workout;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.workout.domain.StallDetector;
import com.dailyforge.workout.domain.StallDetector.DatedSet;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class StallDetectorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    private static DatedSet set(int daysAgo, String kg, int amount) {
        return new DatedSet(TODAY.minusDays(daysAgo), new BigDecimal(kg), amount);
    }

    @Test
    void fourWeeksWithoutBeatingTheWeeksBeforeIsAStall() {
        assertThat(StallDetector.stalled(List.of(
                set(2, "60", 8), set(16, "60", 8), set(40, "60", 8)), TODAY)).isTrue();
    }

    @Test
    void moreWeightOrMoreRepsIsProgress() {
        assertThat(StallDetector.stalled(List.of(
                set(2, "62.5", 6), set(16, "60", 8), set(40, "60", 8)), TODAY)).isFalse();
        assertThat(StallDetector.stalled(List.of(
                set(2, "60", 9), set(16, "60", 8), set(40, "60", 8)), TODAY)).isFalse();
    }

    @Test
    void oneSessionOrNothingToCompareIsNotAStall() {
        assertThat(StallDetector.stalled(List.of(set(2, "60", 8), set(40, "60", 8)), TODAY)).isFalse();
        // Back after a break: nothing in the 4 weeks before the window.
        assertThat(StallDetector.stalled(List.of(set(2, "60", 8), set(16, "60", 8), set(70, "80", 8)), TODAY)).isFalse();
    }
}
