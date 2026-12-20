package com.dailyforge.reminder.domain;

import com.dailyforge.common.error.ApiException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * When a reminder falls due. One of five kinds:
 *
 * <ul>
 *   <li>{@code DAYS}: chosen weekdays ({@code daysMask}, bit 0 = Monday), every
 *       {@code everyWeeks} weeks counted from the week of {@code start}. Saturday and Sunday
 *       alone are one weekend, due once (owner-reported: done on Saturday, it came back on
 *       Sunday).
 *   <li>{@code MONTH_DATE}: day {@code monthDay} of every month (the 31st falls on the last
 *       day of shorter months).
 *   <li>{@code MONTH_NTH}: the {@code nth} (1-4, or 5 for "last") {@code weekday} (1 = Monday
 *       ... 7 = Sunday) of the month, or with weekday 0 the nth weekend: due on that Saturday
 *       and still on time on the Sunday after it.
 *   <li>{@code YEARLY}: {@code monthDay} of month {@code yearMonth} every year (29 Feb falls on
 *       the 28th in other years).
 *   <li>{@code ONCE}: just {@code onDate}.
 * </ul>
 *
 * Nothing is due before {@code start}. Pure and clock-free, so it's easy to test.
 */
public record Recurrence(
        Kind kind,
        Integer daysMask,
        Integer everyWeeks,
        Integer monthDay,
        Integer nth,
        Integer weekday,
        Integer yearMonth,
        LocalDate onDate,
        LocalDate start) {

    public enum Kind { DAYS, MONTH_DATE, MONTH_NTH, YEARLY, ONCE }

    public static final int LAST = 5;
    public static final int WEEKEND = 0;
    /** {@code daysMask} for Saturday and Sunday, and no other day. */
    static final int WEEKEND_DAYS = 0b110_0000;
    /** How far back a missed reminder is looked for, and how far ahead the next one. */
    static final int LOOK_BACK_DAYS = 400;
    static final int LOOK_AHEAD_DAYS = 800;

    /** Refuses a rule that's incomplete or out of range, with a message for the form. */
    public Recurrence validated() {
        if (kind == null) throw ApiException.outOfRange("kind", "Pick how often it repeats.");
        if (start == null) throw ApiException.outOfRange("startDate", "Pick a start date.");
        switch (kind) {
            case DAYS -> {
                if (daysMask == null || daysMask < 1 || daysMask > 127) {
                    throw ApiException.outOfRange("daysMask", "Pick at least one day.");
                }
                if (everyWeeks == null || everyWeeks < 1 || everyWeeks > 4) {
                    throw ApiException.outOfRange("everyWeeks", "Repeat every 1 to 4 weeks.");
                }
            }
            case MONTH_DATE -> {
                if (monthDay == null || monthDay < 1 || monthDay > 31) {
                    throw ApiException.outOfRange("monthDay", "Pick a day from 1 to 31.");
                }
            }
            case MONTH_NTH -> {
                if (nth == null || nth < 1 || nth > LAST) throw ApiException.outOfRange("nth", "Pick 1st to 4th, or last.");
                if (weekday == null || weekday < WEEKEND || weekday > 7) {
                    throw ApiException.outOfRange("weekday", "Pick a day of the week, or the weekend.");
                }
            }
            case YEARLY -> {
                if (yearMonth == null || yearMonth < 1 || yearMonth > 12) throw ApiException.outOfRange("yearMonth", "Pick a month.");
                if (monthDay == null || monthDay < 1 || monthDay > Month.of(yearMonth).maxLength()) {
                    throw ApiException.outOfRange("monthDay", "That month doesn't have that day.");
                }
            }
            case ONCE -> {
                if (onDate == null) throw ApiException.outOfRange("onDate", "Pick the date.");
            }
        }
        return this;
    }

    /** Whether it falls due on {@code date}. */
    public boolean occursOn(LocalDate date) {
        if (date.isBefore(start)) return false;
        return switch (kind) {
            // A weekend is due on its Saturday; on the Sunday only if it started that day.
            case DAYS -> (daysMask & (1 << (date.getDayOfWeek().getValue() - 1))) != 0
                    && !(isWeekend() && date.getDayOfWeek() == DayOfWeek.SUNDAY && date.isAfter(start))
                    && ChronoUnit.WEEKS.between(monday(start), monday(date)) % everyWeeks == 0;
            case MONTH_DATE -> date.getDayOfMonth() == Math.min(monthDay, date.lengthOfMonth());
            case MONTH_NTH -> {
                DayOfWeek day = weekday == WEEKEND ? DayOfWeek.SATURDAY : DayOfWeek.of(weekday);
                yield date.getDayOfWeek() == day
                        && (nth == LAST
                                ? date.plusWeeks(1).getMonth() != date.getMonth()
                                : (date.getDayOfMonth() - 1) / 7 + 1 == nth);
            }
            case YEARLY -> date.getMonthValue() == yearMonth && date.getDayOfMonth() == Math.min(monthDay, date.lengthOfMonth());
            case ONCE -> date.equals(onDate);
        };
    }

    /** Whether it's for a whole weekend: done on either day, it's done. */
    private boolean isWeekend() {
        return switch (kind) {
            case DAYS -> daysMask == WEEKEND_DAYS;
            case MONTH_NTH -> weekday == WEEKEND;
            default -> false;
        };
    }

    /** Whether something due on {@code due} is still on time on {@code date}. */
    public boolean onTime(LocalDate due, LocalDate date) {
        boolean twoDays = isWeekend() && due.getDayOfWeek() == DayOfWeek.SATURDAY;
        return !date.isAfter(twoDays ? due.plusDays(1) : due);
    }

    /**
     * The due date a push on {@code date} is for: {@code date} itself when it falls due
     * then, the Saturday when {@code date} is the Sunday of a weekend reminder (a second
     * nudge if Saturday's is still open, owner request), else null.
     */
    public LocalDate pushDueOn(LocalDate date) {
        if (occursOn(date)) return date;
        LocalDate before = date.minusDays(1);
        return occursOn(before) && onTime(before, date) ? before : null;
    }

    /** Every due date after {@code after} (exclusive, may be null) up to {@code today}, oldest first. */
    public List<LocalDate> dueBetween(LocalDate after, LocalDate today) {
        LocalDate from = today.minusDays(LOOK_BACK_DAYS);
        if (after != null && !after.isBefore(from)) from = after.plusDays(1);
        if (from.isBefore(start)) from = start;
        List<LocalDate> out = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            if (occursOn(d)) out.add(d);
        }
        return out;
    }

    /** The first due date after {@code date}, or null if there is none (a past one-off). */
    public LocalDate nextAfter(LocalDate date) {
        LocalDate from = date.plusDays(1).isBefore(start) ? start : date.plusDays(1);
        for (int i = 0; i < LOOK_AHEAD_DAYS; i++) {
            LocalDate d = from.plusDays(i);
            if (occursOn(d)) return d;
        }
        return null;
    }

    /** "Every other Sunday", "2nd weekend of every month", "Every year on 14 Feb"... */
    public String describe() {
        return switch (kind) {
            case DAYS -> {
                String days = daysText();
                yield switch (everyWeeks) {
                    case 1 -> days.equals("day") ? "Every day" : "Every " + days;
                    case 2 -> "Every other " + days;
                    default -> "Every " + everyWeeks + " weeks on " + days;
                };
            }
            case MONTH_DATE -> monthDay == 31
                    ? "Last day of every month"
                    : "Every month on the " + ordinal(monthDay);
            case MONTH_NTH -> (nth == LAST ? "Last " : ordinal(nth) + " ")
                    + (weekday == WEEKEND ? "weekend" : dayName(weekday)) + " of every month";
            case YEARLY -> "Every year on " + monthDay + " " + Month.of(yearMonth).getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
            case ONCE -> "Once, on " + onDate.getDayOfMonth() + " "
                    + onDate.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + onDate.getYear();
        };
    }

    private String daysText() {
        if (daysMask == 127) return "day";
        if (daysMask == 0b001_1111) return "weekday";
        if (daysMask == WEEKEND_DAYS) return "weekend";
        List<String> names = new ArrayList<>();
        for (int d = 1; d <= 7; d++) {
            if ((daysMask & (1 << (d - 1))) != 0) names.add(dayName(d));
        }
        if (names.size() == 1) return names.get(0);
        return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }

    private static String dayName(int weekday) {
        return DayOfWeek.of(weekday).getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }

    static String ordinal(int n) {
        String suffix = (n % 100 >= 11 && n % 100 <= 13) ? "th" : switch (n % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
        return n + suffix;
    }

    private static LocalDate monday(LocalDate d) {
        return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
