package com.dailyforge.reminder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.reminder.domain.Recurrence;
import com.dailyforge.reminder.domain.Recurrence.Kind;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** When reminders fall due. 6 Dec 2026 is a Sunday. */
class RecurrenceTest {

    private static final LocalDate SUN = LocalDate.of(2026, 12, 6);

    private static Recurrence days(int mask, int weeks) {
        return new Recurrence(Kind.DAYS, mask, weeks, null, null, null, null, null, SUN).validated();
    }

    private static Recurrence nth(int nth, int weekday) {
        return new Recurrence(Kind.MONTH_NTH, null, null, null, nth, weekday, null, null, LocalDate.of(2026, 1, 1)).validated();
    }

    @Test
    void weekdaysSkipTheWeekend() {
        Recurrence r = days(0b001_1111, 1);
        assertThat(r.occursOn(SUN.plusDays(1))).isTrue();
        assertThat(r.occursOn(SUN.plusDays(6))).isFalse();
        assertThat(r.describe()).isEqualTo("Every weekday");
    }

    @Test
    void everyOtherSundayCountsFromTheStartWeek() {
        Recurrence r = days(0b100_0000, 2);
        assertThat(r.occursOn(SUN)).isTrue();
        assertThat(r.occursOn(SUN.plusWeeks(1))).isFalse();
        assertThat(r.occursOn(SUN.plusWeeks(2))).isTrue();
        assertThat(r.occursOn(SUN.minusWeeks(2))).isFalse(); // before it started
        assertThat(r.nextAfter(SUN)).isEqualTo(SUN.plusWeeks(2));
        assertThat(r.describe()).isEqualTo("Every other Sunday");
    }

    @Test
    void theSecondWeekendIsItsSecondSaturdayAndStaysOnTimeOnSunday() {
        Recurrence r = nth(2, Recurrence.WEEKEND);
        LocalDate sat = LocalDate.of(2026, 12, 12);
        assertThat(r.occursOn(sat)).isTrue();
        assertThat(r.occursOn(LocalDate.of(2026, 12, 5))).isFalse();
        assertThat(r.onTime(sat, sat.plusDays(1))).isTrue();
        assertThat(r.onTime(sat, sat.plusDays(2))).isFalse();
        assertThat(r.describe()).isEqualTo("2nd weekend of every month");
    }

    @Test
    void aWeekendReminderIsPushedOnSaturdayAndAgainOnSundayForSaturday() {
        Recurrence r = nth(2, Recurrence.WEEKEND);
        LocalDate sat = LocalDate.of(2026, 12, 12);

        assertThat(r.pushDueOn(sat)).isEqualTo(sat);
        assertThat(r.pushDueOn(sat.plusDays(1))).isEqualTo(sat);
        assertThat(r.pushDueOn(sat.plusDays(2))).isNull();
        assertThat(r.pushDueOn(sat.minusDays(1))).isNull();
        // Any other kind is pushed only on its own day.
        Recurrence sunday = days(0b100_0000, 1);
        assertThat(sunday.pushDueOn(SUN)).isEqualTo(SUN);
        assertThat(sunday.pushDueOn(SUN.plusDays(1))).isNull();
    }

    /** Owner-reported: done on Saturday, "Every weekend" came back on Sunday. */
    @Test
    void everyWeekendIsDueOnceAndSundayIsStillOnTime() {
        Recurrence r = days(0b110_0000, 1);
        LocalDate sat = LocalDate.of(2026, 12, 12);
        LocalDate sunday = sat.plusDays(1);

        assertThat(r.dueBetween(sat, sunday)).isEmpty(); // done on Saturday: nothing on Sunday
        assertThat(r.dueBetween(SUN, sunday)).containsExactly(sat); // not done yet: still Saturday's
        assertThat(r.onTime(sat, sunday)).isTrue();
        assertThat(r.onTime(sat, sunday.plusDays(1))).isFalse();
        assertThat(r.pushDueOn(sunday)).isEqualTo(sat);
        assertThat(r.nextAfter(sat)).isEqualTo(sat.plusWeeks(1));
        assertThat(r.describe()).isEqualTo("Every weekend");
        // Started on a Sunday, that first Sunday still counts, for that day only.
        assertThat(r.occursOn(SUN)).isTrue();
        assertThat(r.onTime(SUN, SUN.plusDays(1))).isFalse();
        // Every day stays every day, and a weekend with another day keeps its days apart.
        assertThat(days(127, 1).dueBetween(sat, sunday)).containsExactly(sunday);
        assertThat(days(0b111_0000, 1).dueBetween(sat, sunday)).containsExactly(sunday);
    }

    @Test
    void theLastFridayIsTheFridayWithNoneAfterIt() {
        Recurrence r = nth(Recurrence.LAST, 5);
        assertThat(r.occursOn(LocalDate.of(2026, 12, 25))).isTrue();
        assertThat(r.occursOn(LocalDate.of(2026, 12, 18))).isFalse();
        assertThat(r.describe()).isEqualTo("Last Friday of every month");
    }

    @Test
    void the31stFallsOnTheLastDayOfShortMonths() {
        Recurrence r = new Recurrence(Kind.MONTH_DATE, null, null, 31, null, null, null, null, LocalDate.of(2026, 1, 1)).validated();
        assertThat(r.occursOn(LocalDate.of(2027, 2, 28))).isTrue();
        assertThat(r.occursOn(LocalDate.of(2026, 12, 31))).isTrue();
        assertThat(r.occursOn(LocalDate.of(2026, 12, 30))).isFalse();
    }

    @Test
    void yearlyAndOnceDates() {
        Recurrence yearly = new Recurrence(Kind.YEARLY, null, null, 14, null, null, 2, null, SUN).validated();
        assertThat(yearly.nextAfter(SUN)).isEqualTo(LocalDate.of(2027, 2, 14));
        assertThat(yearly.describe()).isEqualTo("Every year on 14 Feb");
        Recurrence once = new Recurrence(Kind.ONCE, null, null, null, null, null, null, SUN.plusDays(3), SUN).validated();
        assertThat(once.dueBetween(null, SUN.plusDays(10))).containsExactly(SUN.plusDays(3));
        assertThat(once.nextAfter(SUN.plusDays(3))).isNull();
    }

    @Test
    void missedOnesAfterTheLastHandledAreAllListed() {
        Recurrence r = days(0b100_0000, 1);
        assertThat(r.dueBetween(SUN, SUN.plusWeeks(2).plusDays(1))).containsExactly(SUN.plusWeeks(1), SUN.plusWeeks(2));
    }

    @Test
    void anIncompleteRuleIsRefused() {
        assertThatThrownBy(() -> new Recurrence(Kind.DAYS, 0, 1, null, null, null, null, null, SUN).validated())
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> new Recurrence(Kind.YEARLY, null, null, 30, null, null, 2, null, SUN).validated())
                .isInstanceOf(ApiException.class);
    }
}
