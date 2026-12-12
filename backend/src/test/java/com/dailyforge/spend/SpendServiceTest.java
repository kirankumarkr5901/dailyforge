package com.dailyforge.spend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.goal.domain.Goal;
import com.dailyforge.goal.domain.GoalKind;
import com.dailyforge.goal.domain.GoalPeriodType;
import com.dailyforge.goal.domain.GoalService;
import com.dailyforge.goal.domain.GoalStatus;
import com.dailyforge.goal.repo.GoalRepository;
import com.dailyforge.habit.domain.Habit;
import com.dailyforge.habit.domain.HabitLogService;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.habit.domain.HabitStreakService;
import com.dailyforge.habit.domain.HabitType;
import com.dailyforge.habit.domain.ScheduleDays;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.reward.RewardClockTestConfig;
import com.dailyforge.reward.domain.Reward;
import com.dailyforge.reward.domain.RewardService;
import com.dailyforge.reward.domain.RewardTier;
import com.dailyforge.run.domain.RunService;
import com.dailyforge.run.domain.RunType;
import com.dailyforge.spend.domain.GymDayService;
import com.dailyforge.spend.domain.PointCostsService;
import com.dailyforge.spend.domain.RewardConditionService;
import com.dailyforge.spend.domain.StakeService;
import com.dailyforge.spend.domain.StreakFreezeService;
import com.dailyforge.testsupport.TestUsers;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Ways to spend points (owner decisions 2026-12-12). */
@SpringBootTest
@Import(RewardClockTestConfig.class)
@ActiveProfiles("test")
class SpendServiceTest {

    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private RewardClockTestConfig.MutableClock clock;
    @Autowired private PointsService points;
    @Autowired private HabitService habits;
    @Autowired private HabitLogService habitLogs;
    @Autowired private HabitStreakService habitStreaks;
    @Autowired private StreakFreezeService freezes;
    @Autowired private StakeService stakes;
    @Autowired private GymDayService gymDays;
    @Autowired private PointCostsService costs;
    @Autowired private RewardService rewards;
    @Autowired private RunService runs;
    @Autowired private GoalService goals;
    @Autowired private GoalRepository goalRepository;

    /** A Monday. */
    private static final LocalDate MONDAY = LocalDate.of(2026, 3, 9);

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    private void grant(UUID user, int amount) {
        points.award(AwardCommand.withoutSource(
                user, MONDAY, PointsCategory.ADJUSTMENT, "TEST_GRANT", amount, "test grant", "grant:" + UUID.randomUUID()));
    }

    private int balance(UUID user) {
        return points.snapshot(user, ZoneOffset.UTC).total();
    }

    @Test
    void aFreezeBoughtForYesterdayKeepsAHabitStreakAlive() {
        setToday(MONDAY);
        UUID user = TestUsers.create(users, settings);
        Habit habit = habits.create(user, "Read", "book", 5, HabitType.NORMAL, 0, null, null, ScheduleDays.EVERY_DAY, MONDAY);
        for (int i = 0; i < 3; i++) {
            setToday(MONDAY.plusDays(i));
            habitLogs.log(habit.getId(), user, MONDAY.plusDays(i));
        }
        // Thursday is missed; on Friday the streak is gone until Thursday is frozen.
        LocalDate friday = MONDAY.plusDays(4);
        setToday(friday);
        grant(user, 200);
        int before = balance(user);
        assertThat(habitStreaks.compute(habit, habit.getActiveFrom()).currentStreak()).isZero();

        var offer = freezes.status(user).offers().stream().filter(o -> o.targetId().equals(habit.getId())).findFirst();
        assertThat(offer).isPresent();
        assertThat(offer.get().date()).isEqualTo(friday.minusDays(1));
        assertThat(offer.get().streak()).isEqualTo(3);

        freezes.freeze(user, StreakFreezeService.Kind.HABIT, habit.getId(), friday.minusDays(1));

        assertThat(balance(user)).isEqualTo(before - 150);
        assertThat(habitStreaks.compute(habit, habit.getActiveFrom()).currentStreak()).isEqualTo(3);
        habitLogs.log(habit.getId(), user, friday);
        assertThat(habitStreaks.compute(habit, habit.getActiveFrom()).currentStreak()).isEqualTo(4);
    }

    @Test
    void onlyTwoFreezesAMonth() {
        setToday(MONDAY);
        UUID user = TestUsers.create(users, settings);
        grant(user, 1000);
        Habit a = habits.create(user, "A", "star", 5, HabitType.NORMAL, 0, null, null, ScheduleDays.EVERY_DAY, MONDAY);
        Habit b = habits.create(user, "B", "star", 5, HabitType.NORMAL, 0, null, null, ScheduleDays.EVERY_DAY, MONDAY);
        Habit c = habits.create(user, "C", "star", 5, HabitType.NORMAL, 0, null, null, ScheduleDays.EVERY_DAY, MONDAY);
        habitLogs.log(a.getId(), user, MONDAY);
        habitLogs.log(b.getId(), user, MONDAY);
        habitLogs.log(c.getId(), user, MONDAY);
        setToday(MONDAY.plusDays(1));

        freezes.freeze(user, StreakFreezeService.Kind.HABIT, a.getId(), MONDAY.plusDays(1));
        freezes.freeze(user, StreakFreezeService.Kind.HABIT, b.getId(), MONDAY.plusDays(1));
        assertThatThrownBy(() -> freezes.freeze(user, StreakFreezeService.Kind.HABIT, c.getId(), MONDAY.plusDays(1)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("2 freezes");
    }

    @Test
    void aStakeThatHitsItsGoalPaysDouble() {
        setToday(MONDAY);
        UUID user = TestUsers.create(users, settings);
        grant(user, 300);

        stakes.place(user, StakeService.Metric.RUNS, BigDecimal.ONE, 100);
        assertThat(balance(user)).isEqualTo(200);

        setToday(MONDAY.plusDays(2));
        runs.log(user, MONDAY.plusDays(2), 5000, 1800, RunType.EASY, null, null);
        var status = stakes.status(user);

        assertThat(status.current().state()).isEqualTo(StakeService.State.WON);
        assertThat(balance(user)).isGreaterThanOrEqualTo(400); // 200 + 200 back (+ the run's own points)
    }

    @Test
    void aStakeShortAtTheWeekEndIsLostAndBetsCloseAfterTuesday() {
        setToday(MONDAY.plusDays(2));
        UUID user = TestUsers.create(users, settings);
        grant(user, 300);
        assertThatThrownBy(() -> stakes.place(user, StakeService.Metric.WORKOUTS, BigDecimal.valueOf(3), 50))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Monday and Tuesday");

        setToday(MONDAY);
        stakes.place(user, StakeService.Metric.WORKOUTS, BigDecimal.valueOf(3), 50);
        setToday(MONDAY.plusDays(7));
        var status = stakes.status(user);

        assertThat(status.recent().get(0).state()).isEqualTo(StakeService.State.LOST);
        assertThat(balance(user)).isEqualTo(250);
    }

    @Test
    void aMissedGymDayCostsPointsAndTheFirstSkipOfTheWeekIsFree() {
        setToday(MONDAY.minusDays(1));
        UUID user = TestUsers.create(users, settings);
        grant(user, 100);
        gymDays.setDays(user, 0b0011111); // Monday to Friday, counting from Monday

        setToday(MONDAY);
        gymDays.skip(user, MONDAY.plusDays(1)); // free swap
        gymDays.skip(user, MONDAY.plusDays(2)); // paid
        assertThat(balance(user)).isEqualTo(90);

        gymDays.onDayClosed(user, MONDAY); // no workout, no skip
        gymDays.onDayClosed(user, MONDAY.plusDays(1)); // skipped
        gymDays.onDayClosed(user, MONDAY); // replayed: charged once
        assertThat(balance(user)).isEqualTo(60);

        costs.set(user, "GYM_MISSED", "points", 5);
        gymDays.onDayClosed(user, MONDAY.plusDays(3));
        assertThat(balance(user)).isEqualTo(55);
    }

    @Test
    void savingsPayFirstAndComeBackOnARefund() {
        setToday(MONDAY);
        UUID user = TestUsers.create(users, settings);
        grant(user, 500);
        Reward shoes = rewards.create(user, "Shoes", 400, "gift", RewardTier.MONTHLY, true, null);
        Reward treat = rewards.create(user, "Treat", 200, "gift", RewardTier.MICRO, true, null);

        rewards.depositSavings(shoes.getId(), user, 300);
        assertThat(balance(user)).isEqualTo(200);

        var redeemed = rewards.redeem(shoes.getId(), user);
        assertThat(redeemed.points().delta()).isEqualTo(-100);
        assertThat(balance(user)).isEqualTo(100);

        rewards.refund(redeemed.redemption().getId(), user);
        assertThat(balance(user)).isEqualTo(200);
        assertThat(rewards.listWithAllowance(user).stream().filter(v -> v.reward().getId().equals(shoes.getId()))
                .findFirst().orElseThrow().saved()).isEqualTo(300);
        assertThat(treat.getId()).isNotNull();
    }

    @Test
    void aConditionBlocksARewardUntilItIsMet() {
        // A reward's creation time comes from the wall clock, so this test runs on today.
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        setToday(today);
        UUID user = TestUsers.create(users, settings);
        grant(user, 500);
        Reward shoes = rewards.create(user, "Shoes", 100, "gift", RewardTier.MONTHLY, true, null,
                new RewardService.Condition(RewardConditionService.Metric.RUN_KM, BigDecimal.valueOf(5), null));

        assertThatThrownBy(() -> rewards.redeem(shoes.getId(), user)).hasMessageContaining("condition");
        runs.log(user, today, 6000, 2000, RunType.EASY, null, null);
        assertThat(rewards.redeem(shoes.getId(), user).points().delta()).isEqualTo(-100);
    }

    @Test
    void theMysteryBoxOnlyPicksARewardThatCouldBeTaken() {
        setToday(MONDAY);
        UUID user = TestUsers.create(users, settings);
        grant(user, 200);
        rewards.create(user, "Locked", 50, "gift", RewardTier.MICRO, true, null,
                new RewardService.Condition(RewardConditionService.Metric.RUN_KM, BigDecimal.valueOf(500), null));
        Reward open = rewards.create(user, "Open", 50, "gift", RewardTier.MICRO, true, null);

        var pick = rewards.mystery(user);

        assertThat(pick.reward().getId()).isEqualTo(open.getId());
        assertThat(balance(user)).isEqualTo(140);
    }

    @Test
    void aGoalThatMissesItsDeadlineCostsItsFixedShare() {
        setToday(MONDAY);
        UUID user = TestUsers.create(users, settings);
        grant(user, 100);
        Goal goal = goals.create(user, "Write", null, GoalKind.CUSTOM, GoalPeriodType.TARGET_DATE, MONDAY, MONDAY.plusDays(3),
                200, null, null, null);
        assertThat(goal.getMissPenalty()).isEqualTo(10);

        setToday(MONDAY.plusDays(5));
        goals.settleEnded(goalRepository.findById(goal.getId()).orElseThrow());

        assertThat(goalRepository.findById(goal.getId()).orElseThrow().getStatus()).isEqualTo(GoalStatus.FAILED);
        assertThat(balance(user)).isEqualTo(90);
    }
}
