package com.dailyforge.goal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.goal.domain.Goal;
import com.dailyforge.goal.domain.GoalCheckpoints;
import com.dailyforge.goal.domain.GoalKind;
import com.dailyforge.goal.domain.GoalNextStep;
import com.dailyforge.goal.domain.GoalPeriodType;
import com.dailyforge.goal.domain.GoalRolloverParticipant;
import com.dailyforge.goal.domain.GoalService;
import com.dailyforge.goal.domain.GoalStatus;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.run.domain.RunService;
import com.dailyforge.run.domain.RunType;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutSetService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** The goals round of 2026-12-22: honest lift bars, endings, the why line and year goals. */
@SpringBootTest
@Import(GoalClockTestConfig.class)
@ActiveProfiles("test")
class GoalEndingsAndYearGoalsTest {

    private static final LocalDate DEC = LocalDate.of(2026, 12, 22);
    private static final LocalDate JAN_1 = LocalDate.of(2027, 1, 1);

    @Autowired private GoalService goals;
    @Autowired private GoalCheckpoints checkpoints;
    @Autowired private GoalRolloverParticipant rollover;
    @Autowired private RunService runs;
    @Autowired private WorkoutSetService sets;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private GoalClockTestConfig.MutableClock clock;
    @Autowired private JdbcTemplate jdbc;

    private UUID bench() {
        return jdbc.queryForObject("SELECT id FROM exercise WHERE owner_user_id IS NULL AND kind = 'STRENGTH' ORDER BY name LIMIT 1", UUID.class);
    }

    private void on(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    private void lift(UUID user, LocalDate day, double kg) {
        on(day);
        sets.logSet(user, day, bench(), null, null, BigDecimal.valueOf(kg), WeightMode.COMBINED, null, 5);
    }

    private void run(UUID user, LocalDate day, int km) {
        on(day);
        runs.log(user, day, km * 1000, km * 360, km >= 10 ? RunType.LONG : RunType.EASY, null, null);
    }

    private Goal year(UUID user, GoalKind kind, double target) {
        return goals.create(user, "2027 " + kind, null, kind, GoalPeriodType.YEAR, JAN_1, null, 500, null,
                kind == GoalKind.EXERCISE_TARGET ? bench() : null, BigDecimal.valueOf(target), null, null,
                new GoalService.Extras("For the hills", true));
    }

    private Goal read(UUID user, UUID id) {
        return goals.list(user, null).stream().filter(g -> g.getId().equals(id)).findFirst().orElseThrow();
    }

    private int checkpointPoints(UUID user) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ? AND source_type = 'GOAL_CHECKPOINT'",
                Integer.class, user);
    }

    @Test
    void aLiftGoalMeasuresFromTheBestBeforeItBegan() {
        UUID user = TestUsers.create(users, settings);
        lift(user, DEC.minusDays(5), 80);
        on(DEC);
        Goal goal = goals.create(user, "Bench 100", null, GoalKind.EXERCISE_TARGET, GoalPeriodType.TARGET_DATE, DEC,
                DEC.plusDays(60), 100, null, bench(), BigDecimal.valueOf(100));
        assertThat(goal.getStartValue()).isEqualByComparingTo("80");
        assertThat(goal.progressFraction()).isZero();
        lift(user, DEC, 90);
        assertThat(read(user, goal.getId()).progressFraction()).isEqualTo(0.5);
    }

    @Test
    void aMissedGoalKeepsItsReasonUntilItIsExtended() {
        UUID user = TestUsers.create(users, settings);
        run(user, DEC, 8);
        Goal goal = goals.create(user, "Run 12", null, GoalKind.RUN_DISTANCE, GoalPeriodType.WEEK, DEC, null, 100, null, null,
                BigDecimal.valueOf(12));
        assertThatThrownBy(() -> goals.seeEnding(goal.getId(), user, null)).isInstanceOf(ApiException.class);
        on(DEC.plusDays(7));
        rollover.onDayClosed(user, DEC.plusDays(6));

        Goal missed = read(user, goal.getId());
        assertThat(missed.getStatus()).isEqualTo(GoalStatus.FAILED);
        assertThat(missed.getEndedOn()).isEqualTo(DEC.plusDays(6));
        assertThat(missed.isEndingSeen()).isFalse();
        assertThat(GoalNextStep.suggest(missed)).isEqualByComparingTo("9");

        goals.seeEnding(goal.getId(), user, Goal.MissReason.TOO_BIG);
        goals.seeEnding(goal.getId(), user, null);
        assertThat(read(user, goal.getId()).getMissReason()).isEqualTo(Goal.MissReason.TOO_BIG);

        Goal extended = goals.extend(goal.getId(), user, DEC.plusDays(14));
        assertThat(extended.isEndingSeen()).isFalse();
        assertThat(extended.getMissReason()).isNull();
    }

    @Test
    void aYearGoalWaitsForJanuaryAndPaysEachQuarterReachedByItsDate() {
        UUID user = TestUsers.create(users, settings);
        run(user, DEC, 9);
        Goal goal = year(user, GoalKind.RUN_DISTANCE, 40);
        assertThat(goal.getEndDate()).isEqualTo(LocalDate.of(2027, 12, 31));
        assertThat(goal.getWhy()).isEqualTo("For the hills");
        assertThat(goal.getCurrentValue()).isZero();
        assertThat(GoalCheckpoints.of(goal)).extracting(GoalCheckpoints.Checkpoint::dueOn).containsExactly(
                LocalDate.of(2027, 3, 31), LocalDate.of(2027, 6, 30), LocalDate.of(2027, 9, 30), LocalDate.of(2027, 12, 31));

        // Reached on the last day of March, first read in April: it still counts.
        run(user, LocalDate.of(2027, 3, 31), 10);
        on(LocalDate.of(2027, 4, 5));
        read(user, goal.getId());
        read(user, goal.getId());
        assertThat(checkpoints.reached(goal.getId())).containsOnlyKeys(1).containsValue(LocalDate.of(2027, 3, 31));
        assertThat(checkpointPoints(user)).isEqualTo(50);

        // June is missed by a day and costs nothing.
        run(user, LocalDate.of(2027, 7, 1), 9);
        read(user, goal.getId());
        assertThat(checkpoints.reached(goal.getId())).containsOnlyKeys(1);
        assertThat(checkpointPoints(user)).isEqualTo(50);

        // Finishing early takes the checkpoints still ahead with it.
        run(user, LocalDate.of(2027, 8, 1), 11);
        run(user, LocalDate.of(2027, 8, 2), 10);
        assertThat(read(user, goal.getId()).getStatus()).isEqualTo(GoalStatus.COMPLETED);
        assertThat(checkpoints.reached(goal.getId())).containsOnlyKeys(1, 3, 4);
        assertThat(checkpointPoints(user)).isEqualTo(150);

        goals.delete(goal.getId(), user);
        assertThat(checkpointPoints(user)).isZero();
    }

    @Test
    void threeYearGoalsAreTheLimitAndEachNeedsSomethingToMeasure() {
        UUID user = TestUsers.create(users, settings);
        on(DEC);
        assertThatThrownBy(() -> year(user, GoalKind.EXERCISE_TARGET, 100)).isInstanceOf(ApiException.class);
        lift(user, DEC, 80);
        Goal lift = year(user, GoalKind.EXERCISE_TARGET, 100);
        assertThat(GoalCheckpoints.of(lift)).extracting(c -> c.target().doubleValue()).containsExactly(85.0, 90.0, 95.0, 100.0);
        Goal books = year(user, GoalKind.CUSTOM, 10);
        assertThat(GoalCheckpoints.of(books)).extracting(c -> c.target().intValue()).containsExactly(3, 5, 8, 10);
        assertThatThrownBy(() -> goals.adjustProgress(books.getId(), user, BigDecimal.ONE)).isInstanceOf(ApiException.class);
        year(user, GoalKind.WORKOUT_DAYS, 200);
        assertThatThrownBy(() -> year(user, GoalKind.RUN_DISTANCE, 500)).isInstanceOf(ApiException.class);
    }

    private static Goal ended(GoalKind kind, double start, double reached, double target, boolean finished) {
        Goal g = Goal.create(UUID.randomUUID(), "t", null, kind, GoalPeriodType.MONTH, DEC, DEC.plusDays(29), 100, null, null,
                BigDecimal.valueOf(target));
        g.setExtras(start > 0 ? BigDecimal.valueOf(start) : null, null, null);
        g.updateProgress(BigDecimal.valueOf(reached));
        if (finished) {
            g.complete(java.time.Instant.EPOCH, DEC);
        } else {
            g.fail();
        }
        return g;
    }

    private static Double next(GoalKind kind, double start, double reached, double target, boolean finished) {
        BigDecimal n = GoalNextStep.suggest(ended(kind, start, reached, target, finished));
        return n == null ? null : n.doubleValue();
    }

    @Test
    void theNextTargetIsABitMoreAfterAFinishAndReachableAfterAMiss() {
        assertThat(next(GoalKind.EXERCISE_TARGET, 80, 85, 85, true)).isEqualTo(90);
        assertThat(next(GoalKind.CUSTOM, 0, 12, 12, true)).isEqualTo(14);
        assertThat(next(GoalKind.WORKOUT_DAYS, 0, 30, 30, true)).isNull();
        assertThat(next(GoalKind.HABIT_ADHERENCE, 0, 21, 21, true)).isEqualTo(30);
        assertThat(next(GoalKind.BODY_METRIC, 80, 75, 75, true)).isNull();

        assertThat(next(GoalKind.EXERCISE_TARGET, 80, 85, 100, false)).isEqualTo(92.5);
        assertThat(next(GoalKind.EXERCISE_TARGET, 80, 99, 100, false)).isEqualTo(100);
        assertThat(next(GoalKind.CUSTOM, 0, 1, 12, false)).isEqualTo(2);
        assertThat(next(GoalKind.CUSTOM, 0, 0, 12, false)).isEqualTo(6);
        assertThat(next(GoalKind.BODY_METRIC, 80, 76, 70, false)).isEqualTo(71.6);
        assertThat(next(GoalKind.BODY_METRIC, 80, 71, 70, false)).isEqualTo(70);
    }
}
