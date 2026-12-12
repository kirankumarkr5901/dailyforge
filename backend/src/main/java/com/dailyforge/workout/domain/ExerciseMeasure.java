package com.dailyforge.workout.domain;

/**
 * What a set of an exercise counts (owner request: a plank is timed, a carry is a distance).
 * A set's {@code reps} holds the count in this unit; weight or added weight goes with any.
 */
public enum ExerciseMeasure {
    /** Repetitions. */
    REPS,
    /** Seconds held: plank, side plank, dead hang, wall sit. */
    TIME,
    /** Metres covered: farmer's carry, sled push. */
    DISTANCE;

    /** The unit's word, for text the AI reads: "reps", "seconds", "metres". */
    public String unit() {
        return switch (this) {
            case REPS -> "reps";
            case TIME -> "seconds";
            case DISTANCE -> "metres";
        };
    }

    /** The most a single set can count in this unit. */
    public int maxPerSet(int maxReps) {
        return switch (this) {
            case REPS -> maxReps;
            // Four hours: a long treadmill walk or bike ride, not only a plank.
            case TIME -> 14400;
            case DISTANCE -> 5000;
        };
    }
}
