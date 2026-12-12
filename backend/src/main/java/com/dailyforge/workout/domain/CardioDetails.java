package com.dailyforge.workout.domain;

import com.dailyforge.common.error.ApiException;
import java.math.BigDecimal;

/**
 * Treadmill details on a timed cardio set (owner request 2026-12-12): incline %, speed
 * km/h and distance km, each optional and typed from the machine's screen.
 */
public record CardioDetails(BigDecimal inclinePct, BigDecimal speedKmh, BigDecimal distanceKm) {

    public static final CardioDetails NONE = new CardioDetails(null, null, null);

    /** Only cardio exercises named for a treadmill or an incline take these. */
    public static boolean appliesTo(Exercise exercise) {
        if (exercise.getKind() != ExerciseKind.CARDIO) return false;
        String name = exercise.getName().toLowerCase();
        return name.contains("treadmill") || name.contains("incline");
    }

    public void check() {
        range(inclinePct, 40, "inclinePct", "Check the incline: 0 to 40%.");
        range(speedKmh, 30, "speedKmh", "Check the speed: 0 to 30 km/h.");
        range(distanceKm, 200, "distanceKm", "Check the distance: 0 to 200 km.");
    }

    private static void range(BigDecimal v, int max, String field, String message) {
        if (v != null && (v.signum() < 0 || v.compareTo(BigDecimal.valueOf(max)) > 0)) {
            throw ApiException.outOfRange(field, message);
        }
    }
}
