package com.dailyforge.nutrition.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.nutrition.domain.NutritionHistoryService.Period;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NutritionHistoryGroupTest {

    /** A Thursday. */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);

    private static Map<LocalDate, Double> targets(LocalDate from, double each) {
        Map<LocalDate, Double> m = new HashMap<>();
        for (LocalDate d = from; !d.isAfter(TODAY); d = d.plusDays(1)) m.put(d, each);
        return m;
    }

    @Test
    void aWeekTotalsOnlyTheLoggedDaysAndTheirTargets() {
        LocalDate monday = LocalDate.of(2026, 11, 23);
        Map<LocalDate, Double> values = Map.of(
                monday, 2000.0, monday.plusDays(1), 2100.0, monday.plusDays(4), 1900.0, // last week: 3 days logged
                TODAY.minusDays(1), 2200.0);
        List<NutritionHistoryService.Point> points =
                NutritionHistoryService.group(values, targets(monday, 2250), Period.WEEK, monday, TODAY);
        assertThat(points).hasSize(2);
        assertThat(points.get(0).value()).isEqualTo(6000.0);
        assertThat(points.get(0).target()).isEqualTo(6750.0);
        assertThat(points.get(0).daysLogged()).isEqualTo(3);
        assertThat(points.get(0).days()).isEqualTo(7);
        // This week so far: Monday to Thursday.
        assertThat(points.get(1).days()).isEqualTo(4);
        assertThat(points.get(1).value()).isEqualTo(2200.0);
    }

    @Test
    void anEmptyDayIsAGapNotAZero() {
        LocalDate from = TODAY.minusDays(2);
        List<NutritionHistoryService.Point> points =
                NutritionHistoryService.group(Map.of(TODAY, 120.0), targets(from, 140), Period.DAY, from, TODAY);
        assertThat(points).hasSize(3);
        assertThat(points.get(0).value()).isNull();
        assertThat(points.get(0).target()).isNull();
        assertThat(points.get(2).value()).isEqualTo(120.0);
        assertThat(points.get(2).target()).isEqualTo(140.0);
    }

    @Test
    void monthsRunFirstToLast() {
        LocalDate from = LocalDate.of(2026, 11, 1);
        List<NutritionHistoryService.Point> points =
                NutritionHistoryService.group(Map.of(LocalDate.of(2026, 11, 30), 8000.0), targets(from, 8000), Period.MONTH, from, TODAY);
        assertThat(points).extracting(NutritionHistoryService.Point::end)
                .containsExactly(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 31));
        assertThat(points.get(1).days()).isEqualTo(3);
    }
}
