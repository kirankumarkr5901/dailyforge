package com.dailyforge.workout.domain;

import static com.dailyforge.ai.GeminiClient.arrayOf;
import static com.dailyforge.ai.GeminiClient.enumOf;
import static com.dailyforge.ai.GeminiClient.integer;
import static com.dailyforge.ai.GeminiClient.object;
import static com.dailyforge.ai.GeminiClient.string;

import com.dailyforge.ai.GeminiClient;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.workout.repo.ExerciseRepository;
import com.dailyforge.workout.repo.WorkoutPlanRepository;
import com.dailyforge.workout.repo.WorkoutSetRepository;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * "Fix my week" on the body map: the AI looks at this week's sets per muscle against
 * each muscle's target, and at the active plan, and suggests changes to the plan that
 * cover the missed and under-trained muscles (and trim ones over their max). Owner
 * decisions: a change is permanent, applied one at a time with a tap; the AI may swap
 * an exercise, change its sets, or remove one for a muscle over its max. It never adds
 * a new exercise to a day.
 */
@Service
public class PlanFixService {

    public static final int DAILY_LIMIT = 10;
    private static final int MAX_LIBRARY_SENT = 150;
    private static final int MAX_FIXES = 6;

    public enum Type { SWAP, SET_SETS, REMOVE }

    /**
     * One suggested change. For a swap, {@code newExerciseId} is null when the exercise
     * isn't in the library yet; it's created when the swap is applied.
     */
    public record Fix(
            Type type,
            UUID planId,
            UUID planExerciseId,
            int dayIndex,
            String dayLabel,
            String currentName,
            Integer currentSets,
            UUID newExerciseId,
            String newName,
            String newMuscle,
            Equipment newEquipment,
            Integer sets,
            String muscle,
            String reason) {}

    public record Suggestions(String summary, String planName, List<Fix> fixes) {}

    private final GeminiClient gemini;
    private final WorkoutPlanRepository planRepo;
    private final WorkoutPlanService plans;
    private final ExerciseRepository exercises;
    private final ExerciseService exerciseService;
    private final WorkoutSetRepository sets;
    private final WeeklyVolumeService volume;
    private final MuscleTargetService targets;

    public PlanFixService(
            GeminiClient gemini,
            WorkoutPlanRepository planRepo,
            WorkoutPlanService plans,
            ExerciseRepository exercises,
            ExerciseService exerciseService,
            WorkoutSetRepository sets,
            WeeklyVolumeService volume,
            MuscleTargetService targets) {
        this.gemini = gemini;
        this.planRepo = planRepo;
        this.plans = plans;
        this.exercises = exercises;
        this.exerciseService = exerciseService;
        this.sets = sets;
        this.volume = volume;
        this.targets = targets;
    }

    /** One line of the plan as the AI sees it: {@code ref} is how it names the line back. */
    record PlanLine(String ref, PlanExercise placement, Exercise exercise, String dayLabel) {}

    @Transactional(readOnly = true)
    public Suggestions suggest(UUID userId, LocalDate today) {
        gemini.requireEnabled();
        WorkoutPlan plan = planRepo.findByUserIdAndActiveTrueAndArchivedAtIsNull(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT,
                        "Make a workout plan active first; the suggestions change that plan."));
        gemini.countUse(userId, "plan-fixes", DAILY_LIMIT, "plan suggestions");

        Map<String, MuscleTargetService.Target> goal = targets.current(userId);
        Map<String, Integer> done = new HashMap<>();
        volume.forWeekOf(userId, today).muscles().forEach(m -> done.put(m.group(), m.sets()));
        List<PlanLine> lines = lines(plan, userId);
        List<Exercise> library = exercises.findAllVisible(userId).stream()
                .filter(e -> e.getKind() == ExerciseKind.STRENGTH)
                .toList();

        String prompt = prompt(plan, lines, library, loggedIds(userId), goal, done, today,
                plans.suggestedDay(plan.getId(), userId, today));

        Map<String, Object> fix = new LinkedHashMap<>();
        fix.put("type", enumOf(Arrays.stream(Type.values()).map(Enum::name).toList()));
        fix.put("ref", string());
        fix.put("exercise", string());
        fix.put("muscle", string());
        fix.put("equipment", enumOf(Arrays.stream(Equipment.values()).map(Enum::name).toList()));
        fix.put("sets", integer());
        fix.put("reason", string());
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("summary", string());
        props.put("fixes", arrayOf(object(fix)));

        JsonNode answer = gemini.generate(prompt, null, object(props));
        return parse(answer, plan, lines, library, goal, done);
    }

    /** Applies one suggestion to the plan, for good. Not structural: AI changes work with "Enable edit" off. */
    @Transactional
    public void apply(UUID userId, Fix fix) {
        if (fix == null || fix.type() == null || fix.planId() == null || fix.planExerciseId() == null) {
            throw ApiException.outOfRange("fix", "That suggestion is incomplete. Ask for new ones.");
        }
        PlanExercise current = plans.exercisesFor(plans.requireOwned(fix.planId(), userId).getId()).stream()
                .filter(pe -> pe.getId().equals(fix.planExerciseId()))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("That exercise in your plan"));
        switch (fix.type()) {
            case REMOVE -> plans.removeExercise(fix.planId(), userId, current.getId());
            case SET_SETS -> plans.updateExercise(fix.planId(), userId, current.getId(), clamp(fix.sets(), 1, 10),
                    current.getTargetReps(), current.getTargetRepsMax(), current.getNotes(), current.getRestSeconds());
            case SWAP -> {
                UUID exerciseId = fix.newExerciseId() != null
                        ? exerciseService.requireVisible(fix.newExerciseId(), userId).getId()
                        : findOrCreate(userId, fix).getId();
                plans.replaceExercise(fix.planId(), userId, current.getId(), exerciseId,
                        fix.sets() == null ? null : clamp(fix.sets(), 1, 10));
            }
        }
    }

    private Exercise findOrCreate(UUID userId, Fix fix) {
        String name = clean(fix.newName(), 60);
        if (name.isEmpty()) {
            throw ApiException.outOfRange("newName", "The swap has no exercise. Ask for new suggestions.");
        }
        return exercises.findAllVisible(userId).stream()
                .filter(e -> e.getName().trim().equalsIgnoreCase(name))
                .findFirst()
                .orElseGet(() -> exerciseService.create(userId, name, ExerciseKind.STRENGTH,
                        fix.newEquipment() == null ? Equipment.NONE : fix.newEquipment(),
                        List.of(clean(fix.newMuscle(), 30).isEmpty() ? "other" : clean(fix.newMuscle(), 30).toLowerCase(Locale.ROOT)),
                        false));
    }

    private List<PlanLine> lines(WorkoutPlan plan, UUID userId) {
        List<PlanExercise> placements = plans.exercisesFor(plan.getId());
        Map<UUID, Exercise> byId = exercises.findAllById(placements.stream().map(PlanExercise::getExerciseId).toList())
                .stream().collect(Collectors.toMap(Exercise::getId, Function.identity()));
        List<PlanLine> out = new ArrayList<>();
        for (PlanExercise pe : placements) {
            Exercise e = byId.get(pe.getExerciseId());
            if (e == null || pe.getDayIndex() == 0) {
                continue; // Extras aren't a plan day
            }
            out.add(new PlanLine("P" + (out.size() + 1), pe, e, plan.labelFor(pe.getDayIndex())));
        }
        return out;
    }

    /** Exercises the user has ever logged a set of: one small query, not every set. */
    private Set<UUID> loggedIds(UUID userId) {
        return new HashSet<>(sets.findLoggedExerciseIds(userId));
    }

    /** The main muscle an exercise's sets count toward: its first-listed group, like the weekly count. */
    static String countsToward(Exercise e) {
        return e.getMuscleGroups().isEmpty() ? "other" : MainMuscles.of(e.getMuscleGroups().get(0));
    }

    static String prompt(
            WorkoutPlan plan,
            List<PlanLine> lines,
            List<Exercise> library,
            Set<UUID> logged,
            Map<String, MuscleTargetService.Target> goal,
            Map<String, Integer> done,
            LocalDate today,
            int nextDay) {
        int daysLeft = 8 - today.getDayOfWeek().getValue();
        Map<String, Integer> planned = new HashMap<>();
        for (PlanLine l : lines) {
            if (l.exercise().getKind() != ExerciseKind.CARDIO) {
                planned.merge(countsToward(l.exercise()), l.placement().getTargetSets() == null ? 3 : l.placement().getTargetSets(), Integer::sum);
            }
        }
        StringBuilder p = new StringBuilder();
        p.append("You are a strength coach adjusting someone's workout plan so every main muscle gets its weekly ")
                .append("target sets. Each set counts ONLY toward its exercise's first-listed muscle (shown as \"counts toward\").\n")
                .append("Suggest at most ").append(MAX_FIXES).append(" changes, most useful first, of these kinds:\n")
                .append("- SWAP: replace plan line `ref` with `exercise` (prefer the LIBRARY, exact name, and those marked ")
                .append("[LOGGED BEFORE]; otherwise a common exercise, with its main `muscle` and `equipment`). `sets`: the ")
                .append("new line's sets (0 keeps the current number). Swap out an exercise for a muscle that's at or over ")
                .append("its target, so nothing else falls short.\n")
                .append("- SET_SETS: change line `ref` to `sets` sets (1-10), to raise an under-trained muscle or lower one over its max.\n")
                .append("- REMOVE: drop line `ref`, ONLY when its muscle is over its max.\n")
                .append("Never add new lines. Changes are permanent plan edits, so fix the plan's normal week, and favour days ")
                .append("still ahead this week so the missed muscles can still be covered by Sunday. Keep sessions a ")
                .append("sensible length. Use equipment the plan already uses. reason: one short sentence for the person. ")
                .append("summary: one sentence on the week. Fields you don't use: \"\" or 0. If the plan already covers ")
                .append("everything, return no fixes and say so in the summary.\n\n");
        p.append("TODAY: ").append(today.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH))
                .append(", ").append(daysLeft).append(" day(s) left in the week including today. Plan \"")
                .append(plan.getName()).append("\" has ").append(plan.getDayCount())
                .append(" day(s), done in order; next up is day ").append(nextDay).append(".\n\n");
        p.append("MUSCLES (sets this week / weekly target / sets the plan gives per full cycle):\n");
        for (String m : MainMuscles.ALL) {
            var t = goal.get(m);
            int s = done.getOrDefault(m, 0);
            String state = t.min() <= 0 ? (s > t.max() ? "OVER" : "no target")
                    : s == 0 ? "MISSED" : s < t.min() ? "UNDER" : s > t.max() ? "OVER" : "ok";
            p.append("- ").append(m).append(" (").append(MainMuscles.label(m)).append("): ").append(s).append(" / ").append(t.min()).append('-').append(t.max())
                    .append(" / ").append(planned.getOrDefault(m, 0)).append(" (").append(state).append(")\n");
        }
        p.append("\nPLAN:\n");
        for (PlanLine l : lines) {
            PlanExercise pe = l.placement();
            p.append("- ").append(l.ref()).append(" day ").append(pe.getDayIndex()).append(" \"").append(l.dayLabel())
                    .append("\": ").append(l.exercise().getName()).append(" (counts toward ").append(countsToward(l.exercise()))
                    .append(", ").append(l.exercise().getEquipment().name().toLowerCase(Locale.ROOT)).append("), ")
                    .append(pe.getTargetSets() == null ? "3" : pe.getTargetSets()).append(" sets\n");
        }
        p.append("\nLIBRARY:\n");
        library.stream()
                .sorted((a, b) -> Boolean.compare(logged.contains(b.getId()), logged.contains(a.getId())))
                .limit(MAX_LIBRARY_SENT)
                .forEach(e -> p.append("- ").append(e.getName()).append(" (counts toward ").append(countsToward(e))
                        .append(", ").append(e.getEquipment().name().toLowerCase(Locale.ROOT)).append(")")
                        .append(logged.contains(e.getId()) ? " [LOGGED BEFORE]" : "").append('\n'));
        return p.toString();
    }

    /** The AI's answer, checked: refs resolved to real plan lines, rules enforced, numbers clamped. */
    static Suggestions parse(
            JsonNode a,
            WorkoutPlan plan,
            List<PlanLine> lines,
            List<Exercise> library,
            Map<String, MuscleTargetService.Target> goal,
            Map<String, Integer> done) {
        Map<String, PlanLine> byRef = lines.stream()
                .collect(Collectors.toMap(l -> l.ref().toUpperCase(Locale.ROOT), Function.identity(), (x, y) -> x));
        Map<String, Exercise> byName = library.stream()
                .collect(Collectors.toMap(e -> e.getName().trim().toLowerCase(Locale.ROOT), Function.identity(), (x, y) -> x));
        List<Fix> out = new ArrayList<>();
        Set<String> touched = new HashSet<>();
        for (JsonNode f : a.path("fixes")) {
            Type type;
            try {
                type = Type.valueOf(f.path("type").asString("").trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                continue;
            }
            PlanLine line = byRef.get(f.path("ref").asString("").trim().toUpperCase(Locale.ROOT));
            if (line == null || !touched.add(line.ref())) {
                continue; // one change per plan line
            }
            PlanExercise pe = line.placement();
            String reason = clean(f.path("reason").asString(""), 200);
            String lineMuscle = countsToward(line.exercise());
            int sets = f.path("sets").asInt(0);
            Integer current = pe.getTargetSets();
            switch (type) {
                case REMOVE -> {
                    var t = goal.get(lineMuscle);
                    if (t == null || done.getOrDefault(lineMuscle, 0) <= t.max()) {
                        continue; // only for a muscle over its max (owner rule)
                    }
                    out.add(new Fix(type, plan.getId(), pe.getId(), pe.getDayIndex(), line.dayLabel(),
                            line.exercise().getName(), current, null, null, null, null, null, lineMuscle, reason));
                }
                case SET_SETS -> {
                    int next = clamp(sets, 1, 10);
                    if (sets <= 0 || (current != null && next == current)) {
                        continue;
                    }
                    out.add(new Fix(type, plan.getId(), pe.getId(), pe.getDayIndex(), line.dayLabel(),
                            line.exercise().getName(), current, null, null, null, null, next, lineMuscle, reason));
                }
                case SWAP -> {
                    String name = clean(f.path("exercise").asString(""), 60);
                    if (name.isEmpty() || name.equalsIgnoreCase(line.exercise().getName())) {
                        continue;
                    }
                    Exercise known = byName.get(name.toLowerCase(Locale.ROOT));
                    // Already on that day: applying it would fail, so don't offer it.
                    boolean onThatDay = lines.stream().anyMatch(l ->
                            l.placement().getDayIndex() == pe.getDayIndex()
                                    && (known != null ? l.exercise().getId().equals(known.getId())
                                            : l.exercise().getName().trim().equalsIgnoreCase(name)));
                    if (onThatDay) {
                        continue;
                    }
                    String muscle = known != null ? countsToward(known)
                            : MainMuscles.of(clean(f.path("muscle").asString("other"), 30).toLowerCase(Locale.ROOT));
                    Equipment equipment = known != null ? known.getEquipment() : equipment(f.path("equipment").asString(""));
                    out.add(new Fix(type, plan.getId(), pe.getId(), pe.getDayIndex(), line.dayLabel(),
                            line.exercise().getName(), current,
                            known == null ? null : known.getId(), known == null ? name : known.getName(),
                            muscle.isEmpty() ? "other" : muscle, equipment,
                            sets <= 0 ? null : clamp(sets, 1, 10), muscle.isEmpty() ? "other" : muscle, reason));
                }
            }
            if (out.size() == MAX_FIXES) {
                break;
            }
        }
        String summary = clean(a.path("summary").asString(""), 240);
        return new Suggestions(summary, plan.getName(), out);
    }

    private static Equipment equipment(String s) {
        try {
            return Equipment.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Equipment.NONE;
        }
    }

    private static int clamp(Integer v, int min, int max) {
        return Math.max(min, Math.min(max, v == null ? min : v));
    }

    private static String clean(String s, int max) {
        String t = s == null ? "" : s.strip();
        return t.length() > max ? t.substring(0, max).strip() : t;
    }
}
