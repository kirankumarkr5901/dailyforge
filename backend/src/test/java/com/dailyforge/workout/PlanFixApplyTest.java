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
import com.dailyforge.workout.domain.PlanFixService;
import com.dailyforge.workout.domain.WorkoutPlanService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Applying a body-map suggestion changes the plan for good, in place. */
@SpringBootTest
@Import(WorkoutClockTestConfig.class)
@ActiveProfiles("test")
class PlanFixApplyTest {

    @Autowired private PlanFixService fixes;
    @Autowired private WorkoutPlanService plans;
    @Autowired private ExerciseService exercises;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;

    @Test
    void aSwapKeepsThePlaceRepsAndRestAndSetsAndRemoveChangeTheLine() {
        UUID user = TestUsers.create(users, settings);
        var plan = plans.create(user, "Legs", 1);
        Exercise extension = exercises.create(user, "Leg Ext", ExerciseKind.STRENGTH, Equipment.MACHINE, List.of("quads"), false);
        Exercise squat = exercises.create(user, "Squat X", ExerciseKind.STRENGTH, Equipment.BARBELL, List.of("quads"), false);
        PlanExercise first = plans.addExercise(plan.getId(), user, squat.getId(), 1, 4, 5, null);
        PlanExercise second = plans.addExercise(plan.getId(), user, extension.getId(), 1, 3, 10, null);
        plans.updateExercise(plan.getId(), user, second.getId(), 3, 10, 15, "slow", 60);

        fixes.apply(user, new PlanFixService.Fix(PlanFixService.Type.SWAP, plan.getId(), second.getId(), 1, "Legs",
                "Leg Ext", 3, null, "Nordic Curl X", "hamstrings", Equipment.NONE, null, "hamstrings", "x"));
        List<PlanExercise> rows = plans.exercisesFor(plan.getId());
        assertThat(rows).hasSize(2);
        PlanExercise swapped = rows.get(1);
        assertThat(swapped.getExerciseId()).isNotIn(extension.getId(), squat.getId());
        assertThat(exercises.requireVisible(swapped.getExerciseId(), user).getMuscleGroups()).containsExactly("hamstrings");
        assertThat(swapped.getSortOrder()).isEqualTo(1);
        assertThat(swapped.getTargetSets()).isEqualTo(3);
        assertThat(swapped.getTargetRepsMax()).isEqualTo(15);
        assertThat(swapped.getRestSeconds()).isEqualTo(60);
        assertThat(swapped.getNotes()).isEqualTo("slow");

        fixes.apply(user, new PlanFixService.Fix(PlanFixService.Type.SET_SETS, plan.getId(), first.getId(), 1, "Legs",
                "Squat X", 4, null, null, null, null, 2, "quads", "x"));
        assertThat(plans.exercisesFor(plan.getId()).get(0).getTargetSets()).isEqualTo(2);
        assertThat(plans.exercisesFor(plan.getId()).get(0).getTargetReps()).isEqualTo(5);

        fixes.apply(user, new PlanFixService.Fix(PlanFixService.Type.REMOVE, plan.getId(), first.getId(), 1, "Legs",
                "Squat X", 2, null, null, null, null, null, "quads", "x"));
        assertThat(plans.exercisesFor(plan.getId())).hasSize(1);
    }
}
