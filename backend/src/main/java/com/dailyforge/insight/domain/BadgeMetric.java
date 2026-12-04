package com.dailyforge.insight.domain;

/**
 * Which number a badge is scored against.
 *
 * Every one of these already exists on {@link MilestoneService.Recap} — a badge invents
 * no new tracking, it puts a threshold and a name on a figure the recap already
 * computes. That is deliberate: a badge that counted something of its own could
 * disagree with the recap sitting directly above it on the same page.
 */
public enum BadgeMetric {
    TOTAL_POINTS,
    WORKOUT_DAYS,
    RUN_DAYS,
    RUN_DISTANCE_METERS,
    HABITS_COMPLETED,
    GOALS_COMPLETED,
    /** Personal records set in the period. */
    PRS_SET,
    /** The single longest run, in metres. */
    LONGEST_RUN_METERS,
    /** Days with food logged that stayed within the calorie budget. */
    CALORIE_DAYS,
    /** Days that reached the protein target. */
    PROTEIN_DAYS,
    /** Days with a weight logged. */
    WEIGH_INS,
    /** The longest run of consecutive days ticking one habit. */
    LONGEST_STREAK_DAYS,
    /** Forge 66 quests finished. */
    FORGE_QUESTS
}
