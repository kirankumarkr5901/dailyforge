package com.dailyforge.workout.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.workout.repo.ExerciseRepository;
import com.dailyforge.workout.repo.PlanExerciseRepository;
import com.dailyforge.workout.repo.WorkoutExerciseCompletionRepository;
import com.dailyforge.workout.repo.WorkoutSetRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The read model behind {@code GET /workouts/session} (spec §8.3): one call, every
 * exercise for the day with its sets and both PR figures, grouped the way the tracker
 * renders log cards. A planned session's exercise list comes from the plan day itself
 * (so an exercise with zero sets still shows up, ready to log); a freeform session's
 * list is whatever has actually been logged, since there is no plan to enumerate from.
 */
@Service
public class WorkoutBoardService {

    private final WorkoutSetService setService;
    private final PlanExerciseRepository planExercises;
    private final ExerciseRepository exercises;
    private final DayService dayService;
    private final IdentityService identity;
    private final WorkoutExerciseCompletionRepository completions;
    private final DeloadService deload;
    private final SessionPlanService sessionPlan;

    public WorkoutBoardService(
            WorkoutSetService setService,
            PlanExerciseRepository planExercises,
            ExerciseRepository exercises,
            DayService dayService,
            IdentityService identity,
            WorkoutExerciseCompletionRepository completions,
            DeloadService deload,
            SessionPlanService sessionPlan) {
        this.setService = setService;
        this.planExercises = planExercises;
        this.exercises = exercises;
        this.dayService = dayService;
        this.identity = identity;
        this.completions = completions;
        this.deload = deload;
        this.sessionPlan = sessionPlan;
    }

    /**
     * {@code completedAt} is null until the user says they are finished with this
     * exercise. It is the third state the board needs: sets logged means work started,
     * not work finished.
     */
    public record BoardExercise(
            Exercise exercise,
            List<WorkoutSet> sets,
            WorkoutSetService.PrView recentPr,
            WorkoutSetService.PrView lifetimePr,
            java.time.Instant completedAt,
            /** Skipped for this session (completedAt is set too: it counts as finished). */
            boolean skipped,
            SkipReason skipReason,
            /** From the plan day; null on a freeform session or when no target was set. */
            Integer targetSets,
            Integer targetReps,
            Integer targetRepsMax,
            String notes,
            /** Present only when last time hit every target: time to go up in weight. */
            ProgressionCalculator.Suggestion progression,
            UUID planExerciseId,
            Integer restSeconds,
            /** No improvement in 4 weeks; never during or right after a deload week. */
            boolean stalled,
            /** Swapped in for today in place of this planned exercise; null when not a swap. */
            Exercise swappedFrom,
            /** Its superset partner today, or null. */
            SessionPlanService.Partner superset,
            /** The plan's stand-ins, closest first; empty once swapped today or when none. */
            List<String> planSwaps) {}

    @Transactional(readOnly = true)
    public List<BoardExercise> board(UUID userId, WorkoutSession session) {
        ZoneId zone = dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
        LocalDate today = dayService.today(zone);

        List<WorkoutSet> loggedSets = setService.setsFor(session.getId());
        boolean deloadWeek = deload.isDeload(userId, session.getOccurredOn());
        // A deload is lighter on purpose: this week and the week after it never count as a stall.
        boolean checkStalls = !deloadWeek && !deload.isDeload(userId, session.getOccurredOn().minusWeeks(1));
        Map<UUID, WorkoutExerciseCompletion> completionOf =
                completions.findAllBySessionId(session.getId()).stream()
                        .collect(java.util.stream.Collectors.toMap(WorkoutExerciseCompletion::getExerciseId, c -> c));

        Set<UUID> exerciseIds = new LinkedHashSet<>();
        Map<UUID, PlanExercise> planned = new java.util.HashMap<>();
        Map<UUID, UUID> swappedFrom = new java.util.HashMap<>();
        // Today's plan, with any swap applied: the substitute takes the slot and its targets.
        for (SessionPlanService.Slot slot : sessionPlan.slots(session)) {
            exerciseIds.add(slot.exerciseId());
            planned.put(slot.exerciseId(), slot.planExercise());
            if (slot.swappedFrom() != null) {
                swappedFrom.put(slot.exerciseId(), slot.swappedFrom());
            }
        }
        Map<UUID, SessionPlanService.Partner> partners = sessionPlan.partners(session);
        loggedSets.forEach(s -> exerciseIds.add(s.getExerciseId()));

        List<BoardExercise> board = new ArrayList<>();
        for (UUID exerciseId : exerciseIds) {
            Exercise exercise = exercises.findById(exerciseId).orElse(null);
            if (exercise == null) {
                continue;
            }
            List<WorkoutSet> sets = loggedSets.stream().filter(s -> s.getExerciseId().equals(exerciseId)).toList();
            PlanExercise pe = planned.get(exerciseId);
            Integer plannedSets = pe == null ? null : pe.getTargetSets();
            Integer targetSets = deloadWeek ? DeloadService.deloadSets(plannedSets) : plannedSets;
            Integer targetReps = pe == null ? null : pe.getTargetReps();
            Integer targetRepsMax = pe == null ? null : pe.getTargetRepsMax();
            // "Reps, then weight": the hint waits for every set to reach the TOP of the range.
            Integer repsToProgress = pe == null ? null : pe.repsToProgress();
            board.add(
                    new BoardExercise(
                            exercise,
                            sets,
                            setService.lastSessionBest(userId, exerciseId, session.getOccurredOn()),
                            setService.lifetimePr(userId, exerciseId),
                            completionOf.containsKey(exerciseId) ? completionOf.get(exerciseId).getCompletedAt() : null,
                            completionOf.containsKey(exerciseId) && completionOf.get(exerciseId).isSkipped(),
                            completionOf.containsKey(exerciseId) ? completionOf.get(exerciseId).getSkipReason() : null,
                            targetSets,
                            targetReps,
                            targetRepsMax,
                            pe == null ? null : pe.getNotes(),
                            // A deload week goes lighter on purpose: no nudge to add weight.
                            deloadWeek
                                    ? null
                                    : setService
                                            .progression(userId, exercise, targetSets, targetReps, repsToProgress, session.getOccurredOn())
                                            .orElse(null),
                            pe == null ? null : pe.getId(),
                            pe == null ? null : pe.getRestSeconds(),
                            checkStalls && setService.stalled(userId, exercise, session.getOccurredOn()),
                            swappedFrom.containsKey(exerciseId) ? exercises.findById(swappedFrom.get(exerciseId)).orElse(null) : null,
                            partners.get(exerciseId),
                            pe == null || swappedFrom.containsKey(exerciseId) ? List.of() : pe.getSwaps()));
        }
        return board;
    }
}
