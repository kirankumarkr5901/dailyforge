package com.dailyforge.challenge.domain;

import java.time.LocalDate;
import java.util.Set;

/**
 * The rule that makes a challenge "N days straight", free of the database.
 *
 * <p>Walking from the run's day 1 up to yesterday, every closed day must be done. A
 * closed day that is not (missed, or skipped) restarts the run: day 1 becomes the day
 * after it. Today is still open, so it can only add to the run, never break it.
 */
public final class ChallengeRun {

    private ChallengeRun() {}

    /** Where the run starts now, its day number today, and how many days in a row are done. */
    public record Settled(LocalDate runStart, int dayNumber, int doneInARow, boolean restarted) {}

    public static Settled settle(LocalDate runStart, LocalDate today, Set<LocalDate> doneDays) {
        return settle(runStart, today, doneDays, Set.of());
    }

    /**
     * As above, with frozen days (a streak freeze bought with points): a frozen day that
     * was not done neither restarts the run nor adds to the days done in a row.
     */
    public static Settled settle(LocalDate runStart, LocalDate today, Set<LocalDate> doneDays, Set<LocalDate> frozen) {
        return settle(runStart, today, doneDays, frozen, 0);
    }

    /**
     * As above, with planned rest days (an exercise challenge): every {@code restEvery}-th
     * day of the run counts as done without a tick. Rest days are counted from the run's
     * current day 1, so they move with a restart. Zero means no rest days.
     */
    public static Settled settle(
            LocalDate runStart, LocalDate today, Set<LocalDate> doneDays, Set<LocalDate> frozen, int restEvery) {
        LocalDate start = runStart;
        boolean restarted = false;
        for (LocalDate d = runStart; d.isBefore(today); d = d.plusDays(1)) {
            if (!doneDays.contains(d) && !frozen.contains(d) && !isRest(start, d, restEvery)) {
                start = d.plusDays(1);
                restarted = true;
            }
        }
        int done = 0;
        for (LocalDate d = start; !d.isAfter(today); d = d.plusDays(1)) {
            if (doneDays.contains(d) || isRest(start, d, restEvery)) {
                done++;
            } else if (!frozen.contains(d)) {
                break;
            }
        }
        int dayNumber = (int) (today.toEpochDay() - start.toEpochDay()) + 1;
        return new Settled(start, dayNumber, done, restarted);
    }

    private static boolean isRest(LocalDate start, LocalDate d, int restEvery) {
        if (restEvery <= 0) return false;
        long dayNumber = d.toEpochDay() - start.toEpochDay() + 1;
        return dayNumber > 0 && dayNumber % restEvery == 0;
    }
}
