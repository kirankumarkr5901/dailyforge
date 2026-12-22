package com.dailyforge.workout.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.ReconcileScope;
import com.dailyforge.workout.repo.PlanExerciseRepository;
import com.dailyforge.workout.repo.WorkoutSessionRepository;
import com.dailyforge.workout.repo.WorkoutSetRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Logging itself: opening a session, recording a set, and reversing that on delete.
 * Every mutation ends the same way — reconciling {@link ReconcileScope.ExercisePr} for
 * the affected exercise, since a single set changing can both earn its own point and
 * shift who holds the exercise's personal record (spec §5.3).
 */
@Service
public class WorkoutSetService {

    private final WorkoutSessionRepository sessions;
    private final WorkoutSetRepository sets;
    private final PlanExerciseRepository planExercises;
    private final ExerciseService exerciseService;
    private final PointsService points;
    private final PointsRuleConfigService ruleConfigs;
    private final DayService dayService;
    private final IdentityService identity;
    private final WorkoutCompletionService completions;
    private final SessionPlanService sessionPlan;
    private final DeloadService deload;

    public WorkoutSetService(
            WorkoutSessionRepository sessions,
            WorkoutSetRepository sets,
            PlanExerciseRepository planExercises,
            ExerciseService exerciseService,
            PointsService points,
            PointsRuleConfigService ruleConfigs,
            DayService dayService,
            IdentityService identity,
            WorkoutCompletionService completions,
            SessionPlanService sessionPlan,
            DeloadService deload) {
        this.sessions = sessions;
        this.sets = sets;
        this.planExercises = planExercises;
        this.exerciseService = exerciseService;
        this.points = points;
        this.ruleConfigs = ruleConfigs;
        this.dayService = dayService;
        this.identity = identity;
        this.completions = completions;
        this.sessionPlan = sessionPlan;
        this.deload = deload;
    }

    @Transactional
    public WorkoutSession getOrCreateSession(UUID userId, LocalDate date, UUID planId, Integer dayIndex) {
        requireEditableDate(userId, date);
        return sessions
                .findByUserIdAndOccurredOnAndPlanIdAndDayIndex(userId, date, planId, dayIndex)
                .orElseGet(() -> sessions.save(WorkoutSession.start(userId, date, planId, dayIndex)));
    }

    @Transactional(readOnly = true)
    public List<WorkoutSet> setsFor(UUID sessionId) {
        return sets.findAllBySessionIdAndDeletedAtIsNullOrderBySetNumberAsc(sessionId);
    }

    /** One entry per set, newest first — the exercise history view. */
    public record HistoryEntry(LocalDate date, WorkoutSet set) {}

    @Transactional(readOnly = true)
    public List<HistoryEntry> history(UUID userId, UUID exerciseId) {
        return sets.findHistory(userId, exerciseId).stream()
                .map(row -> new HistoryEntry((LocalDate) row[1], (WorkoutSet) row[0]))
                .toList();
    }

    /** A set write returns the set itself alongside the points envelope (spec §7). */
    public record SetWrite(WorkoutSet set, PointsResult points) {}

    @Transactional
    public SetWrite logSet(
            UUID userId,
            LocalDate date,
            UUID exerciseId,
            UUID planId,
            Integer dayIndex,
            BigDecimal enteredWeight,
            WeightMode weightMode,
            BigDecimal addedWeight,
            int reps) {
        return logSet(userId, date, exerciseId, planId, dayIndex, enteredWeight, weightMode, addedWeight, reps, null);
    }

    /**
     * As above, with the phone's own id for the set. A set sent again with an id this
     * user already logged (an offline set retried after its first send got through)
     * returns the saved set and changes nothing.
     */
    @Transactional
    public SetWrite logSet(
            UUID userId,
            LocalDate date,
            UUID exerciseId,
            UUID planId,
            Integer dayIndex,
            BigDecimal enteredWeight,
            WeightMode weightMode,
            BigDecimal addedWeight,
            int reps,
            UUID clientId) {
        return logSet(userId, date, exerciseId, planId, dayIndex, enteredWeight, weightMode, addedWeight, reps, clientId, null);
    }

    /** As above, with treadmill details, which are kept only on a treadmill or incline exercise. */
    @Transactional
    public SetWrite logSet(
            UUID userId,
            LocalDate date,
            UUID exerciseId,
            UUID planId,
            Integer dayIndex,
            BigDecimal enteredWeight,
            WeightMode weightMode,
            BigDecimal addedWeight,
            int reps,
            UUID clientId,
            CardioDetails cardio) {
        if (clientId != null) {
            var already = sets.findByUserIdAndClientId(userId, clientId);
            if (already.isPresent()) {
                return new SetWrite(already.get(), points.nothing(userId));
            }
        }
        requireEditableDate(userId, date);
        Exercise exercise = exerciseService.requireVisible(exerciseId, userId);
        checkSanityLimits(exercise, enteredWeight, addedWeight, reps);

        WorkoutSession session = getOrCreateSession(userId, date, planId, dayIndex);
        int setNumber = (int) sets.countBySessionIdAndExerciseIdAndDeletedAtIsNull(session.getId(), exerciseId) + 1;

        WorkoutSet set =
                WorkoutSet.log(session.getId(), exerciseId, exercise.getEquipment(), setNumber, enteredWeight, weightMode, addedWeight, reps);
        set.assignClientId(clientId);
        set.applyCardio(cardioFor(exercise, cardio));
        sets.save(set);

        PointsResult reconciled = points.reconcile(userId, new ReconcileScope.ExercisePr(userId, exerciseId));
        PointsResult completion = completeOnTarget(session, exerciseId, setNumber, userId);
        PointsResult week = points.reconcile(userId, muscleWeek(userId, session.getOccurredOn()));
        PointsResult bench = benchmarks(userId, exercise.getName());
        return new SetWrite(set, PointsResult.combine(List.of(reconciled, completion, week, bench)));
    }

    @Transactional
    public SetWrite updateSet(
            UUID userId, UUID setId, BigDecimal enteredWeight, WeightMode weightMode, BigDecimal addedWeight, int reps) {
        return updateSet(userId, setId, enteredWeight, weightMode, addedWeight, reps, null);
    }

    /** As above; null treadmill details leave the saved ones as they are. */
    @Transactional
    public SetWrite updateSet(
            UUID userId, UUID setId, BigDecimal enteredWeight, WeightMode weightMode, BigDecimal addedWeight, int reps,
            CardioDetails cardio) {
        WorkoutSet set = requireOwned(setId, userId);
        WorkoutSession session = requireSession(set.getSessionId());
        requireEditableDate(userId, session.getOccurredOn());
        Exercise exercise = exerciseService.requireVisible(set.getExerciseId(), userId);
        checkSanityLimits(exercise, enteredWeight, addedWeight, reps);

        set.apply(exercise.getEquipment(), enteredWeight, weightMode, addedWeight);
        set.updateReps(reps);
        if (cardio != null) {
            set.applyCardio(cardioFor(exercise, cardio));
        }
        sets.save(set);

        PointsResult result = points.reconcile(userId, new ReconcileScope.ExercisePr(userId, set.getExerciseId()));
        PointsResult week = points.reconcile(userId, muscleWeek(userId, dateOf(set)));
        PointsResult bench = benchmarks(userId, exercise.getName());
        return new SetWrite(set, PointsResult.combine(List.of(result, week, bench)));
    }

    @Transactional
    public PointsResult deleteSet(UUID userId, UUID setId) {
        WorkoutSet set = requireOwned(setId, userId);
        WorkoutSession session = requireSession(set.getSessionId());
        requireEditableDate(userId, session.getOccurredOn());

        set.softDelete(Instant.now());
        sets.save(set);

        PointsResult pr = points.reconcile(userId, new ReconcileScope.ExercisePr(userId, set.getExerciseId()));
        PointsResult week = points.reconcile(userId, muscleWeek(userId, dateOf(set)));
        String name = exerciseService.findName(set.getExerciseId());
        PointsResult bench = benchmarks(userId, name == null ? "" : name);
        return PointsResult.combine(List.of(pr, week, bench));
    }

    /** A set of a benchmark's exercise (bench, squat, pull-ups, dead hang) re-checks the benchmark rewards. */
    private PointsResult benchmarks(UUID userId, String exerciseName) {
        return com.dailyforge.goal.domain.BenchmarkService.feedsBenchmark(exerciseName)
                ? points.reconcile(userId, new ReconcileScope.Benchmark(userId))
                : points.nothing(userId);
    }

    /** The weekly sets-per-muscle targets for the week a set falls in. */
    private static ReconcileScope.MuscleWeek muscleWeek(UUID userId, java.time.LocalDate date) {
        return new ReconcileScope.MuscleWeek(userId, WeeklyVolumeService.mondayOf(date));
    }

    private java.time.LocalDate dateOf(WorkoutSet set) {
        return sessions.findById(set.getSessionId()).map(WorkoutSession::getOccurredOn).orElseThrow();
    }

    /**
     * The set that reaches the plan's target finishes the exercise. Only the set that
     * lands exactly on the target does it: once you reopen an exercise to do an extra
     * set, logging that set must not close it again behind your back.
     */
    private PointsResult completeOnTarget(WorkoutSession session, UUID exerciseId, int setNumber, UUID userId) {
        if (session.getPlanId() == null || session.getDayIndex() == null) {
            return points.nothing(userId);
        }
        boolean deloadWeek = deload.isDeload(userId, session.getOccurredOn());
        // A swapped-in exercise works to its slot's targets.
        boolean reachedTarget =
                sessionPlan.slots(session).stream()
                        .filter(slot -> slot.exerciseId().equals(exerciseId) && slot.planExercise().getTargetSets() != null)
                        .map(slot -> deloadWeek
                                ? DeloadService.deloadSets(slot.planExercise().getTargetSets())
                                : slot.planExercise().getTargetSets())
                        .anyMatch(target -> target == setNumber);
        // Finishing this exercise can finish the session, so its result carries that celebration.
        return reachedTarget ? completions.markComplete(session.getId(), exerciseId, userId) : points.nothing(userId);
    }

    /** The add-weight hint for an exercise on {@code date}, judged on the last day it was done before that. */
    @Transactional(readOnly = true)
    public java.util.Optional<ProgressionCalculator.Suggestion> progression(
            UUID userId, Exercise exercise, Integer targetSets, Integer targetReps, LocalDate date) {
        return progression(userId, exercise, targetSets, targetReps, targetReps, date);
    }

    /** {@code bottom}..{@code top}: the target range, in the exercise's unit. */
    @Transactional(readOnly = true)
    public java.util.Optional<ProgressionCalculator.Suggestion> progression(
            UUID userId, Exercise exercise, Integer targetSets, Integer bottom, Integer top, LocalDate date) {
        if (top == null) {
            return java.util.Optional.empty();
        }
        return sets.findLastDateBefore(userId, exercise.getId(), date)
                .flatMap(last -> ProgressionCalculator.suggest(exercise.getMeasure(),
                        exercise.getEquipment(), targetSets, bottom, top, last, sets.findOnDate(userId, exercise.getId(), last)));
    }

    /** No better set in 4 weeks than in the 4 weeks before (see {@link StallDetector}). Cardio never stalls. */
    @Transactional(readOnly = true)
    public boolean stalled(UUID userId, Exercise exercise, LocalDate date) {
        if (exercise.getKind() == ExerciseKind.CARDIO) {
            return false;
        }
        LocalDate oldest = date.minusDays(StallDetector.WINDOW_DAYS + StallDetector.BASELINE_DAYS);
        List<StallDetector.DatedSet> history = new java.util.ArrayList<>();
        for (Object[] row : sets.findHistory(userId, exercise.getId())) {
            LocalDate on = (LocalDate) row[1];
            if (on.isBefore(oldest)) {
                break; // newest first
            }
            WorkoutSet s = (WorkoutSet) row[0];
            history.add(new StallDetector.DatedSet(on, s.getTotalWeightKg(), s.getReps()));
        }
        return StallDetector.stalled(history, date);
    }

    /**
     * "Recent PR": the best set from the last day this exercise was done before
     * {@code date}. Doing chest press on Monday and again on Thursday, Thursday's card
     * shows Monday's best, so today's sets have something concrete to beat.
     */
    @Transactional(readOnly = true)
    public PrView lastSessionBest(UUID userId, UUID exerciseId, LocalDate date) {
        return sets.findLastDateBefore(userId, exerciseId, date)
                .flatMap(last -> sets.findOnDate(userId, exerciseId, last).stream()
                        .max(java.util.Comparator.comparing(WorkoutSet::getTotalWeightKg)
                                .thenComparingInt(WorkoutSet::getReps))
                        .map(best -> new PrView(best.getTotalWeightKg(), best.getReps(), last, perHand(best))))
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public PrView lifetimePr(UUID userId, UUID exerciseId) {
        return sets.findBestLifetime(userId, exerciseId).stream().findFirst().map(this::toView).orElse(null);
    }

    /** The best set of an exercise logged on or after {@code since}: an exercise goal's progress. */
    @Transactional(readOnly = true)
    public PrView bestSince(UUID userId, UUID exerciseId, LocalDate since) {
        return sets.findBestRecent(userId, exerciseId, since).stream().findFirst().map(this::toView).orElse(null);
    }

    /** The heaviest weight lifted between two dates, inclusive; null when there is none. */
    @Transactional(readOnly = true)
    public BigDecimal heaviestKg(UUID userId, UUID exerciseId, LocalDate from, LocalDate to) {
        return from.isAfter(to) ? null : sets.findHeaviest(userId, exerciseId, from, to);
    }

    /** How many days between two dates, inclusive, had at least one set logged. */
    @Transactional(readOnly = true)
    public int trainingDayCount(UUID userId, LocalDate from, LocalDate to) {
        return from.isAfter(to) ? 0 : sets.findTrainingDays(userId, from, to).size();
    }

    private PrView toView(WorkoutSet set) {
        LocalDate occurredOn = requireSession(set.getSessionId()).getOccurredOn();
        return new PrView(set.getTotalWeightKg(), set.getReps(), occurredOn, perHand(set));
    }

    private static boolean perHand(WorkoutSet set) {
        return set.getWeightMode() == WeightMode.SINGLE;
    }

    private static CardioDetails cardioFor(Exercise exercise, CardioDetails cardio) {
        if (cardio == null || !CardioDetails.appliesTo(exercise)) return CardioDetails.NONE;
        cardio.check();
        return cardio;
    }

    private void checkSanityLimits(Exercise exercise, BigDecimal enteredWeight, BigDecimal addedWeight, int reps) {
        Equipment equipment = exercise.getEquipment();
        var limits = ruleConfigs.getSystemDefault("SANITY_LIMITS");
        int maxWeight = limits.getInt("setMaxWeightKg");
        // Reps, seconds or metres: each its own ceiling (a plank can run past any rep limit).
        int maxReps = exercise.getMeasure().maxPerSet(limits.getInt("setMaxReps"));

        // A bodyweight exercise's enteredWeight never enters totalWeightKg (spec §5.5) —
        // only addedWeight does — so only addedWeight is worth bounding for one.
        BigDecimal weight =
                equipment == Equipment.BODYWEIGHT
                        ? BigDecimal.ZERO
                        : (enteredWeight == null ? BigDecimal.ZERO : enteredWeight);
        BigDecimal added = addedWeight == null ? BigDecimal.ZERO : addedWeight;
        if (weight.compareTo(BigDecimal.valueOf(maxWeight)) > 0 || added.compareTo(BigDecimal.valueOf(maxWeight)) > 0) {
            throw ApiException.outOfRange("weight", "That looks out of range. Check the weight.");
        }
        if (reps < 0 || reps > maxReps) {
            throw ApiException.outOfRange("reps", switch (exercise.getMeasure()) {
                case TIME -> "That looks out of range. Check the seconds.";
                case DISTANCE -> "That looks out of range. Check the metres.";
                case REPS -> "That looks out of range. Check the reps.";
            });
        }
    }

    private void requireEditableDate(UUID userId, LocalDate date) {
        ZoneId zone = identity.zoneOf(userId);
        var window = ruleConfigs.getSystemDefault("EDIT_WINDOW");
        int generalDays = window.getInt("generalDays");
        if (!dayService.isWithinEditWindow(date, zone, generalDays)) {
            throw new ApiException(ErrorCode.ENTRY_LOCKED, HttpStatus.FORBIDDEN, "This day can no longer be changed.");
        }
    }

    /** Public so the controller can read the current version for the stale-write check. */
    public WorkoutSet requireOwned(UUID setId, UUID userId) {
        return sets.findByIdAndUserId(setId, userId).orElseThrow(() -> ApiException.notFound("That set"));
    }

    private WorkoutSession requireSession(UUID sessionId) {
        return sessions.findById(sessionId).orElseThrow(() -> ApiException.notFound("That session"));
    }

    /**
     * A best set. Records compare the total weight (both hands for a per-hand set);
     * {@code perHand} lets the card show it as "2 × each hand" (owner request).
     */
    public record PrView(BigDecimal totalWeightKg, int reps, LocalDate achievedOn, boolean perHand) {}
}
