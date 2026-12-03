package com.dailyforge.run;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.run.domain.Run;
import com.dailyforge.run.domain.RunLoad;
import com.dailyforge.run.domain.RunType;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RunLoadTest {

    private static final UUID USER = UUID.randomUUID();
    /** A Thursday; its week starts Monday 2026-11-30. */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    private static Run run(LocalDate on, int metres, Integer effort) {
        return Run.log(USER, on, metres, metres * 6 / 10, RunType.TEMPO, null, effort);
    }

    @Test
    void moreThanTenPercentOverLastWeekWarns() {
        var load = RunLoad.compute(List.of(
                run(LocalDate.of(2026, 11, 24), 20_000, 2),
                run(LocalDate.of(2026, 12, 1), 12_000, 2),
                run(LocalDate.of(2026, 12, 3), 11_000, 4)), TODAY);
        assertThat(load.lastWeekMetres()).isEqualTo(20_000);
        assertThat(load.thisWeekMetres()).isEqualTo(23_000);
        assertThat(load.changePercent()).isEqualTo(15);
        assertThat(load.warning()).isTrue();
        assertThat(load.capMetres()).isEqualTo(22_000);
        assertThat(load.weeks()).hasSize(8);
        assertThat(load.weeks().get(7).weekStart()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void withinTenPercentOrSmallWeeksDoNotWarn() {
        var within = RunLoad.compute(List.of(
                run(LocalDate.of(2026, 11, 24), 20_000, 2), run(LocalDate.of(2026, 12, 1), 21_500, 2)), TODAY);
        assertThat(within.warning()).isFalse();

        var small = RunLoad.compute(List.of(
                run(LocalDate.of(2026, 11, 24), 3_000, 2), run(LocalDate.of(2026, 12, 1), 6_000, 2)), TODAY);
        assertThat(small.changePercent()).isEqualTo(100);
        assertThat(small.warning()).isFalse();

        var afterABreak = RunLoad.compute(List.of(run(LocalDate.of(2026, 12, 1), 15_000, 2)), TODAY);
        assertThat(afterABreak.changePercent()).isNull();
        assertThat(afterABreak.warning()).isFalse();
    }

    @Test
    void easyShareCountsOnlyRatedRunsInTheLastFourWeeks() {
        var load = RunLoad.compute(List.of(
                run(LocalDate.of(2026, 10, 20), 50_000, 5), // older than 4 weeks: ignored
                run(LocalDate.of(2026, 11, 10), 8_000, 1),
                run(LocalDate.of(2026, 11, 17), 8_000, 2),
                run(LocalDate.of(2026, 11, 24), 4_000, 4),
                run(LocalDate.of(2026, 12, 1), 5_000, null)), TODAY);
        assertThat(load.easyPercent()).isEqualTo(80);
        assertThat(load.unratedRuns()).isEqualTo(1);
    }

    @Test
    void nothingRatedMeansNoEasyShare() {
        var load = RunLoad.compute(List.of(run(LocalDate.of(2026, 12, 1), 5_000, null)), TODAY);
        assertThat(load.easyPercent()).isNull();
    }
}
