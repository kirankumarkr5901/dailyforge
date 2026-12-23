package com.dailyforge.workout.domain;

import com.dailyforge.workout.domain.StarterPlanService.Line;
import com.dailyforge.workout.domain.StarterPlanService.Pair;
import java.util.List;

/**
 * The owner's "Home Training Plan" (2026-12-23) as two workout plans: few, hard sets that hold
 * what the gym built. Exercises that use a bag, bottles or buckets carry "(home)" in their name,
 * so their light loads never mix with the gym lift's history. Both have a 15-minute "Busy day",
 * which stands in for that day's workout. The runs live in Runs.
 */
final class HomePlans {

    static final String TWO_DAY_CODE = "home-two-day-2026-12";
    static final String TWO_DAY_NAME = "Home 2-day";
    static final List<String> TWO_DAY_DAYS = List.of("Upper (Mon)", "Legs (Tue)", "Upper (Fri)", WorkoutPlanService.BUSY_DAY);

    static final String PPL_CODE = "home-ppl-2026-12";
    static final String PPL_NAME = "Home PPL";
    static final List<String> PPL_DAYS = List.of("Push", "Legs", "Pull", WorkoutPlanService.BUSY_DAY);

    private static final Equipment BODY = Equipment.BODYWEIGHT;
    private static final Equipment LOAD = Equipment.DUMBBELL;

    private HomePlans() {}

    static final List<Line> TWO_DAY = concat(
            upper(1), legs(2, false), upper(3), busy(4),
            // For when there's extra time.
            List.of(
                    l(0, "Lying Y-T-W raises", BODY, 2, 8, 8, 45, "8 of each letter, face down. Rotator cuff and lower traps.",
                            List.of("rear_delts"), List.of("mid_back", "rotator_cuff")),
                    handstand(0, 4),
                    l(0, "Passive dead hang", BODY, 2, 30, 45, 60, "If you find a bar.",
                            List.of("forearms"), List.of("lats")),
                    l(0, "Nordic curl negatives", BODY, 2, 4, 4, 90, "Feet hooked under a heavy bed. Lower yourself slowly.",
                            List.of("hamstrings"), List.of()),
                    l(0, "Copenhagen plank", BODY, 2, 15, 15, 45, "Per side, top leg on a chair.",
                            List.of("adductors"), List.of("obliques")),
                    carry(0)));

    static final List<Pair> TWO_DAY_PAIRS = List.of(
            new Pair(1, "Curl (home)", "Chair dips"),
            new Pair(2, "Wall sit", "Single-leg calf raise (home)"),
            new Pair(3, "Curl (home)", "Chair dips"));

    static final List<Line> PPL = concat(
            List.of(
                    pushUp(1, "Warm up 5 min: arm circles, wall slides, easy push-ups. "),
                    pike(1),
                    dips(1, 10, 75),
                    lateral(1),
                    plank(1),
                    handstand(1, 3)),
            legs(2, true),
            List.of(
                    l(3, "Inverted row under a table", BODY, 3, 8, 15, 90,
                            "Or pull-ups. Warm up: arm circles, open book. Body straight, chest to a sturdy table's edge. Harder: feet on a chair, 2 s squeeze.",
                            List.of("mid_back", "lats"), List.of("biceps", "rear_delts")),
                    row(3, 2),
                    l(3, "Reverse snow angels", BODY, 2, 12, 15, 45,
                            "Face down, thumbs up, sweep slowly from hips to overhead and back. Harder: hold water bottles.",
                            List.of("rear_delts"), List.of("mid_back")),
                    curl(3, 60),
                    l(3, "Hammer curl (home)", LOAD, 2, 12, 20, 60,
                            "Palms facing each other, elbows still. Harder: lower more slowly.",
                            List.of("biceps", "forearms"), List.of())),
            busy(4));

    static final List<Pair> PPL_PAIRS = List.of(new Pair(2, "Wall sit", "Single-leg calf raise (home)"));

    private static List<Line> upper(int day) {
        return List.of(
                pushUp(day, "Warm up 5 min: arm circles, wall slides, cat-cow. "),
                row(day, 3),
                pike(day),
                lateral(day),
                curl(day, 0),
                dips(day, 12, 60),
                plank(day));
    }

    private static List<Line> legs(int day, boolean carry) {
        List<Line> legs = List.of(
                l(day, "Pogo hops", BODY, 2, 15, 15, 30,
                        "Warm up first: leg swings, ankle rocks, 10 squats. Then small stiff-ankle hops, landing softly.",
                        List.of("calves"), List.of()),
                l(day, "Reverse lunge to knee drive (per side)", BODY, 2, 5, 5, 45, "Drive up fast, land softly. Still warm-up.",
                        List.of("glutes", "quads"), List.of("hamstrings", "hip_flexors")),
                split(day, 3, 8, 15, 90, "Per leg. Rear foot on a chair, back knee just above the floor, push through the front heel. Harder: 3 s down, then a backpack."),
                l(day, "Single-leg Romanian deadlift (home)", LOAD, 2, 10, 12, 60,
                        "Per leg. Hips back and level, flat back, touch a wall at first. Harder: weight in the opposite hand, 3 s down.",
                        List.of("hamstrings"), List.of("glutes", "glute_med")),
                l(day, "Wall sit", BODY, 2, 30, 45, 0,
                        "Straight into the calf raise. Thighs level, knees over ankles. Harder: backpack on your lap, then 60 s.",
                        List.of("quads"), List.of()),
                l(day, "Single-leg calf raise (home)", BODY, 2, 15, 15, 60,
                        "Per leg, on a step. Heel all the way down, 1 s up, 3 s down. Harder: backpack, 2 s pause at the bottom.",
                        List.of("calves"), List.of()),
                l(day, "Tibialis raise", BODY, 2, 20, 20, 45,
                        "Back on a wall, heels 30 cm out, toes high, lower slowly. Harder: feet further out, one leg.",
                        List.of("tibialis"), List.of()));
        return carry ? concat(legs, List.of(carry(day))) : legs;
    }

    /** Two rounds, straight from one exercise to the next, 2 minutes between rounds. */
    private static List<Line> busy(int day) {
        return List.of(
                l(day, "Push-up", BODY, 2, 10, 20, 0, "2 rounds of all four, no rest between exercises. Stop 2 reps short of failure.",
                        List.of("chest"), List.of("front_delts", "triceps")),
                split(day, 2, 10, 10, 0, "Per leg, then straight to the rows."),
                l(day, "One-arm row (home)", LOAD, 2, 12, 12, 0, "Per arm, then straight to the plank.",
                        List.of("lats", "mid_back"), List.of("rear_delts", "biceps")),
                l(day, "Plank", BODY, 2, 45, 45, 120, "Then rest 2 minutes and go again.",
                        List.of("abs"), List.of("obliques")));
    }

    private static Line pushUp(int day, String warmUp) {
        return l(day, "Push-up", BODY, 3, 10, 20, 90,
                warmUp + "Then 3 s down, elbows 45\u00b0, push up fast. Harder: 1 s pause, feet on a chair, backpack.",
                List.of("chest"), List.of("front_delts", "triceps"));
    }

    private static Line row(int day, int sets) {
        return l(day, "One-arm row (home)", LOAD, sets, 10, 15, 60,
                "Per arm, backpack or dumbbell. Hand and knee on a chair, pull to your hip, squeeze, 3 s down. Harder: heavier bag, 2 s squeeze.",
                List.of("lats", "mid_back"), List.of("rear_delts", "biceps"));
    }

    private static Line pike(int day) {
        return l(day, "Pike push-up", BODY, 2, 6, 12, 90,
                "Hips high, lower your head to a spot just ahead of your hands. Harder: feet on a chair, slower lowering.",
                List.of("front_delts"), List.of("side_delts", "triceps"));
    }

    private static Line lateral(int day) {
        return l(day, "Lateral raise (home)", LOAD, 2, 15, 25, 45,
                "Dumbbells or water bottles. Lead with the elbows, 3 s down, no swinging. Harder: one arm, leaning from a door frame.",
                List.of("side_delts"), List.of());
    }

    private static Line curl(int day, int rest) {
        return l(day, "Curl (home)", LOAD, 2, 12, 20, rest,
                (rest == 0 ? "Straight into the dips. " : "") + "Elbows pinned, full stretch at the bottom, 3 s down. Harder: heavier bag, slower.",
                List.of("biceps"), List.of("forearms"));
    }

    private static Line dips(int day, int reps, int rest) {
        return l(day, "Chair dips", BODY, 2, reps, 20, rest,
                "Hands on the edge behind you, upper arms to level, shoulders down. Harder: straight legs, then feet on a second chair.",
                List.of("triceps"), List.of("chest", "front_delts"));
    }

    private static Line plank(int day) {
        return l(day, "Plank", BODY, 2, 45, 60, 45,
                "Forearms under shoulders, glutes squeezed, ribs down. Harder: pull elbows towards toes for 20-30 s.",
                List.of("abs"), List.of("obliques"));
    }

    private static Line split(int day, int sets, int reps, int max, int rest, String notes) {
        return l(day, "Bulgarian split squat (home)", BODY, sets, reps, max, rest, notes,
                List.of("quads", "glutes"), List.of("adductors", "glute_med"));
    }

    private static Line handstand(int day, int sets) {
        return l(day, "Chest-to-wall handstand hold", BODY, sets, 20, 30, 60,
                "Walk your feet up the wall, body straight, push the floor away. Harder: longer holds, shoulder taps.",
                List.of("front_delts"), List.of("upper_traps", "forearms"));
    }

    private static Line carry(int day) {
        return l(day, "Farmer's carry (home)", LOAD, 2, 30, 40, 60,
                "Two buckets of water or heavy bags. Stand tall, short quick steps. Harder: heavier, then further.",
                List.of("forearms"), List.of("upper_traps", "abs"));
    }

    private static Line l(int day, String name, Equipment eq, int sets, int reps, int max, int rest, String notes,
            List<String> main, List<String> helps) {
        return new Line(day, name, eq, sets, reps, max, rest, notes, main, helps, null);
    }

    @SafeVarargs
    private static List<Line> concat(List<Line>... parts) {
        return java.util.Arrays.stream(parts).flatMap(List::stream).toList();
    }
}
