package com.dailyforge.nutrition;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.nutrition.domain.DietBreakService;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class DietBreakWeeksTest {

    private static final LocalDate THIS_MONDAY = LocalDate.of(2026, 11, 30);
    private static final int BURN = 2600;

    /** Fills {@code weeksAgo}'s week (1 = last week) with {@code days} days at {@code kcal}. */
    private static void week(Map<LocalDate, Integer> m, int weeksAgo, int days, int kcal) {
        LocalDate start = THIS_MONDAY.minusWeeks(weeksAgo);
        for (int d = 0; d < days; d++) {
            m.put(start.plusDays(d), kcal);
        }
    }

    private static int weeks(Map<LocalDate, Integer> intake, LocalDate lastBreakEnd) throws Exception {
        Method m = DietBreakService.class.getDeclaredMethod("cutWeeks", Map.class, int.class, LocalDate.class, LocalDate.class);
        m.setAccessible(true);
        return (int) m.invoke(null, intake, BURN, THIS_MONDAY, lastBreakEnd);
    }

    @Test
    void countsWeeksInARowBelowTheBurn() throws Exception {
        Map<LocalDate, Integer> m = new TreeMap<>();
        for (int w = 1; w <= 11; w++) week(m, w, 6, 2000);
        week(m, 12, 6, 2700); // maintenance before the cut
        assertThat(weeks(m, null)).isEqualTo(11);
    }

    @Test
    void aWeekNearTheBurnEndsTheRunAndSparseWeeksAreSkipped() throws Exception {
        Map<LocalDate, Integer> m = new TreeMap<>();
        week(m, 1, 6, 2000);
        week(m, 2, 2, 2000); // only 2 days logged: skipped
        week(m, 3, 6, 2000);
        week(m, 4, 6, 2500); // within 200 of the burn: not cutting
        week(m, 5, 6, 2000);
        assertThat(weeks(m, null)).isEqualTo(2);
    }

    @Test
    void aDietBreakStartsTheCountAgain() throws Exception {
        Map<LocalDate, Integer> m = new TreeMap<>();
        for (int w = 1; w <= 12; w++) week(m, w, 6, 2000);
        assertThat(weeks(m, THIS_MONDAY.minusWeeks(4).plusDays(6))).isEqualTo(3);
    }
}
