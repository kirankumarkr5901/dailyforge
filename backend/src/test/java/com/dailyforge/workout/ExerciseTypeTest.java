package com.dailyforge.workout;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.workout.domain.ExerciseKind;
import com.dailyforge.workout.domain.ExerciseMeasure;
import com.dailyforge.workout.domain.ExerciseType;
import org.junit.jupiter.api.Test;

class ExerciseTypeTest {

    private static ExerciseType strength(String name) {
        return ExerciseType.guess(name, ExerciseKind.STRENGTH, ExerciseMeasure.REPS);
    }

    @Test
    void theFourPlyometricsAreExplosive() {
        assertThat(strength("Burpees")).isEqualTo(ExerciseType.EXPLOSIVE);
        assertThat(strength("Speed skaters (per side)")).isEqualTo(ExerciseType.EXPLOSIVE);
        assertThat(strength("Reverse lunge to knee drive (per side)")).isEqualTo(ExerciseType.EXPLOSIVE);
        assertThat(strength("Broad jumps")).isEqualTo(ExerciseType.EXPLOSIVE);
    }

    @Test
    void cardioHoldsIsolationAndCompound() {
        assertThat(ExerciseType.guess("Incline treadmill walk", ExerciseKind.CARDIO, ExerciseMeasure.TIME))
                .isEqualTo(ExerciseType.CARDIO);
        assertThat(ExerciseType.guess("Plank", ExerciseKind.STRENGTH, ExerciseMeasure.TIME))
                .isEqualTo(ExerciseType.ISOMETRIC);
        assertThat(strength("Dead hang")).isEqualTo(ExerciseType.ISOMETRIC);
        assertThat(strength("Dumbbell curl")).isEqualTo(ExerciseType.ISOLATION);
        assertThat(strength("Lateral raise")).isEqualTo(ExerciseType.ISOLATION);
        assertThat(strength("Triceps pushdown")).isEqualTo(ExerciseType.ISOLATION);
        assertThat(strength("Bench press")).isEqualTo(ExerciseType.COMPOUND);
        assertThat(strength("Squat")).isEqualTo(ExerciseType.COMPOUND);
        assertThat(strength("Pull-up")).isEqualTo(ExerciseType.COMPOUND);
    }
}
