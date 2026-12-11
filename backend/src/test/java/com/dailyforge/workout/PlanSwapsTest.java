package com.dailyforge.workout;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.Equipment;
import com.dailyforge.workout.domain.Exercise;
import com.dailyforge.workout.domain.ExerciseKind;
import com.dailyforge.workout.domain.ExerciseMeasure;
import com.dailyforge.workout.domain.ExerciseService;
import com.dailyforge.workout.domain.PlanExercise;
import com.dailyforge.workout.domain.WorkoutPlanService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Plan swaps: two stand-ins per plan exercise, rotated by a replace, created on first pick. */
@SpringBootTest
@ActiveProfiles("test")
class PlanSwapsTest {

    @Autowired private WorkoutPlanService plans;
    @Autowired private ExerciseService exercises;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;

    @Test
    void replacingWithASwapMakesTheOldExerciseTheClosestMatch() {
        UUID user = TestUsers.create(users, settings);
        var plan = plans.create(user, "Legs", 1);
        Exercise squat = exercises.create(user, "Squat test", ExerciseKind.STRENGTH, Equipment.BARBELL, List.of("quads"), false);
        PlanExercise pe = plans.addExercise(plan.getId(), user, squat.getId(), 1, 4, 5, "Main lift");
        plans.updateExercise(plan.getId(), user, pe.getId(), 4, 5, 8, "Main lift", 180);
        plans.setSwaps(plan.getId(), user, pe.getId(), List.of("Smith machine squat", " hack SQUAT test ", "", "Hack squat test", "Third"));
        assertThat(plans.exercisesFor(plan.getId()).get(0).getSwaps()).containsExactly("Smith machine squat", "hack SQUAT test");

        // Picked by name: not in the library yet, so it's made like the squat.
        Exercise hack = exercises.resolveLike(user, "Hack squat test", squat.getId());
        assertThat(hack.isOwnedBy(user)).isTrue();
        assertThat(hack.getMuscleGroups()).containsExactly("quads");
        assertThat(hack.getEquipment()).isEqualTo(Equipment.MACHINE);
        assertThat(exercises.resolveLike(user, "hack squat TEST", squat.getId()).getId()).isEqualTo(hack.getId());

        PlanExercise now = plans.replaceExercise(plan.getId(), user, pe.getId(), hack.getId(), null);

        assertThat(now.getExerciseId()).isEqualTo(hack.getId());
        assertThat(now.getSwaps()).containsExactly("Squat test", "Smith machine squat");
        assertThat(now.getTargetSets()).isEqualTo(4);
        assertThat(now.getTargetRepsMax()).isEqualTo(8);
        assertThat(now.getRestSeconds()).isEqualTo(180);
        assertThat(now.getNotes()).isEqualTo("Main lift");

        // Back again: the swaps rotate back.
        PlanExercise back = plans.replaceExercise(plan.getId(), user, now.getId(), squat.getId(), null);
        assertThat(back.getSwaps()).containsExactly("Hack squat test", "Smith machine squat");
    }

    @Test
    void replacingWithSomethingElseDropsTheLastSwapAndKeepsTheSuperset() {
        UUID user = TestUsers.create(users, settings);
        var plan = plans.create(user, "Arms", 1);
        Exercise curl = exercises.create(user, "Curl test", ExerciseKind.STRENGTH, Equipment.BARBELL, List.of("biceps"), false);
        Exercise push = exercises.create(user, "Pushdown test", ExerciseKind.STRENGTH, Equipment.CABLE, List.of("triceps"), false);
        Exercise other = exercises.create(user, "Spider curl test", ExerciseKind.STRENGTH, Equipment.DUMBBELL, List.of("biceps"), false);
        PlanExercise a = plans.addExercise(plan.getId(), user, curl.getId(), 1, 2, 10, null);
        PlanExercise b = plans.addExercise(plan.getId(), user, push.getId(), 1, 2, 10, null);
        plans.setSuperset(plan.getId(), user, a.getId(), b.getId());
        plans.setSwaps(plan.getId(), user, a.getId(), List.of("EZ-bar curl", "Cable curl"));

        PlanExercise now = plans.replaceExercise(plan.getId(), user, a.getId(), other.getId(), null);

        assertThat(now.getSwaps()).containsExactly("Curl test", "EZ-bar curl");
        assertThat(now.getSupersetKey()).isNotNull();
        assertThat(plans.exercisesFor(plan.getId()).stream().filter(r -> r.getId().equals(b.getId())).findFirst().orElseThrow().getSupersetKey())
                .isEqualTo(now.getSupersetKey());
    }

    @Test
    void aSharedExerciseIsReusedAndATimedOneStaysTimed() {
        UUID user = TestUsers.create(users, settings);
        Exercise hold = exercises.create(user, "Wall sit test", ExerciseKind.STRENGTH, Equipment.BODYWEIGHT, List.of("quads"),
                List.of(), false, ExerciseMeasure.TIME);
        assertThat(exercises.resolveLike(user, "Spanish squat test", hold.getId()).getMeasure()).isEqualTo(ExerciseMeasure.TIME);
        Exercise bench = exercises.search(user, "Bench press").stream().filter(e -> e.getName().equals("Bench press")).findFirst().orElseThrow();
        assertThat(exercises.resolveLike(user, "bench press", hold.getId()).getId()).isEqualTo(bench.getId());
    }
}
