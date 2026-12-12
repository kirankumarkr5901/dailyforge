package com.dailyforge.spend;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.challenge.domain.ChallengeRun;
import com.dailyforge.habit.domain.HabitLogState;
import com.dailyforge.habit.domain.HabitStreakCalculator;
import com.dailyforge.habit.domain.ScheduleDays;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** A frozen day neither breaks nor extends a streak (points idea 3). */
class FrozenDaysMathTest {

    private static final LocalDate D1 = LocalDate.of(2026, 3, 9);

    @Test
    void aFrozenMissedDayKeepsAHabitStreak() {
        Map<LocalDate, HabitLogState> logs = Map.of(
                D1, HabitLogState.DONE, D1.plusDays(1), HabitLogState.DONE, D1.plusDays(3), HabitLogState.DONE);
        var unfrozen = HabitStreakCalculator.compute(ScheduleDays.EVERY_DAY, D1, D1.plusDays(3), logs);
        var frozen = HabitStreakCalculator.compute(ScheduleDays.EVERY_DAY, D1, D1.plusDays(3), logs, Set.of(D1.plusDays(2)));

        assertThat(unfrozen.currentStreak()).isEqualTo(1);
        assertThat(frozen.currentStreak()).isEqualTo(3);
        assertThat(frozen.missedDates()).isEmpty();
    }

    @Test
    void aFrozenDayDoesNotRestartAChallenge() {
        Set<LocalDate> done = Set.of(D1, D1.plusDays(1), D1.plusDays(3));
        var plain = ChallengeRun.settle(D1, D1.plusDays(3), done);
        var frozen = ChallengeRun.settle(D1, D1.plusDays(3), done, Set.of(D1.plusDays(2)));

        assertThat(plain.restarted()).isTrue();
        assertThat(frozen.restarted()).isFalse();
        assertThat(frozen.doneInARow()).isEqualTo(3);
    }
}
