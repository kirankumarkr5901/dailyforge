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
 *       without becoming active, so the switch is the user's own tap;
 *   <li>the two home plans ({@link HomePlans}), also added without becoming active.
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

    private static final String STANDING_CALF_NOTE =
            "2 s pause at the bottom, 3 s lowering. Calves and Achilles absorb every running stride.";
    private static final String FRIDAY_TIBIALIS_NOTE =
            "Superset with back extension, 90 s per pair: the shins work while the back of the body rests.";
    private static final String FRIDAY_ABDUCTION_NOTE = "Hip stability before Saturday's long run.";
    private static final String FRIDAY_LEG_CURL_NOTE =
            "Second hamstring hit; stop 2-3 reps short of failure before Saturday's long run.";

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
                case "Side plank", "Wall sit", "Passive dead hang", "Incline treadmill walk", "Plank", "Copenhagen plank",
                        "Chest-to-wall handstand hold" -> ExerciseMeasure.TIME;
                case "Farmer's carry", "Farmer's carry (home)", "Suitcase carry" -> ExerciseMeasure.DISTANCE;
                default -> ExerciseMeasure.REPS;
            };
        }

        ExerciseKind kind() {
            return name.equals("Incline treadmill walk") ? ExerciseKind.CARDIO : ExerciseKind.STRENGTH;
        }
    }

    /** Two exercises of one day done as a superset. */
    record Pair(int day, String first, String second) {}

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
            l(1, "Cable Y-raise", Equipment.CABLE, 2, 12, 15, 45,
                    "Or incline prone Y-raise. Lower traps and serratus tip the shoulder blade up for full overhead reach: handstands, safe pressing.",
                    List.of("mid_back"), List.of("rear_delts", "rotator_cuff")),
            l(1, "Seated calf raise", Equipment.MACHINE, 3, 12, 15, 60,
                    "3 s lowering. Soleus and Achilles carry the biggest running load; Monday leaves three days before Thursday's run.",
                    List.of("calves"), List.of()),
            l(1, "Dead bug", Equipment.BODYWEIGHT, 2, 8, 8, 45,
                    "8 per side. Keeps the trunk stiff while limbs move, as in running.",
                    List.of("abs"), List.of("hip_flexors")),
            l(1, "Passive dead hang", Equipment.BODYWEIGHT, 2, 30, 60, 60,
                    "Shoulders relaxed, hang long. Opens the shoulders after pressing, builds overhead range, loads the finger tendons gently.",
                    List.of("forearms"), List.of("lats")),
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
                    STANDING_CALF_NOTE,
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
            l(2, "Wall sit", Equipment.BODYWEIGHT, 3, 30, 45, 60,
                    "Or Spanish squat with a strap; last in the session. Long heavy holds strengthen the patellar tendon, which every stride pounds.",
                    List.of("quads"), List.of()),
            // Day 3: Pull (Wednesday)
            l(3, "Scapular pull-ups", Equipment.BODYWEIGHT, 2, 8, 8, 45,
                    "Warm-up: active hang, 8 pulls with straight arms (shoulder blades down), then a 20 s hold. Pull-ups start from the shoulder blades.",
                    List.of("lats"), List.of("mid_back", "forearms")),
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
            l(3, "Hanging knee raise", Equipment.BODYWEIGHT, 3, 8, 12, 75,
                    "Straight legs once 12 is easy. Hip flexors drive the knee forward on every stride; also trains grip.",
                    List.of("hip_flexors"), List.of("abs", "forearms")),
            l(3, "Suitcase carry", Equipment.DUMBBELL, 2, 30, 40, 60,
                    "Per side, one heavy dumbbell. Side-to-side trunk strength like a side plank, plus grip and posture under real load.",
                    List.of("obliques"), List.of("lower_back", "forearms", "upper_traps")),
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
            l(4, "Tibialis raise", Equipment.BODYWEIGHT, 3, 15, 20, 90,
                    FRIDAY_TIBIALIS_NOTE,
                    List.of("tibialis"), List.of()),
            l(4, "Hip abduction machine", Equipment.MACHINE, 2, 15, 20, 45,
                    FRIDAY_ABDUCTION_NOTE,
                    List.of("glute_med"), List.of()),
            l(4, "Lying leg curl", Equipment.MACHINE, 2, 10, 12, 60,
                    FRIDAY_LEG_CURL_NOTE,
                    List.of("hamstrings"), List.of()),
            l(4, "Straight-bar curl", Equipment.BARBELL, 2, 10, 12, 60,
                    "Superset with rope pushdown, 60 s per pair. Second arm hit, done quickly.",
                    List.of("biceps"), List.of("forearms")),
            l(4, "Rope pushdown", Equipment.CABLE, 2, 10, 12, 60,
                    "Superset with straight-bar curl.",
                    List.of("triceps"), List.of()),
            l(4, "Ab-wheel rollout", Equipment.BODYWEIGHT, 2, 8, 10, 60,
                    "Strongest anti-extension core move.",
                    List.of("abs"), List.of("lats", "obliques")),
            // Spare (day 0): extras, owner request
            l(0, "Incline treadmill walk", Equipment.MACHINE, 1, 900, 900, 0,
                    "Optional, after Push or Pull: 15 min brisk on an incline. Extra fat burn that doesn't tire your running legs.",
                    List.of("calves"), List.of("glutes")));

    /** The plan doc's "Swap 1" and "Swap 2" for each line, by "day|name": closest match first. */
    static final Map<String, List<String>> FOUR_PLUS_TWO_SWAPS = Map.ofEntries(
            Map.entry("1|Flat barbell bench press", List.of("Dumbbell bench press", "Machine chest press")),
            Map.entry("1|Seated dumbbell shoulder press", List.of("Machine shoulder press", "Standing barbell overhead press")),
            Map.entry("1|Pec deck", List.of("Cable fly", "Flat dumbbell fly")),
            Map.entry("1|Dumbbell lateral raise", List.of("Cable lateral raise", "Machine lateral raise")),
            Map.entry("1|Bar dips", List.of("Close-grip bench press", "Assisted dip machine")),
            Map.entry("1|Overhead cable triceps extension", List.of("EZ-bar skull crusher", "Overhead dumbbell extension")),
            Map.entry("1|Cable external rotation", List.of("Side-lying dumbbell external rotation", "Band external rotation")),
            Map.entry("1|Cable Y-raise", List.of("Incline prone dumbbell Y-raise", "Band Y-raise")),
            Map.entry("1|Passive dead hang", List.of("Lat pulldown bar hang")),
            Map.entry("1|Seated calf raise", List.of("Seated dumbbell calf raise")),
            Map.entry("2|Back squat", List.of("Smith machine squat", "Hack squat")),
            Map.entry("2|Romanian deadlift", List.of("Dumbbell RDL", "Single-leg dumbbell RDL")),
            Map.entry("2|Walking lunges", List.of("Reverse lunges", "Step-ups")),
            Map.entry("2|Standing single-leg curl", List.of("Lying leg curl", "Swiss-ball leg curl")),
            Map.entry("2|Hip adduction machine", List.of("Cable hip adduction", "Copenhagen plank")),
            Map.entry("2|Standing calf raise", List.of("Smith machine calf raise", "Single-leg dumbbell calf raise")),
            Map.entry("2|Tibialis raise", List.of("Band toe pulls")),
            Map.entry("2|Cable crunch", List.of("Decline weighted crunch", "Reverse crunch")),
            Map.entry("2|Pallof press", List.of("Band Pallof press", "Side plank")),
            Map.entry("2|Wall sit", List.of("Spanish squat", "Leg press isometric hold")),
            Map.entry("3|Pull-ups", List.of("Band-assisted pull-ups", "Wide-grip lat pulldown")),
            Map.entry("3|Chest-supported row", List.of("One-arm dumbbell row", "T-bar row")),
            Map.entry("3|Cable straight-arm pulldown", List.of("Dumbbell pullover", "Band straight-arm pulldown")),
            Map.entry("3|Reverse pec deck", List.of("Incline rear-delt dumbbell fly", "Cable rear-delt fly")),
            Map.entry("3|EZ-bar preacher curl", List.of("Dumbbell preacher curl", "Incline dumbbell curl")),
            Map.entry("3|Hammer curl", List.of("Rope cable hammer curl", "Cross-body hammer curl")),
            Map.entry("3|Wrist curl + reverse wrist curl", List.of("Dumbbell wrist curls over a bench")),
            Map.entry("3|Hanging knee raise", List.of("Captain's chair knee raise", "Reverse crunch")),
            Map.entry("3|Suitcase carry", List.of("One-arm dumbbell hold", "Side plank")),
            Map.entry("4|Incline dumbbell press", List.of("Incline Smith press", "Incline machine press")),
            Map.entry("4|Neutral-grip lat pulldown", List.of("Single-arm cable pulldown", "Band-assisted pull-ups")),
            Map.entry("4|Seated cable row", List.of("Machine row", "One-arm dumbbell row")),
            Map.entry("4|Single-arm cable lateral raise", List.of("Dumbbell lateral raise", "Machine lateral raise")),
            Map.entry("4|Face pull", List.of("Band face pull", "Rear-delt dumbbell fly")),
            Map.entry("4|Leg press", List.of("Hack squat", "Goblet squat")),
            Map.entry("4|45° back extension", List.of("Cable pull-through", "Dumbbell RDL")),
            Map.entry("4|Tibialis raise", List.of("Band toe pulls")),
            Map.entry("4|Hip abduction machine", List.of("Cable hip abduction", "Side-lying leg raise")),
            Map.entry("4|Lying leg curl", List.of("Standing single-leg curl", "Swiss-ball leg curl")),
            Map.entry("4|Straight-bar curl", List.of("EZ-bar curl", "Cable curl")),
            Map.entry("4|Rope pushdown", List.of("Straight-bar pushdown", "Dumbbell kickback")),
            Map.entry("4|Ab-wheel rollout", List.of("Barbell rollout", "Long-lever plank")));

    /** The doc's supersets that are two exercises (wrist curl + reverse wrist curl is one). */
    static final List<Pair> FOUR_PLUS_TWO_PAIRS = List.of(
            new Pair(4, "Single-arm cable lateral raise", "Face pull"),
            new Pair(4, "45° back extension", "Tibialis raise"),
            new Pair(4, "Straight-bar curl", "Rope pushdown"));

    /**
     * The plan doc's December update, for 4+2 plans built before it: lines the doc added,
     * side plank swapped for the suitcase carry, the lines below re-targeted, the
     * treadmill walk on the Spare day and the supersets paired. Given once, like the plan.
     */
    static final String FOUR_PLUS_TWO_UPDATE_CODE = "four-plus-two-2026-12-update-1";

    /** Rows an old 4+2 plan gets re-targeted to these lines: (day, name). */
    private static final List<Map.Entry<Integer, String>> RETARGETED = List.of(
            Map.entry(2, "Standing calf raise"),
            Map.entry(4, "Tibialis raise"),
            Map.entry(4, "Hip abduction machine"),
            Map.entry(4, "Lying leg curl"));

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
        boolean freshFourPlusTwo = claim(userId, FOUR_PLUS_TWO_CODE);
        if (freshFourPlusTwo) {
            giveFourPlusTwo(userId);
            log.info("Gave the 4+2 plan to user {}", userId);
            given = true;
        }
        // A plan built just now is already up to date; the claim only marks it done.
        if (claim(userId, FOUR_PLUS_TWO_UPDATE_CODE) && !freshFourPlusTwo) {
            int changed = updateFourPlusTwo(userId);
            log.info("Updated the 4+2 plan of user {}: {} changes", userId, changed);
            given |= changed > 0;
        }
        if (claim(userId, HomePlans.TWO_DAY_CODE)) {
            giveHomeTwoDay(userId);
            given = true;
        }
        if (claim(userId, HomePlans.PPL_CODE)) {
            giveHomePpl(userId);
            given = true;
        }
        return given;
    }

    /**
     * Brings each of the user's 4+2 plans (by name or by its days) up to {@link #FOUR_PLUS_TWO}
     * without rebuilding it, so logs, the user's own extra exercises and their order stay.
     * Only the doc's changes are applied: missing lines are added after the line before
     * them, side plank becomes the suitcase carry in place, {@link #RETARGETED} rows take
     * the new targets, and the supersets are paired unless either is already paired.
     * Returns how many changes were made.
     */
    int updateFourPlusTwo(UUID userId) {
        int changed = 0;
        for (WorkoutPlan plan : plans.listActive(userId)) {
            if (isFourPlusTwo(plan)) {
                changed += update(userId, plan);
            }
        }
        return changed;
    }

    /** By name, or, once renamed (owner: "4 day plan"), by its four days: Push, Legs, Pull, Full body. */
    private static boolean isFourPlusTwo(WorkoutPlan plan) {
        if (plan.getDayCount() != FOUR_PLUS_TWO_DAYS.size()) {
            return false;
        }
        if (FOUR_PLUS_TWO_NAME.equals(plan.getName())) {
            return true;
        }
        for (int i = 0; i < FOUR_PLUS_TWO_DAYS.size(); i++) {
            if (!FOUR_PLUS_TWO_DAYS.get(i).equalsIgnoreCase(plan.labelFor(i + 1))) {
                return false;
            }
        }
        return true;
    }

    private int update(UUID userId, WorkoutPlan plan) {
        UUID planId = plan.getId();
        Map<String, Exercise> mine = new HashMap<>();
        Map<String, Exercise> shared = new HashMap<>();
        Map<UUID, String> nameOf = new HashMap<>();
        for (Exercise e : exercises.findAllVisible(userId)) {
            (e.isOwnedBy(userId) ? mine : shared).putIfAbsent(Exercise.normalise(e.getName()), e);
            nameOf.put(e.getId(), Exercise.normalise(e.getName()));
        }
        int changed = 0;
        for (int day = 0; day <= FOUR_PLUS_TWO_DAYS.size(); day++) {
            final int d = day;
            List<Line> lines = FOUR_PLUS_TWO.stream().filter(l -> l.day() == d).toList();
            List<PlanExercise> rows = new java.util.ArrayList<>(
                    plans.exercisesFor(planId).stream().filter(r -> r.getDayIndex() == d).toList());

            // Side plank becomes the suitcase carry, in its place, so its old logs stay its own.
            if (d == 3 && find(rows, nameOf, "Suitcase carry") == null) {
                PlanExercise plank = find(rows, nameOf, "Side plank");
                Line carry = line(3, "Suitcase carry");
                if (plank != null) {
                    UUID carryId = exerciseFor(userId, carry, mine, shared);
                    nameOf.put(carryId, Exercise.normalise(carry.name()));
                    PlanExercise swapped = plans.replaceExercise(planId, userId, plank.getId(), carryId, carry.sets());
                    retarget(userId, planId, swapped, carry);
                    rows.set(rows.indexOf(plank), swapped);
                    changed++;
                }
            }

            boolean added = false;
            for (int i = 0; i < lines.size(); i++) {
                Line line = lines.get(i);
                if (matching(rows, nameOf, line) != null) {
                    continue;
                }
                UUID exerciseId = exerciseFor(userId, line, mine, shared);
                nameOf.put(exerciseId, Exercise.normalise(line.name()));
                if (rows.stream().anyMatch(r -> r.getExerciseId().equals(exerciseId))) {
                    continue; // already on this day under another name
                }
                PlanExercise pe = plans.addExercise(planId, userId, exerciseId, d, line.sets(), line.reps(), line.notes());
                pe = retarget(userId, planId, pe, line);
                // Right after the nearest earlier line of the plan that this day has, else first.
                int at = 0;
                for (int j = i - 1; j >= 0; j--) {
                    PlanExercise before = matching(rows, nameOf, lines.get(j));
                    if (before != null) {
                        at = rows.indexOf(before) + 1;
                        break;
                    }
                }
                rows.add(at, pe);
                added = true;
                changed++;
            }
            if (added) {
                plans.reorderDay(planId, userId, d, rows.stream().map(PlanExercise::getId).toList());
            }

            for (Map.Entry<Integer, String> r : RETARGETED) {
                PlanExercise row = r.getKey() == d ? find(rows, nameOf, r.getValue()) : null;
                if (row != null) {
                    retarget(userId, planId, row, line(d, r.getValue()));
                    changed++;
                }
            }
        }
        changed += pairUp(userId, planId, nameOf, FOUR_PLUS_TWO_PAIRS);
        changed += applySwaps(userId, planId, nameOf);
        return changed;
    }

    /** Gives each line the doc's swaps; returns how many rows got them. */
    private int applySwaps(UUID userId, UUID planId, Map<UUID, String> nameOf) {
        int set = 0;
        List<PlanExercise> rows = plans.exercisesFor(planId);
        for (Line line : FOUR_PLUS_TWO) {
            List<String> swaps = FOUR_PLUS_TWO_SWAPS.get(line.day() + "|" + line.name());
            if (swaps == null) {
                continue;
            }
            PlanExercise row = matching(rows.stream().filter(r -> r.getDayIndex() == line.day()).toList(), nameOf, line);
            if (row != null && !row.getSwaps().equals(swaps)) {
                plans.setSwaps(planId, userId, row.getId(), swaps);
                set++;
            }
        }
        return set;
    }

    /** Pairs the plan's supersets where both are on their day and neither is paired yet. */
    private int pairUp(UUID userId, UUID planId, Map<UUID, String> nameOf, List<Pair> pairs) {
        int paired = 0;
        for (Pair p : pairs) {
            List<PlanExercise> rows = plans.exercisesFor(planId).stream().filter(r -> r.getDayIndex() == p.day()).toList();
            PlanExercise first = find(rows, nameOf, p.first());
            PlanExercise second = find(rows, nameOf, p.second());
            if (first != null && second != null && first.getSupersetKey() == null && second.getSupersetKey() == null) {
                plans.setSuperset(planId, userId, first.getId(), second.getId());
                paired++;
            }
        }
        return paired;
    }

    private PlanExercise retarget(UUID userId, UUID planId, PlanExercise pe, Line line) {
        return plans.updateExercise(planId, userId, pe.getId(), line.sets(), line.reps(),
                line.repsMax() > line.reps() ? line.repsMax() : null, line.notes(), line.rest());
    }

    private static Line line(int day, String name) {
        return FOUR_PLUS_TWO.stream().filter(l -> l.day() == day && l.name().equals(name)).findFirst().orElseThrow();
    }

    private static PlanExercise matching(List<PlanExercise> rows, Map<UUID, String> nameOf, Line line) {
        PlanExercise byName = find(rows, nameOf, line.name());
        return byName != null || line.alias() == null ? byName : find(rows, nameOf, line.alias());
    }

    private static PlanExercise find(List<PlanExercise> rows, Map<UUID, String> nameOf, String name) {
        String n = Exercise.normalise(name);
        return rows.stream().filter(r -> n.equals(nameOf.get(r.getExerciseId()))).findFirst().orElse(null);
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
        // ON CONFLICT, not a caught error, so a lost race doesn't abort the transaction either.
        return jdbc.update("INSERT INTO starter_plan_given (user_id, code, given_at) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                userId, code, Timestamp.from(Instant.now())) > 0;
    }

    /** The 5-day plan, made active. */
    WorkoutPlan give(UUID userId) {
        WorkoutPlan plan = build(userId, NAME, DAYS, PLAN);
        return plans.update(plan.getId(), userId, null, true);
    }

    /** The 4+2 plan, left inactive: the user switches to it when they're ready. */
    WorkoutPlan giveFourPlusTwo(UUID userId) {
        WorkoutPlan plan = build(userId, FOUR_PLUS_TWO_NAME, FOUR_PLUS_TWO_DAYS, FOUR_PLUS_TWO);
        Map<UUID, String> nameOf = new HashMap<>();
        exercises.findAllVisible(userId).forEach(e -> nameOf.put(e.getId(), Exercise.normalise(e.getName())));
        pairUp(userId, plan.getId(), nameOf, FOUR_PLUS_TWO_PAIRS);
        applySwaps(userId, plan.getId(), nameOf);
        return plans.update(plan.getId(), userId, null, false);
    }

    WorkoutPlan giveHomeTwoDay(UUID userId) {
        return giveHome(userId, HomePlans.TWO_DAY_NAME, HomePlans.TWO_DAY_DAYS, HomePlans.TWO_DAY, HomePlans.TWO_DAY_PAIRS);
    }

    WorkoutPlan giveHomePpl(UUID userId) {
        return giveHome(userId, HomePlans.PPL_NAME, HomePlans.PPL_DAYS, HomePlans.PPL, HomePlans.PPL_PAIRS);
    }

    /** A home plan, left inactive: picking it on Workouts switches to it. */
    private WorkoutPlan giveHome(UUID userId, String name, List<String> days, List<Line> lines, List<Pair> pairs) {
        WorkoutPlan plan = build(userId, name, days, lines);
        Map<UUID, String> nameOf = new HashMap<>();
        exercises.findAllVisible(userId).forEach(e -> nameOf.put(e.getId(), Exercise.normalise(e.getName())));
        pairUp(userId, plan.getId(), nameOf, pairs);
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
        return exerciseService.create(userId, line.name(), line.kind(), line.equipment(), line.main(), line.helps(),
                        false, line.measure())
                .getId();
    }
}
