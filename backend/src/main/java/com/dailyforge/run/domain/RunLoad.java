package com.dailyforge.run.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Weekly running load (owner request): km per week, the ~10% rule against last week, and
 * how much of the running is easy. Weeks start on Monday, like the rest of the app.
 * Easy means a felt effort of 1 or 2 ("could chat"); a run with no effort set is unrated.
 */
public final class RunLoad {

    /** Weeks shown, this week included. */
    public static final int WEEKS = 8;
    /** Weeks the easy share looks back over, this week included. */
    public static final int EASY_WEEKS = 4;
    /** No warning below this: 3 km to 5 km is not an injury risk. */
    public static final int WARN_FLOOR_METRES = 10_000;
    public static final int EASY_MAX_EFFORT = 2;

    public record Week(LocalDate weekStart, int metres, int easyMetres, int hardMetres, int unratedMetres) {}

    public record Load(
            List<Week> weeks,
            int thisWeekMetres,
            int lastWeekMetres,
            /** This week against last, in percent; null when last week had no running. */
            Integer changePercent,
            /** This week is more than 10% over last week (and at least 10 km). */
            boolean warning,
            /** Last week + 10%: the most this week can reach within the rule; null when last week was empty. */
            Integer capMetres,
            /** Easy km over rated km in the last 4 weeks, in percent; null when nothing is rated. */
            Integer easyPercent,
            int unratedRuns) {}

    private RunLoad() {}

    public static LocalDate mondayOf(LocalDate date) {
        return date.minusDays(date.getDayOfWeek().getValue() - 1L);
    }

    public static boolean isEasy(Integer feltEffort) {
        return feltEffort != null && feltEffort <= EASY_MAX_EFFORT;
    }

    public static Load compute(List<Run> runs, LocalDate today) {
        LocalDate thisMonday = mondayOf(today);
        List<Week> weeks = new ArrayList<>();
        for (int i = WEEKS - 1; i >= 0; i--) {
            LocalDate start = thisMonday.minusWeeks(i);
            LocalDate end = start.plusDays(6);
            int total = 0, easy = 0, hard = 0, unrated = 0;
            for (Run r : runs) {
                if (r.getOccurredOn().isBefore(start) || r.getOccurredOn().isAfter(end)) {
                    continue;
                }
                int m = r.getDistanceMeters();
                total += m;
                if (r.getFeltEffort() == null) {
                    unrated += m;
                } else if (isEasy(r.getFeltEffort())) {
                    easy += m;
                } else {
                    hard += m;
                }
            }
            weeks.add(new Week(start, total, easy, hard, unrated));
        }
        int thisWeek = weeks.get(WEEKS - 1).metres();
        int lastWeek = weeks.get(WEEKS - 2).metres();
        Integer change = lastWeek == 0 ? null : (int) Math.round((thisWeek - lastWeek) * 100.0 / lastWeek);
        boolean warning = lastWeek > 0 && thisWeek >= WARN_FLOOR_METRES && thisWeek > lastWeek * 1.10;
        Integer cap = lastWeek == 0 ? null : (int) Math.round(lastWeek * 1.10);

        int easy = 0, rated = 0;
        for (Week w : weeks.subList(WEEKS - EASY_WEEKS, WEEKS)) {
            easy += w.easyMetres();
            rated += w.easyMetres() + w.hardMetres();
        }
        Integer easyPercent = rated == 0 ? null : (int) Math.round(easy * 100.0 / rated);
        LocalDate easyFrom = thisMonday.minusWeeks(EASY_WEEKS - 1L);
        int unratedRuns = (int) runs.stream()
                .filter(r -> r.getFeltEffort() == null && !r.getOccurredOn().isBefore(easyFrom) && !r.getOccurredOn().isAfter(today))
                .count();
        return new Load(weeks, thisWeek, lastWeek, change, warning, cap, easyPercent, unratedRuns);
    }
}
