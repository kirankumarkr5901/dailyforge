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
import com.dailyforge.workout.domain.WorkoutCompletionService;
import com.dailyforge.workout.domain.WorkoutPlanService;
import com.dailyforge.workout.domain.WorkoutSetService;
import com.dailyforge.workout.repo.WorkoutSessionRepository;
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

/**
 * The Spare day (owner request): day 0 of a plan, picked like any day, lists the Spare
 * exercises and logs like a normal day, but it is extra: no special bonus, it never moves
 * the plan rotation and never completes a plan day.
 */
@SpringBootTest
@Import(WorkoutClockTestConfig.class)
@ActiveProfiles("test")
class SpareExerciseTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    @Autowired private WorkoutPlanService plans;
    @Autowired private WorkoutSetService sets;
    @Autowired private WorkoutBoardService board;
    @Autowired private WorkoutCompletionService completions;
    @Autowired private WorkoutSessionRepository sessions;
    @Autowired private ExerciseService exercises;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private WorkoutClockTestConfig.MutableClock clock;

    private int points(UUID user, String rule) {
        Integer sum = jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ? AND rule_code = ?",
                Integer.class, user, rule);
        return sum == null ? 0 : sum;
    }

    private Exercise exercise(UUID user, String name) {
        return exercises.create(user, name, ExerciseKind.STRENGTH, Equipment.DUMBBELL, List.of("biceps"), false);
    }

    @Test
    void theSpareDayListsSpareExercisesAndLogsLikeANormalDayWithoutCountingAsAPlanDay() {
        clock.set(java.time.Instant.now()); // another test may have moved the shared clock
        UUID user = TestUsers.create(users, settings);
        var plan = plans.create(user, "Upper", 2);
        Exercise press = exercise(user, "Press D");
        plans.addExercise(plan.getId(), user, press.getId(), 1, 3, 8, null);
        Exercise curl = exercise(user, "Curl D");
        Exercise shrug = exercise(user, "Shrug D");
        plans.addExercise(plan.getId(), user, curl.getId(), 0, 2, 12, null);
        plans.addExercise(plan.getId(), user, shrug.getId(), 0, 2, 12, null);

        // Day 1 is trained, so the rotation would suggest Day 2 today.
        sets.logSet(user, TODAY.minusDays(1), press.getId(), plan.getId(), 1,
                new BigDecimal("40"), WeightMode.COMBINED, null, 8);

        var spareDay = sets.getOrCreateSession(user, TODAY, plan.getId(), 0);
        assertThat(board.board(user, spareDay)).extracting(r -> r.exercise().getName())
                .containsExactly("Curl D", "Shrug D");

        sets.logSet(user, TODAY, curl.getId(), plan.getId(), 0, new BigDecimal("10"), WeightMode.COMBINED, null, 12);
        sets.logSet(user, TODAY, shrug.getId(), plan.getId(), 0, new BigDecimal("20"), WeightMode.COMBINED, null, 12);
        assertThat(points(user, "WORKOUT_SET")).isPositive();
        assertThat(points(user, "SPARE_EXERCISE")).isZero();

        // Spare is extra: today still suggests Day 2, and finishing every spare doesn't complete a day.
        assertThat(plans.suggestedDay(plan.getId(), user, TODAY)).isEqualTo(2);
        completions.markComplete(spareDay.getId(), curl.getId(), user);
        completions.markComplete(spareDay.getId(), shrug.getId(), user);
        assertThat(sessions.findById(spareDay.getId()).orElseThrow().isCompleted()).isFalse();
        assertThat(points(user, "WORKOUT_SESSION_COMPLETE")).isZero();
    }
}
