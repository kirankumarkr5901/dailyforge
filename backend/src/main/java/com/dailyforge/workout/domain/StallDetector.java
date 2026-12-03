package com.dailyforge.workout.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * A lift that hasn't improved in 2 weeks (owner request, the plan's recovery rule).
 *
 * <p>Stalled: at least 2 sessions in the last 14 days, and their best set (weight first,
 * then reps, time or distance) is no better than the best of the 4 weeks before that.
 * With no sessions in those earlier 4 weeks there's nothing to compare, so it isn't
 * flagged: coming back from a break is not a stall.
 */
public final class StallDetector {

    public static final int WINDOW_DAYS = 14;
    public static final int BASELINE_DAYS = 28;
    public static final int MIN_SESSIONS = 2;

    /** One set: the day, its weight (added weight for bodyweight) and its count. */
    public record DatedSet(LocalDate on, BigDecimal kg, int amount) {}

    private static final Comparator<DatedSet> BETTER =
            Comparator.comparing(DatedSet::kg).thenComparingInt(DatedSet::amount);

    private StallDetector() {}

    public static boolean stalled(List<DatedSet> sets, LocalDate date) {
        LocalDate windowFrom = date.minusDays(WINDOW_DAYS - 1L);
        LocalDate baselineFrom = windowFrom.minusDays(BASELINE_DAYS);
        List<DatedSet> recent = sets.stream()
                .filter(s -> !s.on().isBefore(windowFrom) && !s.on().isAfter(date))
                .toList();
        if (recent.stream().map(DatedSet::on).distinct().count() < MIN_SESSIONS) {
            return false;
        }
        Optional<DatedSet> before = sets.stream()
                .filter(s -> !s.on().isBefore(baselineFrom) && s.on().isBefore(windowFrom))
                .max(BETTER);
        if (before.isEmpty()) {
            return false;
        }
        DatedSet best = recent.stream().max(BETTER).orElseThrow();
        return BETTER.compare(best, before.get()) <= 0;
    }
}
