package com.dailyforge.habit.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Pure streak arithmetic: no repositories, no clock, no Spring. Given the raw shape of a
 * habit's schedule and its logs, this says exactly what {@link HabitReconciliationCalculator}
 * needs to know — where the streak stands, which dates newly reached a bonus threshold,
 * and which scheduled dates were missed — all recomputed from scratch every time, never
 * accumulated, which is the property {@code ReconciliationEnginePropertyTest} depends on.
 *
 * A streak resets to zero on a miss, and so does the multiple-of-7 counter: a fresh run
 * earns its own 7-day, 14-day bonuses again rather than picking up where a broken streak
 * left off (spec §5.4 — the bonus is a property of "the streak", and a broken streak is
 * a new one).
 *
 * Today only ever extends the streak when it is already DONE; a merely pending or
 * unlogged today does not yet count as missed. That is what lets the habit board show
 * "today" as pending rather than red before the user has acted (spec §8.4).
 */
public final class HabitStreakCalculator {

    private HabitStreakCalculator() {}

    public record BonusEvent(LocalDate date, int multipleOfSeven) {}

    public record Result(
            int currentStreak,
            int bestStreak,
            int lastAwardedMultipleOf7,
            LocalDate lastCompletedDate,
            List<LocalDate> doneDates,
            List<BonusEvent> bonusEvents,
            List<LocalDate> missedDates,
            /** Done, but past a weekly habit's target: kept, and worth no points. */
            Set<LocalDate> extraDates) {}

    /**
     * @param scheduleDays the habit's schedule bitmask
     * @param from         the earliest date to consider (inclusive)
     * @param today        the boundary; dates after this are not walked at all
     * @param logs         every log this habit has from {@code from} onward
     */
    public static Result compute(
            int scheduleDays, LocalDate from, LocalDate today, Map<LocalDate, HabitLogState> logs) {
        return compute(scheduleDays, from, today, logs, java.util.Set.of());
    }

    /**
     * As above, with frozen days (a streak freeze bought with points): a frozen day that
     * was not done is passed over like an unscheduled one, so it neither breaks the streak
     * nor counts toward it. A frozen day that was done anyway still counts as done.
     */
    public static Result compute(
            int scheduleDays,
            LocalDate from,
            LocalDate today,
            Map<LocalDate, HabitLogState> logs,
            java.util.Set<LocalDate> frozen) {
        int currentStreak = 0;
        int bestStreak = 0;
        int lastAwardedMultipleOf7 = 0;
        LocalDate lastCompletedDate = null;
        List<LocalDate> doneDates = new ArrayList<>();
        List<BonusEvent> bonusEvents = new ArrayList<>();
        List<LocalDate> missedDates = new ArrayList<>();

        for (LocalDate date = from; !date.isAfter(today); date = date.plusDays(1)) {
            if (!ScheduleDays.isScheduled(scheduleDays, date)) {
                continue;
            }

            HabitLogState state = logs.get(date);
            boolean isToday = date.isEqual(today);
            if (state != HabitLogState.DONE && frozen.contains(date)) {
                continue;
            }

            if (state == HabitLogState.DONE) {
                currentStreak++;
                doneDates.add(date);
                lastCompletedDate = date;
                bestStreak = Math.max(bestStreak, currentStreak);

                if (currentStreak % 7 == 0) {
                    int n = currentStreak / 7;
                    if (n > lastAwardedMultipleOf7) {
                        lastAwardedMultipleOf7 = n;
                        bonusEvents.add(new BonusEvent(date, n));
                    }
                }
            } else if (isToday) {
                // Pending or explicitly skipped, but the day is not over yet: it does not
                // (yet) break anything. The walk simply stops here.
                break;
            } else {
                // A scheduled day before today with no DONE log — missed, whether it was
                // explicitly SKIPPED or never logged at all.
                missedDates.add(date);
                currentStreak = 0;
                lastAwardedMultipleOf7 = 0;
            }
        }

        return new Result(currentStreak, bestStreak, lastAwardedMultipleOf7, lastCompletedDate, doneDates, bonusEvents, missedDates, Set.of());
    }

    /**
     * An "N times a week" habit (owner decision 2026-12-29): the streak counts weeks, Monday to
     * Sunday, that reached their target. The tick that reaches it earns the same growing bonus a
     * daily habit gets every 7 days, and a week that ends short resets the streak and is missed
     * once, on its Sunday. Days off (paused or frozen) shrink what the week needs in proportion;
     * a week that only meets the smaller number is passed over. The week {@code from} falls in is
     * never held against you unless it starts on its Monday.
     */
    public static Result computeWeekly(
            TreeMap<LocalDate, Integer> targets, LocalDate from, LocalDate today, Map<LocalDate, HabitLogState> logs, Set<LocalDate> off) {
        int streak = 0;
        int best = 0;
        LocalDate last = null;
        List<LocalDate> doneDates = new ArrayList<>();
        List<BonusEvent> bonusEvents = new ArrayList<>();
        List<LocalDate> missedDates = new ArrayList<>();
        Set<LocalDate> extra = new java.util.HashSet<>();

        for (LocalDate monday = HabitWeekTargets.monday(from); !monday.isAfter(today); monday = monday.plusWeeks(1)) {
            int target = HabitWeekTargets.on(targets, monday);
            int done = 0;
            int available = 7;
            for (int i = 0; i < 7; i++) {
                LocalDate date = monday.plusDays(i);
                boolean ticked = !date.isBefore(from) && !date.isAfter(today) && logs.get(date) == HabitLogState.DONE;
                if (ticked) {
                    done++;
                    doneDates.add(date);
                    last = date;
                    if (done == target) {
                        streak++;
                        best = Math.max(best, streak);
                        bonusEvents.add(new BonusEvent(date, streak));
                    } else if (done > target) {
                        extra.add(date);
                    }
                } else if (off.contains(date)) {
                    available--;
                }
            }
            LocalDate sunday = monday.plusDays(6);
            if (sunday.isBefore(today) && !monday.isBefore(from) && done < target * available / 7) {
                missedDates.add(sunday);
                streak = 0;
            }
        }
        return new Result(streak, best, streak, last, doneDates, bonusEvents, missedDates, extra);
    }

    /**
     * The consistency bonus formula (spec §5.4): {@code round(baseBonus * multiplier^(n-1))},
     * n capped at {@code maxExponent} so the number does not explode — past the cap the
     * same, pinned amount keeps paying every 7 days rather than continuing to grow.
     */
    public static int bonusAmount(int baseBonus, java.math.BigDecimal multiplier, int n, int maxExponent) {
        int cappedN = Math.min(n, maxExponent);
        double amount = baseBonus * Math.pow(multiplier.doubleValue(), cappedN - 1);
        return (int) Math.round(amount);
    }
}
