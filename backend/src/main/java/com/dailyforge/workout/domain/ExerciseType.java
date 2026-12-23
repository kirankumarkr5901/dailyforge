package com.dailyforge.workout.domain;

import java.util.List;
import java.util.Locale;

/**
 * What kind of movement an exercise is, shown as a tag (owner request, 2026-12-14).
 * A tag only: it doesn't change how sets count. The keyword lists are mirrored in
 * V89's backfill so old and new exercises are tagged the same way.
 */
public enum ExerciseType {
    COMPOUND,
    ISOLATION,
    ISOMETRIC,
    EXPLOSIVE,
    CARDIO;

    private static final List<String> EXPLOSIVE_WORDS = List.of(
            "jump", "burpee", "pogo", "skater", "plyo", "clap", "slam", "bound", "knee drive", "sprint",
            "power clean", "hang clean", "snatch", "swing", "throw");
    private static final List<String> ISOMETRIC_WORDS = List.of(
            "plank", "hold", "dead hang", "wall sit", "l-sit", "l sit");
    private static final List<String> ISOLATION_WORDS = List.of(
            "curl", "extension", "raise", "fly", "flye", "kickback", "pushdown", "pressdown", "shrug",
            "calf", "crunch", "pec deck", "pullover", "face pull", "adduct", "abduct", "wrist", "snow angel");

    /** The best guess from the name, kind and unit; people can change it when editing. */
    public static ExerciseType guess(String name, ExerciseKind kind, ExerciseMeasure measure) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (kind == ExerciseKind.CARDIO) {
            return CARDIO;
        }
        if (EXPLOSIVE_WORDS.stream().anyMatch(n::contains)) {
            return EXPLOSIVE;
        }
        if (measure == ExerciseMeasure.TIME || ISOMETRIC_WORDS.stream().anyMatch(n::contains)) {
            return ISOMETRIC;
        }
        if (ISOLATION_WORDS.stream().anyMatch(n::contains)) {
            return ISOLATION;
        }
        return COMPOUND;
    }
}
