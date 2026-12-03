package com.dailyforge.workout.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The 22 tracked muscles, their old and everyday names, and main vs helper muscles. */
class MainMusclesTest {

    @Test
    void oldGroupsAndEverydayNamesMapOntoTheTwentyTwo() {
        assertThat(MainMuscles.ALL).hasSize(22);
        assertThat(MainMuscles.of("back")).isEqualTo("lats");
        assertThat(MainMuscles.of("Shoulders")).isEqualTo("front_delts");
        assertThat(MainMuscles.of("core")).isEqualTo("abs");
        assertThat(MainMuscles.of("legs")).isEqualTo("quads");
        assertThat(MainMuscles.of("Front delts")).isEqualTo("front_delts");
        assertThat(MainMuscles.of("inner thighs")).isEqualTo("adductors");
        assertThat(MainMuscles.of("rear-delts")).isEqualTo("rear_delts");
        assertThat(MainMuscles.label("glute_med")).isEqualTo("Outer hips");
        assertThat(MainMuscles.ALL).allMatch(m -> MainMuscles.DEFAULTS.containsKey(m) && MainMuscles.LABELS.containsKey(m));
    }

    @Test
    void anExerciseKeepsMainAndHelperMusclesApartWithoutRepeats() {
        Exercise bench = Exercise.create(null, "Bench", ExerciseKind.STRENGTH, Equipment.BARBELL,
                List.of("Chest", "chest"), List.of("front delts", "triceps", "chest"), false);
        assertThat(bench.getMuscleGroups()).containsExactly("chest");
        // A main muscle isn't also listed as a helper.
        assertThat(bench.getSecondaryMuscles()).containsExactly("front_delts", "triceps");
        // An exercise saved with the old names reads as the new muscles.
        Exercise old = Exercise.create(null, "Row", ExerciseKind.STRENGTH, Equipment.CABLE, List.of("back"), false);
        assertThat(old.getMuscleGroups()).containsExactly("lats");
        assertThat(old.getSecondaryMuscles()).isEmpty();
    }
}
