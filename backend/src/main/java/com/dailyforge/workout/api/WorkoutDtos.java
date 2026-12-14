package com.dailyforge.workout.api;

import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.workout.domain.Equipment;
import com.dailyforge.workout.domain.Exercise;
import com.dailyforge.workout.domain.ExerciseKind;
import com.dailyforge.workout.domain.PlanExercise;
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutPlan;
import com.dailyforge.workout.domain.WorkoutSession;
import com.dailyforge.workout.domain.WorkoutSet;
import com.dailyforge.workout.domain.WorkoutSetService.PrView;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class WorkoutDtos {

    private WorkoutDtos() {}

    // ---------------------------------------------------------------- exercises

    /**
     * {@code isElite} is boxed, not a primitive {@code boolean}: the frontend's create
     * form did not send it at all until the elite toggle was added, and Jackson cannot
     * bind a missing JSON field to a primitive on a record's canonical constructor — it
     * threw a body-parse error for every request that omitted it, not a validation
     * error naming the field. A boxed {@code Boolean}, defaulted in the controller,
     * degrades to "not elite" instead of rejecting the whole request.
     */
    public record CreateExerciseRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull ExerciseKind kind,
            @NotNull Equipment equipment,
            List<String> muscleGroups,
            /** Helper (indirect) muscles; optional. */
            List<String> secondaryMuscles,
            Boolean isElite,
            /** Reps (default), TIME (seconds) or DISTANCE (metres). */
            com.dailyforge.workout.domain.ExerciseMeasure measure,
            /** Compound, isolation, isometric, explosive or cardio; guessed when left out. */
            com.dailyforge.workout.domain.ExerciseType type) {}

    public record UpdateExerciseRequest(
            @Size(max = 120) String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            Boolean isElite,
            com.dailyforge.workout.domain.ExerciseMeasure measure,
            /** Null keeps the tag. */
            com.dailyforge.workout.domain.ExerciseType type) {}

    public record ExerciseResponse(
            UUID id,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            com.dailyforge.workout.domain.ExerciseMeasure measure,
            boolean isElite,
            boolean ownedByMe,
            boolean archived,
            /** Sent back on edit as If-Match so a stale device cannot overwrite a newer one. */
            long version,
            com.dailyforge.workout.domain.ExerciseType type) {

        public static ExerciseResponse of(Exercise exercise, UUID viewerId) {
            return new ExerciseResponse(
                    exercise.getId(),
                    exercise.getName(),
                    exercise.getKind(),
                    exercise.getEquipment(),
                    exercise.getMuscleGroups(),
                    exercise.getSecondaryMuscles(),
                    exercise.getMeasure(),
                    exercise.isElite(),
                    exercise.isOwnedBy(viewerId),
                    exercise.isArchived(),
                    exercise.getVersion(),
                    exercise.getType());
        }
    }

    // ---------------------------------------------------------------- plans

    public record CreatePlanRequest(@NotBlank @Size(max = 80) String name, @NotNull Integer dayCount) {}

    public record UpdatePlanRequest(@Size(max = 80) String name, Boolean isActive) {}

    public record RelabelDayRequest(@NotBlank @Size(max = 40) String label) {}

    public record AddPlanExerciseRequest(
            @NotNull UUID exerciseId, @NotNull Integer dayIndex, Integer targetSets, Integer targetReps, String notes) {}

    public record MoveExerciseRequest(@NotNull Integer toDayIndex) {}

    public record UpdatePlanExerciseRequest(
            Integer targetSets,
            Integer targetReps,
            /** Top of the rep range; null for a single number. */
            Integer targetRepsMax,
            @Size(max = 200) String notes,
            Integer restSeconds) {}

    public record ReorderDayRequest(@NotNull List<UUID> orderedPlanExerciseIds) {}

    public record PlanExerciseResponse(
            UUID id,
            UUID exerciseId,
            String exerciseName,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            com.dailyforge.workout.domain.ExerciseMeasure measure,
            boolean isElite,
            int dayIndex,
            int sortOrder,
            Integer targetSets,
            Integer targetReps,
            Integer targetRepsMax,
            String notes,
            Integer restSeconds,
            /** Stand-ins by name, closest first (at most two). */
            List<String> swaps) {

        public static PlanExerciseResponse of(PlanExercise pe, Exercise exercise) {
            return new PlanExerciseResponse(
                    pe.getId(),
                    pe.getExerciseId(),
                    exercise.getName(),
                    exercise.getMuscleGroups(),
                    exercise.getSecondaryMuscles(),
                    exercise.getMeasure(),
                    exercise.isElite(),
                    pe.getDayIndex(),
                    pe.getSortOrder(),
                    pe.getTargetSets(),
                    pe.getTargetReps(),
                    pe.getTargetRepsMax(),
                    pe.getNotes(),
                    pe.getRestSeconds(),
                    pe.getSwaps());
        }
    }

    public record PlanResponse(
            UUID id,
            String name,
            int dayCount,
            List<String> dayLabels,
            boolean isActive,
            List<PlanExerciseResponse> exercises,
            /** Sent back on edit as If-Match so a stale device cannot overwrite a newer one. */
            long version) {

        public static PlanResponse of(WorkoutPlan plan, List<PlanExerciseResponse> exercises) {
            List<String> labels =
                    java.util.stream.IntStream.rangeClosed(1, plan.getDayCount())
                            .mapToObj(plan::labelFor)
                            .toList();
            return new PlanResponse(
                    plan.getId(), plan.getName(), plan.getDayCount(), labels, plan.isActive(), exercises, plan.getVersion());
        }
    }

    // ---------------------------------------------------------------- sessions & sets

    public record LogSetRequest(
            @NotNull LocalDate date,
            @NotNull UUID exerciseId,
            UUID planId,
            Integer dayIndex,
            BigDecimal enteredWeight,
            @NotNull WeightMode weightMode,
            BigDecimal addedWeight,
            @NotNull Integer reps,
            /** The phone's own id for this set, so a resent offline set is saved once. */
            UUID clientId,
            /** Treadmill details, all optional (only kept on a treadmill or incline exercise). */
            BigDecimal inclinePct,
            BigDecimal speedKmh,
            BigDecimal distanceKm) {}

    public record UpdateSetRequest(
            BigDecimal enteredWeight, @NotNull WeightMode weightMode, BigDecimal addedWeight, @NotNull Integer reps,
            BigDecimal inclinePct, BigDecimal speedKmh, BigDecimal distanceKm) {}

    public record PrResponse(BigDecimal totalWeightKg, int reps, LocalDate achievedOn, boolean perHand) {
        public static PrResponse of(PrView view) {
            return view == null ? null : new PrResponse(view.totalWeightKg(), view.reps(), view.achievedOn(), view.perHand());
        }
    }

    public record SetResponse(
            UUID id,
            UUID exerciseId,
            int setNumber,
            BigDecimal enteredWeight,
            WeightMode weightMode,
            BigDecimal addedWeight,
            int reps,
            BigDecimal totalWeightKg,
            /** Sent back on edit as If-Match so a stale device cannot overwrite a newer one. */
            long version,
            BigDecimal inclinePct,
            BigDecimal speedKmh,
            BigDecimal distanceKm) {

        public static SetResponse of(WorkoutSet set) {
            return new SetResponse(
                    set.getId(),
                    set.getExerciseId(),
                    set.getSetNumber(),
                    set.getEnteredWeight(),
                    set.getWeightMode(),
                    set.getAddedWeight(),
                    set.getReps(),
                    set.getTotalWeightKg(),
                    set.getVersion(),
                    set.getInclinePct(),
                    set.getSpeedKmh(),
                    set.getDistanceKm());
        }
    }

    public record HistoryEntryResponse(LocalDate date, SetResponse set) {
        public static HistoryEntryResponse of(com.dailyforge.workout.domain.WorkoutSetService.HistoryEntry entry) {
            return new HistoryEntryResponse(entry.date(), SetResponse.of(entry.set()));
        }
    }

    public record ExerciseBoardEntry(
            UUID exerciseId,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            com.dailyforge.workout.domain.ExerciseMeasure measure,
            boolean isElite,
            PrResponse recentPr,
            PrResponse lifetimePr,
            List<SetResponse> sets,
            /** Only an exercise the viewer owns can be edited; the shared catalogue cannot. */
            boolean ownedByMe,
            /** Echoed back as If-Match when editing, so a stale device cannot overwrite. */
            long version,
            /**
             * When the user said they were finished with this exercise, or null.
             *
             * The third state the board needs: sets logged says work started, this says
             * it finished. No set count can stand in for it — three sets is a full job
             * for one lift and a warm-up for another.
             */
            java.time.Instant completedAt,
            /** Skipped for this session: completedAt is set too, since it counts as finished. */
            boolean skipped,
            com.dailyforge.workout.domain.SkipReason skipReason,
            /** The plan's target for today; null on a freeform session or when none was set. */
            Integer targetSets,
            Integer targetReps,
            /** Top of the rep range; null for a single number. */
            Integer targetRepsMax,
            String notes,
            /** Present only when last time hit every target. */
            ProgressionResponse progression,
            /** The plan row this card comes from, for editing its targets; null on a freeform session. */
            UUID planExerciseId,
            /** Rest between sets for this exercise; null means the default rest. */
            Integer restSeconds,
            /** No improvement in 4 weeks: the card flags it and the page offers a deload week. */
            boolean stalled,
            /** Swapped in for today in place of this planned exercise; null when not a swap. */
            UUID swappedFromId,
            String swappedFromName,
            /** Its superset partner today, or null; {@code supersetInPlan} when the pair is kept in the plan. */
            UUID supersetPartnerId,
            boolean supersetInPlan,
            /** The plan's stand-ins for this exercise, closest first; empty when swapped or none. */
            List<String> planSwaps,
            /** Compound, isolation, isometric, explosive or cardio. */
            com.dailyforge.workout.domain.ExerciseType type) {}

    public record PlanSwapsRequest(@NotNull @Size(max = 2) List<@Size(max = 80) String> swaps) {}

    public record ReplacePlanExerciseRequest(@NotNull UUID exerciseId) {}

    /** A swap's exercise by name, made like {@code likeExerciseId} if the library has none. */
    public record ResolveExerciseRequest(@NotBlank @Size(max = 80) String name, @NotNull UUID likeExerciseId) {}

    public record SwapRequest(@NotNull UUID substituteExerciseId) {}

    public record SupersetRequest(@NotNull UUID firstExerciseId, @NotNull UUID secondExerciseId) {}

    public record PlanSupersetRequest(UUID partnerPlanExerciseId) {}

    /** A finished session's numbers, and the last time this plan day was trained. */
    public record SummaryResponse(
            SummaryNumbers today, int skipped, List<String> prs, SummaryNumbers previous) {
        public static SummaryResponse of(com.dailyforge.workout.domain.SessionSummaryService.Summary s) {
            return s == null ? null : new SummaryResponse(SummaryNumbers.of(s.today()), s.skipped(), s.prs(), SummaryNumbers.of(s.previous()));
        }
    }

    public record SummaryNumbers(LocalDate date, int sets, int exercises, java.math.BigDecimal volumeKg, Integer minutes) {
        static SummaryNumbers of(com.dailyforge.workout.domain.SessionSummaryService.Numbers n) {
            return n == null ? null : new SummaryNumbers(n.date(), n.sets(), n.exercises(), n.volumeKg(), n.minutes());
        }
    }

    public record SkipRequest(com.dailyforge.workout.domain.SkipReason reason) {}

    /** "Last time: 4 x 8 at 60 kg, every set on target. Try 62.5 kg." */
    public record ProgressionResponse(
            LocalDate lastDate,
            BigDecimal lastWeightKg,
            int lastSets,
            int lastReps,
            BigDecimal suggestedWeightKg,
            boolean perHand,
            /** Set when the step is more time or distance (weight stays): seconds or metres. */
            Integer suggestedAmount) {
        public static ProgressionResponse of(com.dailyforge.workout.domain.ProgressionCalculator.Suggestion s) {
            return s == null
                    ? null
                    : new ProgressionResponse(
                            s.lastDate(), s.lastWeightKg(), s.lastSets(), s.lastReps(), s.suggestedWeightKg(), s.perHand(),
                            s.suggestedAmount());
        }
    }

    public record SessionResponse(
            UUID id,
            LocalDate date,
            UUID planId,
            Integer dayIndex,
            boolean completed,
            List<ExerciseBoardEntry> exercises,
            /** This week is a deload: the targets above are already halved. */
            boolean deload,
            /** Once the session is complete: its summary; null before that. */
            SummaryResponse summary) {}

    public record DeloadRequest(@NotNull LocalDate date, @NotNull Boolean deload) {}

    public record DeloadResponse(LocalDate weekStart, boolean deload) {}

    /** A set write returns the affected set plus the points envelope (spec §7). */
    public record SetWriteResponse(SetResponse set, PointsEnvelope points) {
        public static SetWriteResponse of(WorkoutSet set, PointsResult result) {
            return new SetWriteResponse(SetResponse.of(set), PointsEnvelope.of(result));
        }
    }

    /** Marking an exercise complete can finish the whole session, which is a celebration. */
    public record CompletionResponse(PointsEnvelope points) {
        public static CompletionResponse of(PointsResult result) {
            return new CompletionResponse(PointsEnvelope.of(result));
        }
    }

    public record DeleteSetResponse(PointsEnvelope points) {
        public static DeleteSetResponse of(PointsResult result) {
            return new DeleteSetResponse(PointsEnvelope.of(result));
        }
    }

    // ---------------------------------------------------------------- weekly volume

    /** {@code min}/{@code max}: the muscle's weekly target (null for a muscle without one). */
    public record MuscleSetsResponse(String group, int sets, Integer min, Integer max, String targetSource) {}

    /** Sets per primary muscle for one Monday-to-Sunday week, plus the usual target band. */
    /**
     * Sets per muscle this week against each main muscle's own target. Reaching a minimum
     * pays {@code pointsPerMuscle}; every main muscle reaching it pays {@code allBonus}.
     */
    public record WeeklyVolumeResponse(
            LocalDate weekStart,
            LocalDate weekEnd,
            List<MuscleSetsResponse> muscles,
            int reached,
            int mainMuscles,
            int pointsPerMuscle,
            int allBonus) {
        public static WeeklyVolumeResponse of(
                com.dailyforge.workout.domain.WeeklyVolumeService.WeeklyVolume v,
                java.util.Map<String, com.dailyforge.workout.domain.MuscleTargetService.Target> targets,
                int pointsPerMuscle,
                int allBonus) {
            List<MuscleSetsResponse> rows = v.muscles().stream()
                    .map(m -> {
                        var t = targets.get(m.group());
                        return t == null
                                ? new MuscleSetsResponse(m.group(), m.sets(), null, null, null)
                                : new MuscleSetsResponse(m.group(), m.sets(), t.min(), t.max(), t.source());
                    })
                    .toList();
            // Muscles with no target (min 0) don't count either way.
            int reached = (int) rows.stream().filter(r -> r.min() != null && r.min() > 0 && r.sets() >= r.min()).count();
            int targeted = (int) targets.values().stream().filter(t -> t.min() > 0).count();
            return new WeeklyVolumeResponse(
                    v.weekStart(), v.weekEnd(), rows, reached, targeted, pointsPerMuscle, allBonus);
        }
    }
}
