package com.dailyforge.workout.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The 22 muscles the app tracks (owner request: the muscles of their 5-day plan, exact, with
 * main and helper muscles per exercise). Each has a weekly set target; the names exercises
 * used before (chest, back, shoulders, core, legs, arms…) and everyday spellings ("front
 * delts", "inner thighs") map onto them.
 *
 * <p>Keys are what's stored and sent; {@link #LABELS} are what people read.
 */
public final class MainMuscles {

    private MainMuscles() {}

    public static final List<String> ALL = List.of(
            "chest",
            "front_delts",
            "side_delts",
            "rear_delts",
            "rotator_cuff",
            "upper_traps",
            "mid_back",
            "lats",
            "lower_back",
            "biceps",
            "triceps",
            "forearms",
            "abs",
            "obliques",
            "hip_flexors",
            "quads",
            "adductors",
            "glutes",
            "glute_med",
            "hamstrings",
            "calves",
            "tibialis");

    public static final Map<String, String> LABELS = labels();

    private static Map<String, String> labels() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("chest", "Chest");
        m.put("front_delts", "Front delts");
        m.put("side_delts", "Side delts");
        m.put("rear_delts", "Rear delts");
        m.put("rotator_cuff", "Rotator cuff");
        m.put("upper_traps", "Upper traps");
        m.put("mid_back", "Mid back");
        m.put("lats", "Lats");
        m.put("lower_back", "Lower back");
        m.put("biceps", "Biceps");
        m.put("triceps", "Triceps");
        m.put("forearms", "Forearms");
        m.put("abs", "Abs");
        m.put("obliques", "Obliques");
        m.put("hip_flexors", "Hip flexors");
        m.put("quads", "Quads");
        m.put("adductors", "Inner thighs");
        m.put("glutes", "Glutes");
        m.put("glute_med", "Outer hips");
        m.put("hamstrings", "Hamstrings");
        m.put("calves", "Calves");
        m.put("tibialis", "Shins");
        return Map.copyOf(m);
    }

    private static final Map<String, String> ALIASES = Map.ofEntries(
            // The old ten groups and the catalogue's broad names.
            Map.entry("back", "lats"),
            Map.entry("shoulders", "front_delts"),
            Map.entry("delts", "side_delts"),
            Map.entry("deltoids", "side_delts"),
            Map.entry("core", "abs"),
            Map.entry("legs", "quads"),
            Map.entry("arms", "biceps"),
            Map.entry("traps", "upper_traps"),
            Map.entry("trapezius", "upper_traps"),
            // Everyday and anatomical spellings.
            Map.entry("anterior_delts", "front_delts"),
            Map.entry("anterior_deltoid", "front_delts"),
            Map.entry("lateral_delts", "side_delts"),
            Map.entry("lateral_deltoid", "side_delts"),
            Map.entry("posterior_delts", "rear_delts"),
            Map.entry("posterior_deltoid", "rear_delts"),
            Map.entry("rotators", "rotator_cuff"),
            Map.entry("rhomboids", "mid_back"),
            Map.entry("middle_back", "mid_back"),
            Map.entry("upper_back", "mid_back"),
            Map.entry("latissimus_dorsi", "lats"),
            Map.entry("erectors", "lower_back"),
            Map.entry("erector_spinae", "lower_back"),
            Map.entry("abdominals", "abs"),
            Map.entry("iliopsoas", "hip_flexors"),
            Map.entry("quadriceps", "quads"),
            Map.entry("inner_thighs", "adductors"),
            Map.entry("adductor", "adductors"),
            Map.entry("outer_hips", "glute_med"),
            Map.entry("abductors", "glute_med"),
            Map.entry("gluteus_medius", "glute_med"),
            Map.entry("hams", "hamstrings"),
            Map.entry("shins", "tibialis"),
            Map.entry("tibialis_anterior", "tibialis"),
            Map.entry("glute", "glutes"),
            Map.entry("quad", "quads"),
            Map.entry("bicep", "biceps"),
            Map.entry("tricep", "triceps"),
            Map.entry("forearm", "forearms"),
            Map.entry("calf", "calves"),
            Map.entry("oblique", "obliques"),
            Map.entry("lat", "lats"));

    /**
     * Starting weekly ranges (min-max sets) before the monthly AI check: the direct sets
     * the owner's 5-day plan gives each muscle, up to about 1.5× (owner decision). A muscle
     * the plan only helps has min 0: no target, so no points and no say in "every muscle".
     */
    public static final Map<String, int[]> DEFAULTS = Map.ofEntries(
            Map.entry("chest", new int[] {13, 20}),
            Map.entry("front_delts", new int[] {3, 5}),
            Map.entry("side_delts", new int[] {8, 12}),
            Map.entry("rear_delts", new int[] {6, 9}),
            Map.entry("rotator_cuff", new int[] {2, 4}),
            Map.entry("upper_traps", new int[] {0, 6}),
            Map.entry("mid_back", new int[] {7, 11}),
            Map.entry("lats", new int[] {10, 15}),
            Map.entry("lower_back", new int[] {0, 6}),
            Map.entry("biceps", new int[] {9, 14}),
            Map.entry("triceps", new int[] {9, 14}),
            Map.entry("forearms", new int[] {10, 15}),
            Map.entry("abs", new int[] {10, 15}),
            Map.entry("obliques", new int[] {4, 6}),
            Map.entry("hip_flexors", new int[] {0, 6}),
            Map.entry("quads", new int[] {12, 18}),
            Map.entry("adductors", new int[] {3, 5}),
            Map.entry("glutes", new int[] {6, 9}),
            Map.entry("glute_med", new int[] {3, 5}),
            Map.entry("hamstrings", new int[] {10, 15}),
            Map.entry("calves", new int[] {7, 11}),
            Map.entry("tibialis", new int[] {4, 6}));

    /** The tracked muscle a name means, or the cleaned name itself when it isn't one. */
    public static String of(String group) {
        String g = group == null ? "" : group.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return ALIASES.getOrDefault(g, g);
    }

    /** Names as tracked muscles, in order, without repeats or blanks. */
    public static List<String> normalise(List<String> names) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (names != null) {
            for (String n : names) {
                String m = of(n);
                if (!m.isBlank()) {
                    out.add(m);
                }
            }
        }
        return new ArrayList<>(out);
    }

    public static String label(String muscle) {
        return LABELS.getOrDefault(of(muscle), muscle);
    }
}
