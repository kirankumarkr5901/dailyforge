package com.dailyforge.workout;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.Equipment;
import com.dailyforge.workout.domain.Exercise;
import com.dailyforge.workout.domain.ExerciseKind;
import com.dailyforge.workout.domain.ExerciseService;
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutBoardService;
import com.dailyforge.workout.domain.WorkoutPlanService;
import com.dailyforge.workout.domain.WorkoutSetService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Spare exercises (owner request): shown on every day, optional, 3 pts each up to 3 a day. */
@SpringBootTest
@Import(WorkoutClockTestConfig.class)
@ActiveProfiles("test")
class SpareExerciseTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    @Autowired private WorkoutPlanService plans;
    @Autowired private WorkoutSetService sets;
    @Autowired private WorkoutBoardService board;
    @Autowired private ExerciseService exercises;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private WorkoutClockTestConfig.MutableClock clock;

    private int sparePoints(UUID user) {
        Integer sum = jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ? AND rule_code = 'SPARE_EXERCISE'",
                Integer.class, user);
        return sum == null ? 0 : sum;
    }

    private Exercise exercise(UUID user, String name) {
        return exercises.create(user, name, ExerciseKind.STRENGTH, Equipment.DUMBBELL, List.of("biceps"), false);
    }

    private UUID log(UUID user, UUID planId, Exercise e) {
        return sets.logSet(user, TODAY, e.getId(), planId, 1, new BigDecimal("10"), WeightMode.COMBINED, null, 10)
                .set()
                .getId();
    }

    @Test
    void spareExercisesShowOnTheDayAndEarnUpToThreeBonuses() {
        clock.set(java.time.Instant.now()); // another test may have moved the shared clock
        UUID user = TestUsers.create(users, settings);
        var plan = plans.create(user, "Push", 1);
        Exercise press = exercise(user, "Press S");
        Exercise both = exercise(user, "Both S");
        plans.addExercise(plan.getId(), user, press.getId(), 1, 3, 8, null);
        plans.addExercise(plan.getId(), user, both.getId(), 1, 3, 8, null);
        plans.addExercise(plan.getId(), user, both.getId(), 0, 3, 8, null);
        List<Exercise> spares = List.of(exercise(user, "Curl S"), exercise(user, "Shrug S"),
                exercise(user, "Calf S"), exercise(user, "Plank S"));
        for (Exercise e : spares) {
            plans.addExercise(plan.getId(), user, e.getId(), 0, 2, 12, null);
        }

        var session = sets.getOrCreateSession(user, TODAY, plan.getId(), 1);
        var rows = board.board(user, session);
        assertThat(rows).extracting(r -> r.exercise().getName())
                .containsExactly("Press S", "Both S", "Curl S", "Shrug S", "Calf S", "Plank S");
        assertThat(rows).extracting(WorkoutBoardService.BoardExercise::spare)
                .containsExactly(false, false, true, true, true, true);

        // A day exercise that's also on the Spare list earns nothing extra.
        log(user, plan.getId(), press);
        log(user, plan.getId(), both);
        assertThat(sparePoints(user)).isZero();

        UUID curlSet = log(user, plan.getId(), spares.get(0));
        UUID curlSet2 = log(user, plan.getId(), spares.get(0));
        assertThat(sparePoints(user)).isEqualTo(3);

        log(user, plan.getId(), spares.get(1));
        log(user, plan.getId(), spares.get(2));
        log(user, plan.getId(), spares.get(3));
        assertThat(sparePoints(user)).isEqualTo(9);

        // Deleting a spare's sets hands its slot to the fourth: still 9.
        sets.deleteSet(user, curlSet);
        sets.deleteSet(user, curlSet2);
        assertThat(sparePoints(user)).isEqualTo(9);
    }
}
