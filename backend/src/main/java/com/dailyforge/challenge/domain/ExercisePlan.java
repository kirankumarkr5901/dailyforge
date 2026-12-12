package com.dailyforge.challenge.domain;

/**
 * The 30-day exercise challenge plan (owner decisions 2026-12-12), free of the database.
 *
 * <p>Day 1 is a max test. From day 2 the target climbs evenly from 50% of the test to 150%
 * by day 30, rounded to 5 seconds for holds or 1 rep. Days 7, 14, 21 and 28 are optional
 * rest: training counts like any day, and skipping them never breaks the run.
 */
public final class ExercisePlan {

    private ExercisePlan() {}

    public static final int LENGTH_DAYS = 30;
    public static final int REST_EVERY = 7;

    public enum Unit {
        SECONDS,
        REPS;

        /** A timed exercise is held in seconds; a rep exercise is counted. Distance doesn't fit. */
        public static Unit of(com.dailyforge.workout.domain.ExerciseMeasure measure) {
            return switch (measure) {
                case TIME -> SECONDS;
                case REPS -> REPS;
                case DISTANCE -> null;
            };
        }
    }


    public static boolean isRest(int dayNumber) {
        return dayNumber > 0 && dayNumber % REST_EVERY == 0;
    }

    /**
     * The target for a day once the test is known. Day 1 after a restart (the test already
     * done) asks for the day-2 amount, so a restart never means testing again.
     */
    public static int target(Unit unit, int test, int dayNumber) {
        int day = Math.max(2, Math.min(dayNumber, LENGTH_DAYS));
        double share = 0.5 + (day - 2) / (double) (LENGTH_DAYS - 2);
        double raw = test * share;
        if (unit == Unit.SECONDS) {
            return Math.max(5, (int) Math.round(raw / 5.0) * 5);
        }
        return Math.max(1, (int) Math.round(raw));
    }
}
