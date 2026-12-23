package com.dailyforge.workout.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.workout.repo.PlanExerciseRepository;
import com.dailyforge.workout.repo.WorkoutPlanRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plans, their days, and which exercises sit on which day (spec §8.2). Day 0 is the
 * Extras bucket: exercises attached to a plan but not yet placed on a real day.
 */
@Service
public class WorkoutPlanService {

    /** The name of a short workout that can replace any day's (home plans, 2026-12-23). */
    static final String BUSY_DAY = "Busy day";

    private final com.dailyforge.workout.repo.WorkoutSetRepository sets;

    private final WorkoutPlanRepository plans;
    private final PlanExerciseRepository planExercises;
    private final ExerciseService exerciseService;

    public WorkoutPlanService(
            WorkoutPlanRepository plans, PlanExerciseRepository planExercises, ExerciseService exerciseService,
            com.dailyforge.workout.repo.WorkoutSetRepository sets) {
        this.sets = sets;
        this.plans = plans;
        this.planExercises = planExercises;
        this.exerciseService = exerciseService;
    }

    @Transactional(readOnly = true)
    public List<WorkoutPlan> listActive(UUID userId) {
        return plans.findAllByUserIdAndArchivedAtIsNullOrderByCreatedAtAsc(userId);
    }

    @Transactional(readOnly = true)
    public List<WorkoutPlan> listArchived(UUID userId) {
        return plans.findAllByUserIdAndArchivedAtIsNotNullOrderByCreatedAtAsc(userId);
    }

    @Transactional
    public WorkoutPlan create(UUID userId, String name, int dayCount) {
        // The first plan a user ever creates becomes active by default — a plan the
        // tracker has nothing to preselect is a worse first run than one that guesses.
        boolean makeActive = plans.findAllByUserIdAndArchivedAtIsNullOrderByCreatedAtAsc(userId).isEmpty();
        WorkoutPlan plan = WorkoutPlan.create(userId, name, dayCount, makeActive);
        return plans.save(plan);
    }

    @Transactional
    public WorkoutPlan update(UUID id, UUID userId, String name, Boolean active) {
        WorkoutPlan plan = requireOwned(id, userId);
        if (name != null) {
            plan.rename(name);
        }
        if (Boolean.TRUE.equals(active)) {
            deactivateAllExcept(userId, id);
            plan.activate();
        } else if (Boolean.FALSE.equals(active)) {
            plan.deactivate();
        }
        return plans.save(plan);
    }

    @Transactional
    public WorkoutPlan relabelDay(UUID id, UUID userId, int dayIndex, String label) {
        WorkoutPlan plan = requireOwned(id, userId);
        requireValidDayIndex(plan, dayIndex);
        plan.relabelDay(dayIndex, label);
        return plans.save(plan);
    }

    @Transactional
    public void archive(UUID id, UUID userId) {
        WorkoutPlan plan = requireOwned(id, userId);
        plan.archive(Instant.now());
        plans.save(plan);
    }

    @Transactional
    public WorkoutPlan unarchive(UUID id, UUID userId) {
        WorkoutPlan plan = requireOwned(id, userId);
        plan.unarchive();
        return plans.save(plan);
    }

    @Transactional(readOnly = true)
    public List<PlanExercise> exercisesFor(UUID planId) {
        return planExercises.findAllByPlanIdOrderByDayIndexAscSortOrderAsc(planId);
    }

    @Transactional
    public PlanExercise addExercise(
            UUID planId, UUID userId, UUID exerciseId, int dayIndex, Integer targetSets, Integer targetReps, String notes) {
        WorkoutPlan plan = requireOwned(planId, userId);
        requireValidDayIndex(plan, dayIndex);
        exerciseService.requireVisible(exerciseId, userId); // 404s if it does not exist or is not this user's

        int nextSort =
                planExercises.findAllByPlanIdAndDayIndexOrderBySortOrderAsc(planId, dayIndex).stream()
                        .mapToInt(PlanExercise::getSortOrder)
                        .max()
                        .orElse(-1)
                        + 1;

        try {
            return planExercises.save(
                    PlanExercise.create(planId, exerciseId, dayIndex, nextSort, targetSets, targetReps, notes));
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw new ApiException(
                    com.dailyforge.common.error.ErrorCode.CONFLICT,
                    org.springframework.http.HttpStatus.CONFLICT,
                    "That exercise is already on this day.");
        }
    }

    @Transactional
    public void removeExercise(UUID planId, UUID userId, UUID planExerciseId) {
        requireOwned(planId, userId);
        PlanExercise pe =
                planExercises.findByIdAndPlanId(planExerciseId, planId).orElseThrow(() -> ApiException.notFound("That exercise"));
        planExercises.delete(pe);
    }

    /**
     * Replaces one exercise in the plan with another, in the same day and place, keeping
     * its rep range, rest and notes; {@code targetSets} null keeps the sets too. Logs stay
     * with their exercise, so the old one's history is untouched.
     */
    @Transactional
    public PlanExercise replaceExercise(UUID planId, UUID userId, UUID planExerciseId, UUID newExerciseId, Integer targetSets) {
        requireOwned(planId, userId);
        exerciseService.requireVisible(newExerciseId, userId);
        PlanExercise old =
                planExercises.findByIdAndPlanId(planExerciseId, planId).orElseThrow(() -> ApiException.notFound("That exercise"));
        if (old.getExerciseId().equals(newExerciseId)) {
            return old;
        }
        boolean already = planExercises.findAllByPlanIdAndDayIndexOrderBySortOrderAsc(planId, old.getDayIndex()).stream()
                .anyMatch(pe -> pe.getExerciseId().equals(newExerciseId));
        if (already) {
            throw new ApiException(
                    com.dailyforge.common.error.ErrorCode.CONFLICT,
                    org.springframework.http.HttpStatus.CONFLICT,
                    "That exercise is already on this day.");
        }
        PlanExercise next = PlanExercise.create(
                planId, newExerciseId, old.getDayIndex(), old.getSortOrder(),
                targetSets != null ? targetSets : old.getTargetSets(), old.getTargetReps(), old.getNotes());
        next.updateRestSeconds(old.getRestSeconds());
        next.updateTargetRepsMax(old.getTargetRepsMax());
        next.setSupersetKey(old.getSupersetKey());
        next.setSwaps(rotatedSwaps(old, newExerciseId));
        planExercises.delete(old);
        planExercises.flush();
        return planExercises.saveAndFlush(next);
    }

    /**
     * After a replace, the exercise moved off becomes the closest swap, so switching back is
     * one tap; the rest keep their order and the one picked drops out. Squat with swaps
     * [Smith machine squat, Hack squat], replaced by Hack squat: [Squat, Smith machine squat].
     */
    private List<String> rotatedSwaps(PlanExercise old, UUID newExerciseId) {
        String picked = exerciseService.findName(newExerciseId);
        List<String> next = new java.util.ArrayList<>();
        String oldName = exerciseService.findName(old.getExerciseId());
        if (oldName != null) {
            next.add(oldName);
        }
        for (String s : old.getSwaps()) {
            if (picked == null || !s.equalsIgnoreCase(picked)) {
                next.add(s);
            }
        }
        return next;
    }

    /** Sets a plan exercise's two stand-ins, closest first; an empty list clears them. */
    @Transactional
    public PlanExercise setSwaps(UUID planId, UUID userId, UUID planExerciseId, List<String> swaps) {
        requireOwned(planId, userId);
        PlanExercise pe =
                planExercises.findByIdAndPlanId(planExerciseId, planId).orElseThrow(() -> ApiException.notFound("That exercise"));
        pe.setSwaps(swaps);
        return planExercises.save(pe);
    }

    /** Moves one exercise placement to another day — the "Swap" action (spec §8.2/§8.3). */
    @Transactional
    public PlanExercise moveExercise(UUID planId, UUID userId, UUID planExerciseId, int toDayIndex) {
        WorkoutPlan plan = requireOwned(planId, userId);
        requireValidDayIndex(plan, toDayIndex);
        PlanExercise pe =
                planExercises.findByIdAndPlanId(planExerciseId, planId).orElseThrow(() -> ApiException.notFound("That exercise"));

        int nextSort =
                planExercises.findAllByPlanIdAndDayIndexOrderBySortOrderAsc(planId, toDayIndex).stream()
                        .mapToInt(PlanExercise::getSortOrder)
                        .max()
                        .orElse(-1)
                        + 1;
        clearSuperset(planId, pe); // a superset is within one day
        pe.moveTo(toDayIndex, nextSort);
        return planExercises.save(pe);
    }

    /**
     * Pairs two exercises of one plan day as a superset, kept in the plan; a null partner
     * unpairs it (and its partner). Pairs only.
     */
    @Transactional
    public void setSuperset(UUID planId, UUID userId, UUID planExerciseId, UUID partnerPlanExerciseId) {
        requireOwned(planId, userId);
        PlanExercise pe =
                planExercises.findByIdAndPlanId(planExerciseId, planId).orElseThrow(() -> ApiException.notFound("That exercise"));
        if (partnerPlanExerciseId == null) {
            clearSuperset(planId, pe);
            return;
        }
        PlanExercise partner =
                planExercises.findByIdAndPlanId(partnerPlanExerciseId, planId).orElseThrow(() -> ApiException.notFound("That exercise"));
        if (pe.getId().equals(partner.getId()) || pe.getDayIndex() != partner.getDayIndex()) {
            throw ApiException.outOfRange("partnerPlanExerciseId", "Pair it with another exercise on the same day.");
        }
        if (isPaired(planId, pe) || isPaired(planId, partner)) {
            throw ApiException.outOfRange("partnerPlanExerciseId", "One of them is already in a superset. Unpair it first.");
        }
        UUID key = UUID.randomUUID();
        pe.setSupersetKey(key);
        partner.setSupersetKey(key);
        planExercises.save(pe);
        planExercises.save(partner);
    }

    /** Paired: another row of the same day shares its key (a lone key left by a removed partner doesn't count). */
    private boolean isPaired(UUID planId, PlanExercise pe) {
        return pe.getSupersetKey() != null
                && planExercises.findAllByPlanIdAndDayIndexOrderBySortOrderAsc(planId, pe.getDayIndex()).stream()
                        .anyMatch(o -> !o.getId().equals(pe.getId()) && pe.getSupersetKey().equals(o.getSupersetKey()));
    }

    private void clearSuperset(UUID planId, PlanExercise pe) {
        UUID key = pe.getSupersetKey();
        if (key == null) {
            return;
        }
        for (PlanExercise o : planExercises.findAllByPlanIdAndDayIndexOrderBySortOrderAsc(planId, pe.getDayIndex())) {
            if (key.equals(o.getSupersetKey())) {
                o.setSupersetKey(null);
                planExercises.save(o);
            }
        }
        pe.setSupersetKey(null);
    }

    @Transactional
    public PlanExercise updateExercise(
            UUID planId, UUID userId, UUID planExerciseId, Integer targetSets, Integer targetReps, String notes) {
        requireOwned(planId, userId);
        PlanExercise pe =
                planExercises.findByIdAndPlanId(planExerciseId, planId).orElseThrow(() -> ApiException.notFound("That exercise"));
        pe.updateTargets(targetSets, targetReps, notes);
        return planExercises.save(pe);
    }

    /**
     * Targets, rep range and rest time, replaced together — the forms that edit them
     * always send all of them. A range whose top equals its bottom is stored as a single
     * number.
     */
    @Transactional
    public PlanExercise updateExercise(
            UUID planId,
            UUID userId,
            UUID planExerciseId,
            Integer targetSets,
            Integer targetReps,
            Integer targetRepsMax,
            String notes,
            Integer restSeconds) {
        if (restSeconds != null && (restSeconds < 0 || restSeconds > 900)) {
            throw ApiException.outOfRange("restSeconds", "Rest must be between 0 and 900 seconds.");
        }
        if (targetRepsMax != null && targetReps != null && targetRepsMax < targetReps) {
            throw ApiException.outOfRange("targetRepsMax", "The top of the rep range can't be below the bottom.");
        }
        Integer max = targetRepsMax != null && targetRepsMax.equals(targetReps) ? null : targetRepsMax;
        PlanExercise pe = updateExercise(planId, userId, planExerciseId, targetSets, targetReps, notes);
        pe.updateRestSeconds(restSeconds);
        pe.updateTargetRepsMax(targetReps == null ? null : max);
        return planExercises.save(pe);
    }

    /**
     * Which plan day to show for {@code date}: the day already trained on that date if
     * any; otherwise the day after the last one trained (wrapping after the last day);
     * Day 1 for a plan never trained. Rest days have no logs, so they never move it, and
     * neither does the Spare day (day 0): it is extra, not a plan day (owner decision).
     * A day named "Busy day" is never suggested: it stands in for the workout that was due,
     * so the day after it is the one after that workout.
     */
    @Transactional(readOnly = true)
    public int suggestedDay(UUID planId, UUID userId, LocalDate date) {
        WorkoutPlan plan = requireOwned(planId, userId);
        var rows = sets.findLoggedPlanDays(userId, planId, date, org.springframework.data.domain.PageRequest.of(0, 1));
        if (rows.isEmpty()) {
            return 1;
        }
        LocalDate lastDate = (LocalDate) rows.get(0)[0];
        int lastDay = ((Number) rows.get(0)[1]).intValue();
        if (lastDate.equals(date)) {
            return lastDay;
        }
        List<Integer> real = java.util.stream.IntStream.rangeClosed(1, plan.getDayCount())
                .filter(d -> !isBusy(plan, d)).boxed().toList();
        if (real.isEmpty()) {
            return 1;
        }
        // One step for the last real workout, and one for each busy day since.
        int step = 1;
        if (isBusy(plan, lastDay)) {
            java.util.Map<LocalDate, Integer> dayOn = new java.util.LinkedHashMap<>();
            sets.findLoggedPlanDays(userId, planId, date, org.springframework.data.domain.PageRequest.of(0, 500))
                    .forEach(r -> dayOn.putIfAbsent((LocalDate) r[0], ((Number) r[1]).intValue()));
            step = 0;
            lastDay = 0;
            for (int day : dayOn.values()) {
                step++;
                if (!isBusy(plan, day)) {
                    lastDay = day;
                    break;
                }
            }
            if (lastDay == 0) {
                step++; // only busy days so far: counted from before the first workout
            }
        }
        // -1 when there is none yet, so the first step lands on the first workout.
        return real.get(Math.floorMod(real.indexOf(lastDay) + step, real.size()));
    }

    private static boolean isBusy(WorkoutPlan plan, int day) {
        return day >= 1 && day <= plan.getDayCount() && BUSY_DAY.equalsIgnoreCase(plan.labelFor(day));
    }

    /** Reorders every exercise on one day to match the given sequence (keyboard-reachable per spec §8.2). */
    @Transactional
    public void reorderDay(UUID planId, UUID userId, int dayIndex, List<UUID> orderedPlanExerciseIds) {
        requireOwned(planId, userId);
        for (int i = 0; i < orderedPlanExerciseIds.size(); i++) {
            PlanExercise pe =
                    planExercises
                            .findByIdAndPlanId(orderedPlanExerciseIds.get(i), planId)
                            .orElseThrow(() -> ApiException.notFound("That exercise"));
            pe.updateSortOrder(i);
            planExercises.save(pe);
        }
    }

    public WorkoutPlan requireOwned(UUID id, UUID userId) {
        return plans.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("That plan"));
    }

    private void requireValidDayIndex(WorkoutPlan plan, int dayIndex) {
        if (dayIndex < 0 || dayIndex > plan.getDayCount()) {
            throw ApiException.outOfRange("dayIndex", "That day does not exist on this plan.");
        }
    }

    private void deactivateAllExcept(UUID userId, UUID keepId) {
        plans.findAllByUserIdAndArchivedAtIsNullOrderByCreatedAtAsc(userId).stream()
                .filter(p -> !p.getId().equals(keepId) && p.isActive())
                .forEach(
                        p -> {
                            p.deactivate();
                            plans.save(p);
                        });
    }
}
