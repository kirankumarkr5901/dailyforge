package com.dailyforge.challenge;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.challenge.domain.ChallengeRun;
import com.dailyforge.challenge.domain.ExercisePlan;
import com.dailyforge.challenge.domain.ExercisePlan.Unit;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ExercisePlanTest {

    @Test
    void theTargetClimbsFromHalfToOneAndAHalfTimesTheTest() {
        assertThat(ExercisePlan.target(Unit.SECONDS, 60, 2)).isEqualTo(30);
        assertThat(ExercisePlan.target(Unit.SECONDS, 60, 16)).isEqualTo(60);
        assertThat(ExercisePlan.target(Unit.SECONDS, 60, 30)).isEqualTo(90);
        assertThat(ExercisePlan.target(Unit.REPS, 20, 2)).isEqualTo(10);
        assertThat(ExercisePlan.target(Unit.REPS, 20, 30)).isEqualTo(30);
        // Rounded to 5 s, never below 5 s or 1 rep; day 1 after a restart asks the day-2 amount.
        assertThat(ExercisePlan.target(Unit.SECONDS, 7, 2)).isEqualTo(5);
        assertThat(ExercisePlan.target(Unit.REPS, 1, 2)).isEqualTo(1);
        assertThat(ExercisePlan.target(Unit.SECONDS, 60, 1)).isEqualTo(30);
    }

    @Test
    void everySeventhDayIsRest() {
        assertThat(ExercisePlan.isRest(7)).isTrue();
        assertThat(ExercisePlan.isRest(28)).isTrue();
        assertThat(ExercisePlan.isRest(8)).isFalse();
    }

    @Test
    void restDaysCountAsDoneAndNeverRestartTheRun() {
        LocalDate start = LocalDate.of(2026, 5, 4);
        Set<LocalDate> done = new HashSet<>();
        for (int day = 1; day <= 8; day++) {
            if (day != 7) done.add(start.plusDays(day - 1));
        }
        var s = ChallengeRun.settle(start, start.plusDays(7), done, Set.of(), ExercisePlan.REST_EVERY);
        assertThat(s.restarted()).isFalse();
        assertThat(s.doneInARow()).isEqualTo(8);
        assertThat(s.dayNumber()).isEqualTo(8);

        // Without rest days the same gap restarts it.
        var plain = ChallengeRun.settle(start, start.plusDays(7), done, Set.of());
        assertThat(plain.restarted()).isTrue();
    }
}
