package com.dailyforge.workout.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * "Reps (or time, or distance), then weight": the hint to do a little more next time.
 * Pure arithmetic over the previous session's sets, so the rule can be tested without a
 * database.
 *
 * <p>The working weight is the heaviest weight used last time; lighter sets (ramp-ups,
 * drop sets) are ignored. The target counts as hit when <b>at least half</b> of the target
 * sets were done at that weight and reached the top of the range (owner decision: not
 * every set, so one short set doesn't hold the hint back). Then:
 * <ul>
 *   <li>at the top of the range: one small weight step;</li>
 *   <li>a timed or distance exercise not yet at the top, but at its target: 5 s or 5 m
 *       more first (owner decision: time or distance before weight).</li>
 * </ul>
 */
public final class ProgressionCalculator {

    /** The usual smallest jump, per bar or per dumbbell. */
    public static final BigDecimal STEP_KG = new BigDecimal("2.5");

    /** The step for a hold or a carry before adding weight: 5 s or 5 m. */
    public static final int STEP_AMOUNT = 5;

    private ProgressionCalculator() {}

    /**
     * What the last session looked like and what to try next. {@code suggestedAmount} is set
     * when the step is more time or distance (the weight stays); otherwise the step is
     * {@code suggestedWeightKg}. {@code perHand}: logged per hand, so the card can show
     * "2 × each" (owner request); weights stay totals.
     */
    public record Suggestion(
            LocalDate lastDate,
            BigDecimal lastWeightKg,
            int lastSets,
            int lastReps,
            BigDecimal suggestedWeightKg,
            boolean perHand,
            Integer suggestedAmount) {}

    /** Reps, with the target being the top of the range. */
    public static Optional<Suggestion> suggest(
            Equipment equipment, Integer targetSets, Integer targetReps, LocalDate lastDate, List<WorkoutSet> lastSets) {
        return suggest(ExerciseMeasure.REPS, equipment, targetSets, targetReps, targetReps, lastDate, lastSets);
    }

    /** {@code bottom}..{@code top}: the target range in the exercise's own unit (reps, s or m). */
    public static Optional<Suggestion> suggest(
            ExerciseMeasure measure,
            Equipment equipment,
            Integer targetSets,
            Integer bottom,
            Integer top,
            LocalDate lastDate,
            List<WorkoutSet> lastSets) {
        if (top == null || top <= 0 || equipment == Equipment.NONE || lastDate == null || lastSets.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal working =
                lastSets.stream().map(WorkoutSet::getTotalWeightKg).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        // A bodyweight set's total is only the added weight, so zero is a real working
        // weight there. For anything loaded, zero means nothing was recorded.
        if (working.signum() == 0 && equipment != Equipment.BODYWEIGHT) {
            return Optional.empty();
        }
        List<WorkoutSet> workingSets =
                lastSets.stream().filter(s -> s.getTotalWeightKg().compareTo(working) == 0).toList();
        int target = targetSets == null || targetSets <= 0 ? 1 : targetSets;
        int needed = Math.max(1, (target + 1) / 2); // at least half of the target sets
        int minReps = workingSets.stream().mapToInt(WorkoutSet::getReps).min().orElse(0);
        // Totals are what the board shows. A one-per-hand dumbbell set's total is both
        // dumbbells, so one step on each is two steps on the total.
        boolean perHand = equipment != Equipment.BODYWEIGHT
                && workingSets.stream().allMatch(s -> s.getWeightMode() == WeightMode.SINGLE);

        long atTop = workingSets.stream().filter(s -> s.getReps() >= top).count();
        if (atTop >= needed) {
            BigDecimal step = perHand ? STEP_KG.multiply(BigDecimal.valueOf(2)) : STEP_KG;
            return Optional.of(new Suggestion(lastDate, working, workingSets.size(), minReps, working.add(step), perHand, null));
        }
        if (measure != ExerciseMeasure.REPS) {
            int floor = bottom == null || bottom <= 0 ? top : bottom;
            List<WorkoutSet> onTarget = workingSets.stream().filter(s -> s.getReps() >= floor).toList();
            if (onTarget.size() >= needed) {
                int best = onTarget.stream().mapToInt(WorkoutSet::getReps).max().orElse(floor);
                int next = Math.min(top, best + STEP_AMOUNT);
                return Optional.of(new Suggestion(lastDate, working, workingSets.size(), minReps, working, perHand, next));
            }
        }
        return Optional.empty();
    }
}
