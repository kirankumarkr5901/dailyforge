package com.dailyforge.body.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/** The daily burn: from activity, and learned from food and weight. No database. */
class EnergyServiceTest {

    private static final LocalDate START = LocalDate.of(2026, 11, 1);

    private static Map<LocalDate, Integer> everyDay(int value) {
        Map<LocalDate, Integer> m = new TreeMap<>();
        for (int i = 0; i < 28; i++) {
            m.put(START.plusDays(i), value);
        }
        return m;
    }

    /** One weigh-in every 4 days, changing by {@code kgPerWeek}. */
    private static Map<LocalDate, Double> weights(double start, double kgPerWeek) {
        Map<LocalDate, Double> m = new TreeMap<>();
        for (int i = 0; i < 28; i += 4) {
            m.put(START.plusDays(i), start + kgPerWeek * i / 7.0);
        }
        return m;
    }

    @Test
    void fromActivityAddsStepsWorkoutsAndRunsToRestingBurn() {
        // 6,500 steps a day, 20 sets x 20 sessions, 20 km run, at 75 kg; BMR 1,600.
        var e = EnergyService.compute(1600, EnergyService.BmrSource.SCALE, 75, everyDay(6500), 400, 20, 20,
                Map.of(), Map.of());
        assertThat(e.method()).isEqualTo(EnergyService.Method.ACTIVITY);
        assertThat(e.stepsKcal()).isEqualTo(169); // 4,500 above 2,000 x 0.0005 x 75
        assertThat(e.workoutKcal()).isEqualTo(161); // 400 x 0.15 x 75 / 28
        assertThat(e.runKcal()).isEqualTo(48); // 20 x 0.9 x 75 / 28
        assertThat(e.tdeeKcal()).isEqualTo(1920 + 169 + 161 + 48);
        assertThat(e.workoutSessionsPerWeek()).isEqualTo(5.0);
        assertThat(e.learnedNote()).contains("14 more days");
    }

    @Test
    void learnedFromFoodAndWeightOnceThereIsEnough() {
        // Eating 2,000 a day while losing 0.5 kg a week: 2,000 + 0.5 x 7,700 / 7 = 2,550 burned.
        var e = EnergyService.compute(1600, EnergyService.BmrSource.SCALE, 75, everyDay(6500), 400, 20, 20,
                everyDay(2000), weights(76, -0.5));
        assertThat(e.method()).isEqualTo(EnergyService.Method.LEARNED);
        assertThat(e.learnedTdeeKcal()).isBetween(2540, 2560);
        assertThat(e.tdeeKcal()).isEqualTo(e.learnedTdeeKcal());
        assertThat(e.weightKgPerWeek()).isEqualTo(-0.5);
    }

    @Test
    void partlyLoggedDaysAndNonsenseAreNotLearnedFrom() {
        // Days under 1,000 kcal are taken as not fully logged.
        var few = EnergyService.compute(1600, EnergyService.BmrSource.SCALE, 75, Map.of(), 0, 0, 0,
                everyDay(800), weights(76, -0.5));
        assertThat(few.method()).isEqualTo(EnergyService.Method.ACTIVITY);
        assertThat(few.loggedDays()).isZero();
        // 1,200 a day while gaining 1 kg a week would mean burning ~100: not believed.
        var odd = EnergyService.compute(1600, EnergyService.BmrSource.SCALE, 75, Map.of(), 0, 0, 0,
                everyDay(1200), weights(74, 1.0));
        assertThat(odd.method()).isEqualTo(EnergyService.Method.ACTIVITY);
        assertThat(odd.learnedNote()).contains("don't add up");
    }

    @Test
    void thePlanTurnsTheBudgetIntoAWeeklyChangeAndADate() {
        var e = EnergyService.compute(1600, EnergyService.BmrSource.SCALE, 74.55, Map.of(), 0, 0, 0,
                everyDay(1970), weights(76, -0.45));
        // Budget 500 under the burn: about 0.45 kg a week.
        var plan = BodyForecastService.plan(e, e.tdeeKcal() - 500, 21.9, 15.0, null, START.plusDays(28));
        assertThat(plan.kgPerWeek()).isEqualTo(-0.45);
        assertThat(plan.goalWeightKg()).isEqualTo(68.5); // lean 58.2 kg at 15 %
        assertThat(plan.reachBy()).isNotNull();
        // Eating above the burn never reaches a lower goal.
        assertThat(BodyForecastService.plan(e, e.tdeeKcal() + 300, 21.9, 15.0, null, START).reachBy()).isNull();
    }
}
