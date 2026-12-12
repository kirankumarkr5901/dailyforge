package com.dailyforge.push.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Habits idea 7: the daily push names the open habits. */
class NamedHabitsTest {

    @Test
    void upToThreeAreNamedThenTheRestAreCounted() {
        assertThat(DailyReminderService.namedHabits(List.of("Read", "Stretch"))).containsExactly("Read", "Stretch");
        assertThat(DailyReminderService.namedHabits(List.of("A", "B", "C"))).containsExactly("A", "B", "C");
        assertThat(DailyReminderService.namedHabits(List.of("A", "B", "C", "D", "E"))).containsExactly("A", "B", "3 more habits");
    }
}
