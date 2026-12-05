package com.dailyforge.run.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class RunPlanWeeksTest {

    private static final LocalDate MON = LocalDate.of(2026, 12, 7);

    @Test
    void givenOnASaturdayTheBuildStartsTheNextMonday() {
        assertThat(RunPlanService.firstMondayFrom(LocalDate.of(2026, 12, 5))).isEqualTo(MON);
        assertThat(RunPlanService.firstMondayFrom(MON)).isEqualTo(MON);
    }

    @Test
    void beforeTheStartWeekOneIsShownAsComing() {
        var plan = RunPlanService.weekOf(MON, LocalDate.of(2026, 12, 5), d -> false);
        assertThat(plan.week()).isZero();
        assertThat(plan.thursday().date()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(plan.thursday().title()).isEqualTo("Tempo, 15 min");
        assertThat(plan.saturday().title()).isEqualTo("Long run, 10 km easy");
    }

    @Test
    void weekTwoIsIntervalsAndALoggedRunIsDone() {
        LocalDate thu = LocalDate.of(2026, 12, 17);
        var plan = RunPlanService.weekOf(MON, LocalDate.of(2026, 12, 18), d -> d.equals(thu));
        assertThat(plan.week()).isEqualTo(2);
        assertThat(plan.thursday().title()).isEqualTo("Intervals, 4 × 3 min");
        assertThat(plan.thursday().done()).isTrue();
        assertThat(plan.saturday().done()).isFalse();
    }

    @Test
    void weekSevenIsTheDeloadAndAfterWeekEightTheBuildIsDone() {
        var deload = RunPlanService.weekOf(MON, MON.plusWeeks(6).plusDays(2), d -> false);
        assertThat(deload.week()).isEqualTo(7);
        assertThat(deload.deload()).isTrue();
        var after = RunPlanService.weekOf(MON, MON.plusWeeks(10), d -> false);
        assertThat(after.finished()).isTrue();
        assertThat(after.thursday().date()).isEqualTo(MON.plusWeeks(10).plusDays(3));
    }
}
