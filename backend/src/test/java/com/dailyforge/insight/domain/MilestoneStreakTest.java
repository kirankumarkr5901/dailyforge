package com.dailyforge.insight.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MilestoneStreakTest {

    private static final LocalDate D = LocalDate.of(2026, 11, 1);
    private static final UUID READ = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID WALK = UUID.fromString("00000000-0000-0000-0000-000000000002");

    private static MilestoneHighlights.Day day(UUID habit, String name, int offset) {
        return new MilestoneHighlights.Day(habit, name, D.plusDays(offset));
    }

    @Test
    void theLongestUnbrokenRunOfAnyHabitWins() {
        var streak = MilestoneHighlights.longest(List.of(
                day(READ, "Read", 0), day(READ, "Read", 1), day(READ, "Read", 3),
                day(WALK, "Walk", 0), day(WALK, "Walk", 1), day(WALK, "Walk", 2)));
        assertThat(streak.habit()).isEqualTo("Walk");
        assertThat(streak.days()).isEqualTo(3);
    }

    @Test
    void aGapBreaksTheStreakAndNoTicksMeansNone() {
        var streak = MilestoneHighlights.longest(List.of(day(READ, "Read", 0), day(READ, "Read", 2)));
        assertThat(streak.days()).isEqualTo(1);
        assertThat(MilestoneHighlights.longest(List.of())).isNull();
    }
}
