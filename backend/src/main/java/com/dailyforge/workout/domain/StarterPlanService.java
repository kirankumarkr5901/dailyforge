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
 * The owner's plans, given once each to every invited user (on the server's
 * AI_ALLOWED_EMAILS list), owner request:
 *
 * <ul>
 *   <li>the 5-day plan (Push, Pull, Legs, Upper, Lower), made their active plan;
 *   <li>the 4+2 plan (Push, Legs, Pull, Full body: four lifting days around two runs), added
 *       without becoming active, so the switch is the user's own tap.
 * </ul>
 *
 * Exercises already in their library are reused by name, so logged weights carry over; missing
 * ones are created with the plan's exact main and helper muscles. Runs and rest days live in
 * Runs, not in the plan (the 4+2 runs: {@link com.dailyforge.run.domain.RunPlanService}).
 */
@Service
public class StarterPlanService {

    private static final Logger log = LoggerFactory.getLogger(StarterPlanService.class);

    static final String CODE = "five-day-2026-12";
    static final String NAME = "5-day training plan";
    static final List<String> DAYS = List.of("Push", "Pull", "Legs", "Upper", "Lower");

    public static final String FOUR_PLUS_TWO_CODE = "four-plus-two-2026-12";
    static final String FOUR_PLUS_TWO_NAME = "4+2 training plan";
    static final List<String> FOUR_PLUS_TWO_DAYS = List.of("Push", "Legs", "Pull", "Full body");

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

    /**
     * The 4+2 plan: Mon Push, Tue Legs, Wed Pull, Fri Full body, around a Thursday quality run
     * and a Saturday long run. Push and Pull are the 5-day plan's; the two leg days become one
     * heavy Tuesday (48 h before Thursday's hard run) and Upper becomes Friday's full body, whose
     * leg work stays 2-3 reps short of failure before Saturday's long run. Each note says why
     * the exercise is there, as the plan doc does.
     */
    static final List<Line> FOUR_PLUS_TWO = List.of(
            // Day 1: Push (Monday)
            a(1, "Flat barbell bench press", "Bench press", Equipment.BARBELL, 4, 5, 8, 180,
                    "Main chest-strength lift; goes first while you're freshest.",
                    List.of("chest"), List.of("front_delts", "triceps")),
            a(1, "Seated dumbbell shoulder press", "Dumbbell shoulder press", Equipment.DUMBBELL, 3, 8, 10, 120,
                    "Overhead strength; builds the shoulder base for handstands.",
                    List.of("front_delts"), List.of("side_delts", "triceps", "upper_traps")),
            l(1, "Pec deck", Equipment.MACHINE, 3, 12, 15, 60,
                    "Or flat dumbbell fly. Trains the chest at full stretch, which presses can't.",
                    List.of("chest"), List.of()),
            l(1, "Dumbbell lateral raise", Equipment.DUMBBELL, 4, 12, 20, 45,
                    "Shoulder width; side delts get little from pressing.",
                    List.of("side_delts"), List.of("rotator_cuff")),
            a(1, "Bar dips", "Dip", Equipment.BODYWEIGHT, 3, 8, 12, 120,
                    "Heaviest triceps loading in the plan.",
                    List.of("triceps"), List.of("chest", "front_delts")),
            l(1, "Overhead cable triceps extension", Equipment.CABLE, 3, 10, 15, 75,
                    "The long head grows best when stretched overhead.",
                    List.of("triceps"), List.of()),
            l(1, "Cable external rotation", Equipment.CABLE, 2, 12, 15, 45,
                    "Per arm. Keeps the rotator cuff strong for heavy pressing.",
                    List.of("rotator_cuff"), List.of("rear_delts")),
            l(1, "Dead bug", Equipment.BODYWEIGHT, 2, 8, 8, 45,
                    "8 per side. Keeps the trunk stiff while limbs move, as in running.",
                    List.of("abs"), List.of("hip_flexors")),
            // Day 2: Legs (Tuesday), heavy squat and hinge
            a(2, "Back squat", "Squat", Equipment.BARBELL, 4, 5, 8, 180,
                    "Main lower-body strength lift; first while fresh. 48 h before Thursday's hard run.",
                    List.of("quads"), List.of("glutes", "adductors", "lower_back")),
            l(2, "Romanian deadlift", Equipment.BARBELL, 4, 6, 10, 150,
                    "Main hinge; strong hamstrings protect against running strains.",
                    List.of("hamstrings"), List.of("glutes", "lower_back", "forearms")),
            l(2, "Walking lunges", Equipment.DUMBBELL, 3, 8, 10, 90,
                    "Per leg (reverse lunges work too). One leg at a time, like running; fixes imbalances.",
                    List.of("quads", "glutes"), List.of("glute_med", "adductors")),
            l(2, "Standing single-leg curl", Equipment.MACHINE, 3, 10, 12, 60,
                    "Per leg. RDLs work hamstrings at the hip; this trains them at the knee.",
                    List.of("hamstrings"), List.of("calves")),
            l(2, "Hip adduction machine", Equipment.MACHINE, 2, 12, 15, 60,
                    "Inner thighs; lowers groin-strain risk.",
                    List.of("adductors"), List.of()),
            l(2, "Standing calf raise", Equipment.MACHINE, 3, 8, 12, 75,
                    "2 s pause at the bottom. Calves absorb every running stride.",
                    List.of("calves"), List.of()),
            l(2, "Tibialis raise", Equipment.BODYWEIGHT, 2, 15, 20, 45,
                    "Back against a wall. Strong shins guard against shin splints.",
                    List.of("tibialis"), List.of()),
            l(2, "Cable crunch", Equipment.CABLE, 3, 10, 15, 60,
                    "Loadable ab work you can progress.",
                    List.of("abs"), List.of("obliques")),
            l(2, "Pallof press", Equipment.CABLE, 2, 10, 10, 30,
                    "10 per side. Trains the trunk to resist twisting, as it does on every stride.",
                    List.of("obliques"), List.of("abs")),
            // Day 3: Pull (Wednesday)
            l(3, "Pull-ups", Equipment.BODYWEIGHT, 4, 6, 10, 150,
                    "Main back-width lift. Add weight past 10 reps; band-assist below 6.",
                    List.of("lats"), List.of("biceps", "mid_back", "forearms")),
            l(3, "Chest-supported row", Equipment.MACHINE, 4, 8, 12, 120,
                    "Back thickness with no lower-back strain the day after RDLs.",
                    List.of("mid_back"), List.of("rear_delts", "lats", "biceps")),
            l(3, "Cable straight-arm pulldown", Equipment.CABLE, 3, 12, 15, 60,
                    "Isolates the lats without the biceps taking over.",
                    List.of("lats"), List.of()),
            l(3, "Reverse pec deck", Equipment.MACHINE, 3, 15, 20, 45,
                    "Balances all the pressing; better shoulder posture.",
                    List.of("rear_delts"), List.of("mid_back")),
            l(3, "EZ-bar preacher curl", Equipment.BARBELL, 3, 8, 12, 90,
                    "Strict biceps work with no swinging.",
                    List.of("biceps"), List.of("forearms")),
            l(3, "Hammer curl", Equipment.DUMBBELL, 3, 10, 12, 60,
                    "Thicker arms and forearms.",
                    List.of("biceps", "forearms"), List.of()),
            l(3, "Wrist curl + reverse wrist curl", Equipment.DUMBBELL, 2, 15, 20, 45,
                    "Superset, 45 s per pair. Grip for RDLs and pull-ups; balanced forearms protect elbows.",
                    List.of("forearms"), List.of()),
            l(3, "Side plank", Equipment.BODYWEIGHT, 2, 30, 45, 30,
                    "Per side. Side-to-side trunk strength keeps your hips level when running.",
                    List.of("obliques"), List.of("lower_back", "glute_med")),
            // Day 4: Full body, upper-focused (Friday); legs stay 2-3 reps short of failure
            a(4, "Incline dumbbell press", "Incline dumbbell press", Equipment.DUMBBELL, 4, 6, 10, 150,
                    "30° bench. Second chest day, upper-chest angle.",
                    List.of("chest"), List.of("front_delts", "triceps")),
            l(4, "Neutral-grip lat pulldown", Equipment.MACHINE, 3, 8, 12, 120,
                    "Second back-width hit, different grip from Wednesday.",
                    List.of("lats"), List.of("biceps")),
            a(4, "Seated cable row", "Seated cable row", Equipment.CABLE, 3, 10, 12, 90,
                    "Second back-thickness hit.",
                    List.of("mid_back"), List.of("lats", "rear_delts", "biceps")),
            l(4, "Single-arm cable lateral raise", Equipment.CABLE, 4, 12, 20, 45,
                    "Superset with face pull, 45 s per pair. Second weekly side-delt hit.",
                    List.of("side_delts"), List.of()),
            l(4, "Face pull", Equipment.CABLE, 3, 15, 20, 45,
                    "Superset with cable lateral raise. Second weekly rear-delt hit.",
                    List.of("rear_delts"), List.of("mid_back", "rotator_cuff")),
            a(4, "Leg press", "Leg press", Equipment.MACHINE, 3, 10, 12, 120,
                    "Feet mid-platform. Second quad hit with low lower-back load; 2-3 reps short of failure.",
                    List.of("quads"), List.of("glutes")),
            l(4, "45° back extension", Equipment.BODYWEIGHT, 3, 10, 15, 90,
                    "Superset with tibialis raise. Glute focus in place of hip thrusts: back rounded, feet out.",
                    List.of("glutes"), List.of("hamstrings", "lower_back")),
            l(4, "Tibialis raise", Equipment.BODYWEIGHT, 3, 15, 20, 45,
                    "Superset with back extension: the shins work while the back of the body rests.",
                    List.of("tibialis"), List.of()),
            l(4, "Hip abduction machine", Equipment.MACHINE, 2, 15, 20, 45,
                    "Superset with lying leg curl. Hip stability before Saturday's long run.",
                    List.of("glute_med"), List.of()),
            l(4, "Lying leg curl", Equipment.MACHINE, 2, 10, 12, 45,
                    "Superset with hip abduction. Second hamstring hit, 2-3 reps short of failure.",
                    List.of("hamstrings"), List.of()),
            l(4, "Straight-bar curl", Equipment.BARBELL, 2, 10, 12, 60,
                    "Superset with rope pushdown, 60 s per pair. Second arm hit, done quickly.",
                    List.of("biceps"), List.of("forearms")),
            l(4, "Rope pushdown", Equipment.CABLE, 2, 10, 12, 60,
                    "Superset with straight-bar curl.",
                    List.of("triceps"), List.of()),
            l(4, "Ab-wheel rollout", Equipment.BODYWEIGHT, 2, 8, 10, 60,
                    "Strongest anti-extension core move.",
                    List.of("abs"), List.of("lats", "obliques")));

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

    /**
     * Gives each plan to an invited user who hasn't had it yet. Safe to call on every visit.
     * True when anything was given.
     */
    @Transactional
    public boolean ensure(UUID userId) {
        if (!access.invited(userId)) {
            return false;
        }
        boolean given = false;
        if (claim(userId, CODE)) {
            give(userId);
            log.info("Gave the 5-day plan to user {}", userId);
            given = true;
        }
        if (claim(userId, FOUR_PLUS_TWO_CODE)) {
            giveFourPlusTwo(userId);
            log.info("Gave the 4+2 plan to user {}", userId);
            given = true;
        }
        return given;
    }

    /**
     * Claimed first, so two visits at once can't both build it.
     *
     * <p>Checked before inserting: on PostgreSQL a failed INSERT (the duplicate key of a plan
     * already given) aborts the whole transaction, so the next plan's claim, and everything
     * after it, would fail and take the plan list down with a 500. Only a true race between two
     * visits still reaches the duplicate, and then this visit gives nothing.
     */
    private boolean claim(UUID userId, String code) {
        Integer had = jdbc.queryForObject(
                "SELECT COUNT(*) FROM starter_plan_given WHERE user_id = ? AND code = ?", Integer.class, userId, code);
        if (had != null && had > 0) {
            return false;
        }
        try {
            jdbc.update("INSERT INTO starter_plan_given (user_id, code, given_at) VALUES (?, ?, ?)",
                    userId, code, Timestamp.from(Instant.now()));
            return true;
        } catch (DuplicateKeyException raced) {
            return false;
        }
    }

    /** The 5-day plan, made active. */
    WorkoutPlan give(UUID userId) {
        WorkoutPlan plan = build(userId, NAME, DAYS, PLAN);
        return plans.update(plan.getId(), userId, null, true);
    }

    /** The 4+2 plan, left inactive: the user switches to it when they're ready. */
    WorkoutPlan giveFourPlusTwo(UUID userId) {
        WorkoutPlan plan = build(userId, FOUR_PLUS_TWO_NAME, FOUR_PLUS_TWO_DAYS, FOUR_PLUS_TWO);
        return plans.update(plan.getId(), userId, null, false);
    }

    private WorkoutPlan build(UUID userId, String name, List<String> days, List<Line> lines) {
        WorkoutPlan plan = plans.create(userId, name, days.size());
        for (int i = 0; i < days.size(); i++) {
            plans.relabelDay(plan.getId(), userId, i + 1, days.get(i));
        }
        Map<String, Exercise> mine = new HashMap<>();
        Map<String, Exercise> shared = new HashMap<>();
        for (Exercise e : exercises.findAllVisible(userId)) {
            (e.isOwnedBy(userId) ? mine : shared).putIfAbsent(Exercise.normalise(e.getName()), e);
        }
        Map<String, UUID> made = new HashMap<>();
        for (Line line : lines) {
            UUID exerciseId = made.computeIfAbsent(Exercise.normalise(line.name()), k -> exerciseFor(userId, line, mine, shared));
            PlanExercise pe = plans.addExercise(plan.getId(), userId, exerciseId, line.day(), line.sets(), line.reps(), line.notes());
            plans.updateExercise(plan.getId(), userId, pe.getId(), line.sets(), line.reps(),
                    line.repsMax() > line.reps() ? line.repsMax() : null, line.notes(), line.rest());
        }
        return plan;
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
