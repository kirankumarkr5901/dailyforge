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
        assertThat(rows).hasSize(38);
        assertThat(rows.stream().filter(r -> r.getDayIndex() == 2)).hasSize(9);
        assertThat(rows.stream().filter(r -> r.getDayIndex() == 4)).hasSize(13);

        // Same exercises as the 5-day plan, so logged weights carry straight over.
        var fiveDayIds = plans.exercisesFor(fiveDay.getId()).stream().map(PlanExercise::getExerciseId).toList();
        PlanExercise squat = rows.stream().filter(r -> r.getDayIndex() == 2 && r.getSortOrder() == 0).findFirst().orElseThrow();
        assertThat(fiveDayIds).contains(squat.getExerciseId());
        assertThat(squat.getNotes()).contains("48 h before Thursday");
        assertThat(rows).allMatch(r -> r.getNotes() != null && r.getNotes().length() <= 200);
    }
}
