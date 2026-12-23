package com.dailyforge.workout;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.Equipment;
import com.dailyforge.workout.domain.Exercise;
import com.dailyforge.workout.domain.ExerciseKind;
import com.dailyforge.workout.domain.ExerciseService;
import com.dailyforge.workout.domain.PlanExercise;
import com.dailyforge.workout.domain.StarterPlanService;
import com.dailyforge.workout.domain.TestStarter;
import com.dailyforge.workout.domain.WorkoutPlanService;
import com.dailyforge.workout.repo.ExerciseRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** The owner's 5-day plan, as built into an account: days, exercises, targets, muscles. */
@SpringBootTest
@ActiveProfiles("test")
class StarterPlanTest {

    @Autowired private StarterPlanService starter;
    @Autowired private WorkoutPlanService plans;
    @Autowired private com.dailyforge.workout.domain.WorkoutSetService setService;
    @Autowired private ExerciseService exerciseService;
    @Autowired private ExerciseRepository exercises;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;

    @Test
    void theFiveDayPlanIsBuiltReusingExercisesAndBecomesActive() {
        UUID user = TestUsers.create(users, settings);
        // An exercise of theirs with the plan's name keeps its id and gets the plan's muscles.
        Exercise mine = exerciseService.create(user, "Face pull", ExerciseKind.STRENGTH, Equipment.CABLE, List.of("shoulders"), false);
        plans.create(user, "Old plan", 3);

        var plan = TestStarter.give(starter, user);

        assertThat(plan.isActive()).isTrue();
        assertThat(plan.getDayCount()).isEqualTo(5);
        assertThat(List.of(1, 2, 3, 4, 5).stream().map(plan::labelFor).toList())
                .containsExactly("Push", "Pull", "Legs", "Upper", "Lower");
        List<PlanExercise> rows = plans.exercisesFor(plan.getId());
        assertThat(rows).hasSize(43);
        assertThat(rows.stream().filter(r -> r.getDayIndex() == 5)).hasSize(10);

        // Bench: the shared catalogue's "Bench press", 4 x 5-8, 180 s rest.
        PlanExercise bench = rows.stream().filter(r -> r.getDayIndex() == 1 && r.getSortOrder() == 0).findFirst().orElseThrow();
        Exercise benchEx = exercises.findById(bench.getExerciseId()).orElseThrow();
        assertThat(benchEx.getName()).isEqualTo("Bench press");
        assertThat(benchEx.getMuscleGroups()).containsExactly("chest");
        assertThat(benchEx.getSecondaryMuscles()).containsExactly("front_delts", "triceps");
        assertThat(bench.getTargetSets()).isEqualTo(4);
        assertThat(bench.getTargetReps()).isEqualTo(5);
        assertThat(bench.getTargetRepsMax()).isEqualTo(8);
        assertThat(bench.getRestSeconds()).isEqualTo(180);

        // Their own Face pull was reused, now with the plan's exact muscles.
        Exercise face = exercises.findById(mine.getId()).orElseThrow();
        assertThat(rows).anyMatch(r -> r.getExerciseId().equals(mine.getId()));
        assertThat(face.getMuscleGroups()).containsExactly("rear_delts");
        assertThat(face.getSecondaryMuscles()).containsExactly("mid_back", "rotator_cuff");

        // A missing one was created: Hammer curl, two main muscles.
        Exercise hammer = exercises.findAllVisible(user).stream().filter(e -> e.getName().equals("Hammer curl")).findFirst().orElseThrow();
        assertThat(hammer.getMuscleGroups()).containsExactly("biceps", "forearms");
        // Tibialis raise is on two days but is one exercise.
        assertThat(exercises.findAllVisible(user).stream().filter(e -> e.getName().equals("Tibialis raise"))).hasSize(1);
    }

    @Test
    void theHomePlansAreAddedInactiveWithTheirOwnLoadsPairsAndBusyDay() {
        UUID user = TestUsers.create(users, settings);
        var gym = TestStarter.give(starter, user);
        var twoDay = TestStarter.giveHomeTwoDay(starter, user);
        var ppl = TestStarter.giveHomePpl(starter, user);

        assertThat(plans.listActive(user).stream().filter(p -> p.isActive()).map(p -> p.getId()).toList()).containsExactly(gym.getId());
        assertThat(names(twoDay.getId(), 1)).isEqualTo(names(twoDay.getId(), 3))
                .containsExactly("Push-up", "One-arm row (home)", "Pike push-up", "Lateral raise (home)", "Curl (home)", "Chair dips", "Plank");
        assertThat(names(ppl.getId(), 1)).hasSize(6);
        assertThat(names(ppl.getId(), 3)).hasSize(5);
        for (var plan : List.of(twoDay, ppl)) {
            assertThat(plan.labelFor(4)).isEqualTo("Busy day");
            assertThat(names(plan.getId(), 4)).containsExactly("Push-up", "Bulgarian split squat (home)", "One-arm row (home)", "Plank");
            assertThat(plans.exercisesFor(plan.getId())).allMatch(r -> r.getNotes().length() <= 200);
            assertThat(row(plan.getId(), 2, "Wall sit").getSupersetKey()).isNotNull()
                    .isEqualTo(row(plan.getId(), 2, "Single-leg calf raise (home)").getSupersetKey());
        }
        assertThat(row(twoDay.getId(), 3, "Curl (home)").getSupersetKey()).isEqualTo(row(twoDay.getId(), 3, "Chair dips").getSupersetKey());

        // The gym's hammer curl keeps its own history; only true bodyweight work is shared.
        var gymIds = plans.exercisesFor(gym.getId()).stream().map(PlanExercise::getExerciseId).toList();
        assertThat(gymIds).doesNotContain(row(ppl.getId(), 3, "Hammer curl (home)").getExerciseId());
        Exercise hold = exercises.findById(row(ppl.getId(), 1, "Chest-to-wall handstand hold").getExerciseId()).orElseThrow();
        assertThat(hold.getMeasure()).isEqualTo(com.dailyforge.workout.domain.ExerciseMeasure.TIME);
        Exercise plank = exercises.findById(row(ppl.getId(), 1, "Plank").getExerciseId()).orElseThrow();
        assertThat(plank.getMeasure()).isEqualTo(com.dailyforge.workout.domain.ExerciseMeasure.TIME);
    }

    @Test
    void aBusyDayIsNeverSuggestedAndStandsInForTheWorkoutThatWasDue() {
        UUID user = TestUsers.create(users, settings);
        UUID plan = TestStarter.giveHomePpl(starter, user).getId();
        java.time.LocalDate d = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(5);
        assertThat(plans.suggestedDay(plan, user, d)).isEqualTo(1);
        logOn(user, plan, d, 4); // busy on the very first day: Push is covered
        assertThat(plans.suggestedDay(plan, user, d)).isEqualTo(4);
        assertThat(plans.suggestedDay(plan, user, d.plusDays(1))).isEqualTo(2);
        logOn(user, plan, d.plusDays(1), 2);
        assertThat(plans.suggestedDay(plan, user, d.plusDays(2))).isEqualTo(3);
        logOn(user, plan, d.plusDays(2), 4); // Pull was due
        assertThat(plans.suggestedDay(plan, user, d.plusDays(3))).isEqualTo(1);
        logOn(user, plan, d.plusDays(3), 4); // and Push
        assertThat(plans.suggestedDay(plan, user, d.plusDays(4))).isEqualTo(2);
        logOn(user, plan, d.plusDays(4), 3);
        assertThat(plans.suggestedDay(plan, user, d.plusDays(5))).isEqualTo(1); // wraps past the busy day
    }

    private void logOn(UUID user, UUID plan, java.time.LocalDate on, int day) {
        UUID exercise = row(plan, day, day == 2 ? "Tibialis raise" : day == 3 ? "Curl (home)" : "Push-up").getExerciseId();
        setService.logSet(user, on, exercise, plan, day, java.math.BigDecimal.ZERO, com.dailyforge.workout.domain.WeightMode.COMBINED, null, 12);
    }

    @Test
    void withNoInviteListNobodyIsGivenItAutomatically() {
        UUID user = TestUsers.create(users, settings);
        assertThat(starter.ensure(user)).isFalse();
        assertThat(plans.listActive(user)).isEmpty();
    }

    @Test
    void theFourPlusTwoPlanIsAddedInactiveAndSharesTheFiveDayPlansExercises() {
        UUID user = TestUsers.create(users, settings);
        var fiveDay = TestStarter.give(starter, user);

        var plan = TestStarter.giveFourPlusTwo(starter, user);

        // Added, not switched to: the 5-day plan stays the active one.
        assertThat(plan.isActive()).isFalse();
        assertThat(plans.listActive(user).stream().filter(p -> p.isActive()).map(p -> p.getId()).toList()).containsExactly(fiveDay.getId());
        assertThat(plan.getDayCount()).isEqualTo(4);
        assertThat(List.of(1, 2, 3, 4).stream().map(plan::labelFor).toList())
                .containsExactly("Push", "Legs", "Pull", "Full body");
        List<PlanExercise> rows = plans.exercisesFor(plan.getId());
        assertThat(rows).hasSize(45);
        assertThat(rows.stream().filter(r -> r.getDayIndex() == 2)).hasSize(10);
        assertThat(rows.stream().filter(r -> r.getDayIndex() == 4)).hasSize(13);

        // Same exercises as the 5-day plan, so logged weights carry straight over.
        var fiveDayIds = plans.exercisesFor(fiveDay.getId()).stream().map(PlanExercise::getExerciseId).toList();
        PlanExercise squat = rows.stream().filter(r -> r.getDayIndex() == 2 && r.getSortOrder() == 0).findFirst().orElseThrow();
        assertThat(fiveDayIds).contains(squat.getExerciseId());
        assertThat(squat.getNotes()).contains("48 h before Thursday");
        assertThat(rows).allMatch(r -> r.getNotes() != null && r.getNotes().length() <= 200);
        // The doc's swaps, closest first.
        assertThat(squat.getSwaps()).containsExactly("Smith machine squat", "Hack squat");
        assertThat(rows.stream().filter(r -> !r.getSwaps().isEmpty()).count()).isEqualTo(42);
    }

    @Test
    void anOlderFourPlusTwoPlanIsBroughtUpToTheDocKeepingTheUsersOwnChanges() {
        UUID user = TestUsers.create(users, settings);
        TestStarter.give(starter, user); // the 5-day plan has a side plank
        var plan = TestStarter.giveFourPlusTwo(starter, user);
        UUID id = plan.getId();
        plans.update(id, user, "4 day plan", null); // renamed: still found by its days

        // Make it the plan as it was before the update.
        for (PlanExercise r : plans.exercisesFor(id)) {
            String n = name(r);
            if (List.of("Cable Y-raise", "Seated calf raise", "Passive dead hang", "Wall sit", "Scapular pull-ups",
                    "Hanging knee raise", "Incline treadmill walk").contains(n)) {
                plans.removeExercise(id, user, r.getId());
            }
            if (r.getSupersetKey() != null) {
                plans.setSuperset(id, user, r.getId(), null);
            }
        }
        PlanExercise carry = row(id, 3, "Suitcase carry");
        UUID sidePlank = exercises.findAllVisible(user).stream()
                .filter(e -> e.getName().equals("Side plank")).findFirst().orElseThrow().getId();
        plans.replaceExercise(id, user, carry.getId(), sidePlank, 2);
        PlanExercise curl = row(id, 4, "Lying leg curl");
        plans.updateExercise(id, user, curl.getId(), 2, 10, 12, "old", 45);
        // The user's own addition stays where they put it.
        UUID mine = exerciseService.create(user, "Band pull-apart", ExerciseKind.STRENGTH, Equipment.BODYWEIGHT,
                List.of("rear_delts"), false).getId();
        plans.addExercise(id, user, mine, 1, 2, 15, null);

        assertThat(TestStarter.updateFourPlusTwo(starter, user)).isPositive();

        assertThat(names(id, 1)).endsWith("Cable external rotation", "Cable Y-raise", "Seated calf raise", "Dead bug",
                "Passive dead hang", "Band pull-apart");
        assertThat(names(id, 2)).endsWith("Pallof press", "Wall sit");
        assertThat(names(id, 3)).startsWith("Scapular pull-ups", "Pull-ups");
        assertThat(names(id, 3)).endsWith("Wrist curl + reverse wrist curl", "Hanging knee raise", "Suitcase carry");
        assertThat(names(id, 3)).doesNotContain("Side plank");
        assertThat(names(id, 0)).containsExactly("Incline treadmill walk");
        assertThat(row(id, 3, "Suitcase carry").getSwaps()).containsExactly("One-arm dumbbell hold", "Side plank");
        assertThat(row(id, 2, "Squat").getSwaps())
                .containsExactly("Smith machine squat", "Hack squat");
        PlanExercise walk = row(id, 0, "Incline treadmill walk");
        assertThat(walk.getTargetReps()).isEqualTo(900);
        assertThat(exercises.findById(walk.getExerciseId()).orElseThrow().getKind()).isEqualTo(ExerciseKind.CARDIO);
        PlanExercise curlNow = row(id, 4, "Lying leg curl");
        assertThat(curlNow.getRestSeconds()).isEqualTo(60);
        assertThat(curlNow.getSupersetKey()).isNull();
        assertThat(row(id, 4, "Face pull").getSupersetKey())
                .isNotNull()
                .isEqualTo(row(id, 4, "Single-arm cable lateral raise").getSupersetKey());
        assertThat(row(id, 4, "Rope pushdown").getSupersetKey()).isEqualTo(row(id, 4, "Straight-bar curl").getSupersetKey());

        // Given once: a second visit changes nothing.
        int rows = plans.exercisesFor(id).size();
        starter.ensure(user);
        assertThat(plans.exercisesFor(id)).hasSize(rows);
    }

    private String name(PlanExercise r) {
        return exercises.findById(r.getExerciseId()).orElseThrow().getName();
    }

    private List<String> names(UUID planId, int day) {
        return plans.exercisesFor(planId).stream().filter(r -> r.getDayIndex() == day).map(this::name).toList();
    }

    private PlanExercise row(UUID planId, int day, String name) {
        return plans.exercisesFor(planId).stream()
                .filter(r -> r.getDayIndex() == day && name(r).equals(name)).findFirst().orElseThrow();
    }
}
