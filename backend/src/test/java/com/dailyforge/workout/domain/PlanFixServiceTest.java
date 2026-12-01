package com.dailyforge.workout.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Checking the AI's plan fixes before they're shown. No network. */
class PlanFixServiceTest {

    private final WorkoutPlan plan = WorkoutPlan.create(null, "PPL", 3, true);
    private final Exercise bench = Exercise.create(null, "Bench Press", ExerciseKind.STRENGTH, Equipment.BARBELL, List.of("chest"), false);
    private final Exercise extension = Exercise.create(null, "Leg Extension", ExerciseKind.STRENGTH, Equipment.MACHINE, List.of("quads"), false);
    private final Exercise rdl = Exercise.create(null, "Romanian Deadlift", ExerciseKind.STRENGTH, Equipment.BARBELL, List.of("hamstrings"), false);

    private final List<PlanFixService.PlanLine> lines = List.of(
            new PlanFixService.PlanLine("P1", PlanExercise.create(null, bench.getId(), 1, 0, 4, 8, null), bench, "Push"),
            new PlanFixService.PlanLine("P2", PlanExercise.create(null, extension.getId(), 3, 0, 3, 10, null), extension, "Legs"));

    private static Map<String, MuscleTargetService.Target> goal() {
        return Map.of(
                "chest", new MuscleTargetService.Target("chest", 10, 14, "AI"),
                "quads", new MuscleTargetService.Target("quads", 10, 14, "AI"),
                "hamstrings", new MuscleTargetService.Target("hamstrings", 8, 12, "AI"));
    }

    @Test
    void refsBecomeRealPlanLinesAndLibraryNamesKeepTheirIds() {
        var a = JsonMapper.builder().build().readTree("""
                {"summary":"Hamstrings missed.","fixes":[
                  {"type":"SWAP","ref":"p2","exercise":"romanian deadlift","muscle":"","equipment":"NONE","sets":0,"reason":"Covers hamstrings."},
                  {"type":"SET_SETS","ref":"P1","exercise":"","muscle":"","equipment":"NONE","sets":40,"reason":"More chest."},
                  {"type":"SWAP","ref":"P9","exercise":"Curl","muscle":"biceps","equipment":"DUMBBELL","sets":3,"reason":"No such line."}]}
                """);
        var s = PlanFixService.parse(a, plan, lines, List.of(bench, extension, rdl), goal(), Map.of("quads", 12));
        assertThat(s.fixes()).hasSize(2);
        var swap = s.fixes().get(0);
        assertThat(swap.type()).isEqualTo(PlanFixService.Type.SWAP);
        assertThat(swap.planExerciseId()).isEqualTo(lines.get(1).placement().getId());
        assertThat(swap.newExerciseId()).isEqualTo(rdl.getId());
        assertThat(swap.newName()).isEqualTo("Romanian Deadlift");
        assertThat(swap.muscle()).isEqualTo("hamstrings");
        assertThat(swap.sets()).isNull(); // 0 keeps the current sets
        assertThat(s.fixes().get(1).sets()).isEqualTo(10);
    }

    @Test
    void removingIsOnlyForAMuscleOverItsMaxAndEachLineChangesOnce() {
        var a = JsonMapper.builder().build().readTree("""
                {"summary":"","fixes":[
                  {"type":"REMOVE","ref":"P1","exercise":"","muscle":"","equipment":"NONE","sets":0,"reason":"Chest is fine."},
                  {"type":"REMOVE","ref":"P2","exercise":"","muscle":"","equipment":"NONE","sets":0,"reason":"Quads over."},
                  {"type":"SET_SETS","ref":"P2","exercise":"","muscle":"","equipment":"NONE","sets":2,"reason":"Twice."}]}
                """);
        var s = PlanFixService.parse(a, plan, lines, List.of(), goal(), Map.of("chest", 12, "quads", 18));
        assertThat(s.fixes()).extracting(PlanFixService.Fix::type).containsExactly(PlanFixService.Type.REMOVE);
        assertThat(s.fixes().get(0).currentName()).isEqualTo("Leg Extension");
    }

    @Test
    void anExerciseNotInTheLibraryIsKeptByNameForCreatingLater() {
        var a = JsonMapper.builder().build().readTree("""
                {"summary":"","fixes":[
                  {"type":"SWAP","ref":"P2","exercise":"Nordic Curl","muscle":"Hamstrings","equipment":"NONE","sets":3,"reason":"x"}]}
                """);
        var fix = PlanFixService.parse(a, plan, lines, List.of(bench), goal(), Map.of()).fixes().get(0);
        assertThat(fix.newExerciseId()).isNull();
        assertThat(fix.newName()).isEqualTo("Nordic Curl");
        assertThat(fix.newMuscle()).isEqualTo("hamstrings");
        assertThat(fix.sets()).isEqualTo(3);
    }

    @Test
    void aSwapToAnExerciseAlreadyOnThatDayIsNotOffered() {
        var fly = Exercise.create(null, "Cable Fly", ExerciseKind.STRENGTH, Equipment.CABLE, List.of("chest"), false);
        var withFly = List.of(
                lines.get(0),
                lines.get(1),
                new PlanFixService.PlanLine("P3", PlanExercise.create(null, fly.getId(), 1, 1, 3, 12, null), fly, "Push"));
        var a = JsonMapper.builder().build().readTree("""
                {"summary":"","fixes":[
                  {"type":"SWAP","ref":"P3","exercise":"Bench Press","muscle":"","equipment":"NONE","sets":0,"reason":"On day 1 already."},
                  {"type":"SWAP","ref":"P2","exercise":"Bench Press","muscle":"","equipment":"NONE","sets":0,"reason":"Day 3 is fine."}]}
                """);
        var s = PlanFixService.parse(a, plan, withFly, List.of(bench, extension, fly), goal(), Map.of());
        assertThat(s.fixes()).extracting(PlanFixService.Fix::planExerciseId).containsExactly(withFly.get(1).placement().getId());
    }
}
