package com.dailyforge.habit.domain;

/** What a habit card shows for one date (spec §8.4). */
public enum HabitDayState {
    DONE,
    MISSED,
    PENDING,
    PLANNED,
    /** An "N times a week" habit not ticked that day, with no need to: other days can still make it. */
    FLEX
}
