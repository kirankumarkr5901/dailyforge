package com.dailyforge.workout.domain;

import com.dailyforge.ai.AiAccess;
import com.dailyforge.workout.repo.ExerciseRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The owner's 5-day plan (Push, Pull, Legs, Upper, Lower), given once to every invited user
 * (on the server's AI_ALLOWED_EMAILS list) and made their active plan (owner request).
 * Exercises already in their library are reused by name; missing ones are created with the
 * plan's exact main and helper muscles. Runs and rest days live in Runs, not in the plan.
 */
@Service
public class StarterPlanService {

    private static final Logger log = LoggerFactory.getLogger(StarterPlanService.class);

    static final String CODE = "five-day-2026-12";
    static final String NAME = "5-day training plan";
    static final List<String> DAYS = List.of("Push", "Pull", "Legs", "Upper", "Lower");

    /** One line of the plan. {@code alias}: the shared catalogue's name for the same exercise, if any. */
    record Line(
            int day,
            String name,
            Equipment equipment,
            int sets,
            int reps,
            int repsMax,
            int rest,
            String notes,
            List<String> main,
            List<String> helps,
            String alias) {

        ExerciseMeasure measure() {
            return switch (name) {
                case "Side plank" -> ExerciseMeasure.TIME;
                case "Farmer's carry" -> ExerciseMeasure.DISTANCE;
                default -> ExerciseMeasure.REPS;
            };
        }
    }

    private static Line l(int day, String name, Equipment eq, int sets, int reps, int max, int rest, String notes,
            List<String> main, List<String> helps) {
        return new Line(day, name, eq, sets, reps, max, rest, notes, main, helps, null);
    }

    private static Line a(int day, String name, String alias, Equipment eq, int sets, int reps, int max, int rest,
            String notes, List<String> main, List<String> helps) {
        return new Line(day, name, eq, sets, reps, max, rest, notes, main, helps, alias);
    }

    static final List<Line> PLAN = List.of(
            // Day 1: Push
            a(1, "Flat barbell bench press", "Bench press", Equipment.BARBELL, 4, 5, 8, 180, null,
                    List.of("chest"), List.of("front_delts", "triceps")),
            a(1, "Seated dumbbell shoulder press", "Dumbbell shoulder press", Equipment.DUMBBELL, 3, 8, 10, 120, null,
                    List.of("front_delts"), List.of("side_delts", "triceps", "upper_traps")),
            l(1, "Pec deck", Equipment.MACHINE, 3, 12, 15, 60, "Or flat dumbbell fly. Work the stretch.",
                    List.of("chest"), List.of()),
            l(1, "Dumbbell lateral raise", Equipment.DUMBBELL, 4, 12, 20, 45, null,
                    List.of("side_delts"), List.of("rotator_cuff")),
            a(1, "Bar dips", "Dip", Equipment.BODYWEIGHT, 3, 8, 12, 120, null,
                    List.of("triceps"), List.of("chest", "front_delts")),
            l(1, "Overhead cable triceps extension", Equipment.CABLE, 3, 10, 15, 75, "Long head.",
                    List.of("triceps"), List.of()),
            l(1, "Cable external rotation", Equipment.CABLE, 2, 12, 15, 45, "Per arm.",
                    List.of("rotator_cuff"), List.of("rear_delts")),
            l(1, "Dead bug", Equipment.BODYWEIGHT, 2, 8, 8, 45, "Core finisher: 8 per side.",
                    List.of("abs"), List.of("hip_flexors")),
            // Day 2: Pull
            l(2, "Pull-ups", Equipment.BODYWEIGHT, 4, 6, 10, 150, "Add weight past 10 reps; band-assist below 6.",
                    List.of("lats"), List.of("biceps", "mid_back", "forearms")),
            l(2, "Chest-supported row", Equipment.MACHINE, 4, 8, 12, 120, null,
                    List.of("mid_back"), List.of("rear_delts", "lats", "biceps")),
            l(2, "Cable straight-arm pulldown", Equipment.CABLE, 3, 12, 15, 60, null,
                    List.of("lats"), List.of()),
            l(2, "Reverse pec deck", Equipment.MACHINE, 3, 15, 20, 45, null,
                    List.of("rear_delts"), List.of("mid_back")),
            l(2, "EZ-bar preacher curl", Equipment.BARBELL, 3, 8, 12, 90, null,
                    List.of("biceps"), List.of("forearms")),
            l(2, "Hammer curl", Equipment.DUMBBELL, 3, 10, 12, 60, null,
                    List.of("biceps", "forearms"), List.of()),
            l(2, "Wrist curl + reverse wrist curl", Equipment.DUMBBELL, 2, 15, 20, 45,
                    "Superset: 15-20 of each, 45 s rest per pair.", List.of("forearms"), List.of()),
            l(2, "Side plank", Equipment.BODYWEIGHT, 2, 30, 45, 30, "Core finisher: per side.",
                    List.of("obliques"), List.of("lower_back", "glute_med")),
            // Day 3: Legs
            a(3, "Back squat", "Squat", Equipment.BARBELL, 4, 5, 8, 180, null,
                    List.of("quads"), List.of("glutes", "adductors", "lower_back")),
            l(3, "Walking lunges", Equipment.DUMBBELL, 3, 8, 10, 90, "Per leg. Reverse lunges work too.",
                    List.of("quads", "glutes"), List.of("glute_med", "adductors")),
            l(3, "Standing single-leg curl", Equipment.MACHINE, 3, 10, 12, 60, "Per leg.",
                    List.of("hamstrings"), List.of("calves")),
            l(3, "Hip adduction machine", Equipment.MACHINE, 3, 12, 15, 60, null,
                    List.of("adductors"), List.of()),
            l(3, "Standing calf raise", Equipment.MACHINE, 4, 8, 12, 75, "2 s pause at the bottom.",
                    List.of("calves"), List.of()),
            l(3, "Tibialis raise", Equipment.BODYWEIGHT, 2, 15, 20, 45, "Back against a wall.",
                    List.of("tibialis"), List.of()),
            l(3, "Cable crunch", Equipment.CABLE, 3, 10, 15, 60, null,
                    List.of("abs"), List.of("obliques")),
            l(3, "Pallof press", Equipment.CABLE, 2, 10, 10, 30, "Core finisher: 10 per side.",
                    List.of("obliques"), List.of("abs")),
            // Day 4: Upper
            a(4, "Incline dumbbell press", "Incline dumbbell press", Equipment.DUMBBELL, 4, 6, 10, 150, "30° bench.",
                    List.of("chest"), List.of("front_delts", "triceps")),
            l(4, "Neutral-grip lat pulldown", Equipment.MACHINE, 3, 8, 12, 120, null,
                    List.of("lats"), List.of("biceps")),
            a(4, "Seated cable row", "Seated cable row", Equipment.CABLE, 3, 10, 12, 90, null,
                    List.of("mid_back"), List.of("lats", "rear_delts", "biceps")),
            l(4, "Low-to-high cable fly", Equipment.CABLE, 2, 12, 15, 60, null,
                    List.of("chest"), List.of("front_delts")),
            l(4, "Single-arm cable lateral raise", Equipment.CABLE, 4, 12, 20, 45, null,
                    List.of("side_delts"), List.of()),
            l(4, "Face pull", Equipment.CABLE, 3, 15, 20, 45, null,
                    List.of("rear_delts"), List.of("mid_back", "rotator_cuff")),
            l(4, "Straight-bar curl", Equipment.BARBELL, 3, 10, 12, 60, "Superset with rope pushdown, 60 s per pair.",
                    List.of("biceps"), List.of("forearms")),
            l(4, "Rope pushdown", Equipment.CABLE, 3, 10, 12, 60, "Superset with straight-bar curl.",
                    List.of("triceps"), List.of()),
            l(4, "Ab-wheel rollout", Equipment.BODYWEIGHT, 2, 8, 10, 60, "Core finisher.",
                    List.of("abs"), List.of("lats", "obliques")),
            // Day 5: Lower
            l(5, "Romanian deadlift", Equipment.BARBELL, 4, 6, 10, 150, null,
                    List.of("hamstrings"), List.of("glutes", "lower_back", "forearms")),
            l(5, "45° back extension", Equipment.BODYWEIGHT, 3, 10, 15, 90,
                    "Glute focus: upper back rounded, feet turned out, hold a plate.",
                    List.of("glutes"), List.of("hamstrings", "lower_back")),
            a(5, "Leg press", "Leg press", Equipment.MACHINE, 3, 10, 12, 120, "Feet mid-platform.",
                    List.of("quads"), List.of("glutes")),
            l(5, "Lying leg curl", Equipment.MACHINE, 3, 10, 12, 60, null,
                    List.of("hamstrings"), List.of()),
            l(5, "Leg extension", Equipment.MACHINE, 2, 12, 15, 60, null,
                    List.of("quads"), List.of()),
            l(5, "Hip abduction machine", Equipment.MACHINE, 3, 15, 20, 45, null,
                    List.of("glute_med"), List.of()),
            l(5, "Seated calf raise", Equipment.MACHINE, 3, 12, 15, 60, "Soleus.",
                    List.of("calves"), List.of()),
            l(5, "Tibialis raise", Equipment.BODYWEIGHT, 2, 15, 20, 45, "Back against a wall.",
                    List.of("tibialis"), List.of()),
            l(5, "Hanging leg raise", Equipment.BODYWEIGHT, 3, 8, 12, 75, null,
                    List.of("abs"), List.of("hip_flexors", "forearms")),
            l(5, "Farmer's carry", Equipment.DUMBBELL, 3, 30, 40, 60, "Heavy dumbbells.",
                    List.of("forearms"), List.of("upper_traps", "obliques")));

    private final JdbcTemplate jdbc;
    private final WorkoutPlanService plans;
    private final ExerciseService exerciseService;
    private final ExerciseRepository exercises;
    private final AiAccess access;

    public StarterPlanService(
            JdbcTemplate jdbc,
            WorkoutPlanService plans,
            ExerciseService exerciseService,
            ExerciseRepository exercises,
            AiAccess access) {
        this.jdbc = jdbc;
        this.plans = plans;
        this.exerciseService = exerciseService;
        this.exercises = exercises;
        this.access = access;
    }

    /** Gives the plan to an invited user who hasn't had it yet. Safe to call on every visit. */
    @Transactional
    public boolean ensure(UUID userId) {
        if (!access.invited(userId)) {
            return false;
        }
        try {
            // Claimed first, so two visits at once can't both build it.
            jdbc.update("INSERT INTO starter_plan_given (user_id, code, given_at) VALUES (?, ?, ?)",
                    userId, CODE, Timestamp.from(Instant.now()));
        } catch (DuplicateKeyException already) {
            return false;
        }
        give(userId);
        log.info("Gave the 5-day plan to user {}", userId);
        return true;
    }

    WorkoutPlan give(UUID userId) {
        WorkoutPlan plan = plans.create(userId, NAME, DAYS.size());
        for (int i = 0; i < DAYS.size(); i++) {
            plans.relabelDay(plan.getId(), userId, i + 1, DAYS.get(i));
        }
        Map<String, Exercise> mine = new HashMap<>();
        Map<String, Exercise> shared = new HashMap<>();
        for (Exercise e : exercises.findAllVisible(userId)) {
            (e.isOwnedBy(userId) ? mine : shared).putIfAbsent(Exercise.normalise(e.getName()), e);
        }
        Map<String, UUID> made = new HashMap<>();
        for (Line line : PLAN) {
            UUID exerciseId = made.computeIfAbsent(Exercise.normalise(line.name()), k -> exerciseFor(userId, line, mine, shared));
            PlanExercise pe = plans.addExercise(plan.getId(), userId, exerciseId, line.day(), line.sets(), line.reps(), line.notes());
            plans.updateExercise(plan.getId(), userId, pe.getId(), line.sets(), line.reps(),
                    line.repsMax() > line.reps() ? line.repsMax() : null, line.notes(), line.rest());
        }
        return plans.update(plan.getId(), userId, null, true);
    }

    /** Their own exercise of that name (muscles set to the plan's), the shared one, or a new one. */
    private UUID exerciseFor(UUID userId, Line line, Map<String, Exercise> mine, Map<String, Exercise> shared) {
        String name = Exercise.normalise(line.name());
        String alias = line.alias() == null ? null : Exercise.normalise(line.alias());
        Optional<Exercise> own = Optional.ofNullable(mine.get(name)).or(() -> Optional.ofNullable(alias == null ? null : mine.get(alias)));
        if (own.isPresent()) {
            Exercise e = own.get();
            e.setMuscles(line.main(), line.helps());
            e.setMeasure(line.measure());
            exercises.save(e);
            return e.getId();
        }
        // The shared catalogue's exercises already carry these exact muscles (V62).
        Optional<Exercise> common = Optional.ofNullable(shared.get(name)).or(() -> Optional.ofNullable(alias == null ? null : shared.get(alias)));
        if (common.isPresent()) {
            return common.get().getId();
        }
        return exerciseService.create(userId, line.name(), ExerciseKind.STRENGTH, line.equipment(), line.main(), line.helps(),
                        false, line.measure())
                .getId();
    }
}
