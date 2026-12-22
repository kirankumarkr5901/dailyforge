package com.dailyforge.goal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.goal.domain.Goal;
import com.dailyforge.goal.domain.GoalKind;
import com.dailyforge.goal.domain.GoalPeriodType;
import com.dailyforge.goal.domain.GoalRolloverParticipant;
import com.dailyforge.goal.domain.GoalService;
import com.dailyforge.goal.domain.GoalStatus;
import com.dailyforge.habit.domain.HabitLogService;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.habit.domain.HabitType;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.points.repo.PointsEntryRepository;
import com.dailyforge.run.domain.RunService;
import com.dailyforge.testsupport.TestUsers;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * Goals (spec §5.4, §8.6). Progress is recomputed from each kind's own module on every
 * read, and a goal auto-completes — awarding GOAL_COMPLETE — the moment that recompute
 * crosses the target, exactly the way the habit and PR reconcilers cross theirs. The
 * one exception is HABIT_ADHERENCE, whose target is the habit's own current streak: it
 * sits at "reached, claimable" instead of auto-completing, waiting for an explicit
 * claim (owner feedback).
 */
@SpringBootTest
@Import(GoalClockTestConfig.class)
@ActiveProfiles("test")
class GoalServiceTest {

    @Autowired private GoalService goalService;
    @Autowired private GoalRolloverParticipant rolloverParticipant;
    @Autowired private HabitService habitService;
    @Autowired private HabitLogService habitLogService;
    @Autowired private RunService runService;
    @Autowired private PointsEntryRepository entries;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private GoalClockTestConfig.MutableClock clock;
    @Autowired private com.dailyforge.body.domain.BodyMetricService bodyMetrics;
    @Autowired private com.dailyforge.activity.domain.StepsService steps;

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 12);

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    @Test
    void aHabitAdherenceGoalTracksTheCurrentStreakAndWaitsToBeClaimed() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        var habit = habitService.create(user, "Read", "book", 10, HabitType.NORMAL, 0, 20, new BigDecimal("1.5"), 127, TODAY);
        habitLogService.log(habit.getId(), user, TODAY);

        Goal goal =
                goalService.create(
                        user, "Read 1 day", null, GoalKind.HABIT_ADHERENCE, GoalPeriodType.WEEK, TODAY, null, 75, habit.getId(), null, BigDecimal.ONE);

        // The target streak is reached (a 1-day streak, matching the 1-day target), but
        // a habit goal never auto-completes — it waits at ACTIVE, claimable, until the
        // owner's own "Claim" action calls complete() (owner feedback: an explicit
        // claim moment, not a silent auto-award).
        assertThat(goal.getCurrentValue()).isEqualByComparingTo("1");
        assertThat(goal.getStatus()).isEqualTo(GoalStatus.ACTIVE);
        boolean awardedBeforeClaim =
                entries.findAllByUserIdAndSourceTypeAndReversedFalseAndReversesIdIsNull(user, "GOAL").stream()
                        .anyMatch(e -> e.getRuleCode().equals("GOAL_COMPLETE"));
        assertThat(awardedBeforeClaim).isFalse();

        Goal claimed = goalService.complete(goal.getId(), user);
        assertThat(claimed.getStatus()).isEqualTo(GoalStatus.COMPLETED);
        boolean awarded =
                entries.findAllByUserIdAndSourceTypeAndReversedFalseAndReversesIdIsNull(user, "GOAL").stream()
                        .anyMatch(e -> e.getRuleCode().equals("GOAL_COMPLETE") && e.getAmount() == 75);
        assertThat(awarded).isTrue();
    }

    @Test
    void claimingAHabitAdherenceGoalBeforeItsStreakIsReachedIsRejected() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        var habit = habitService.create(user, "Read", "book", 10, HabitType.NORMAL, 0, 20, new BigDecimal("1.5"), 127, TODAY);
        // Not logged today, so the streak is still 0 against a 3-day target.

        Goal goal =
                goalService.create(
                        user, "Read 3 days", null, GoalKind.HABIT_ADHERENCE, GoalPeriodType.WEEK, TODAY, null, 75, habit.getId(), null, new BigDecimal("3"));

        assertThatThrownBy(() -> goalService.complete(goal.getId(), user)).isInstanceOf(ApiException.class);
    }

    @Test
    void aRunDistanceGoalTracksTheSumOverThePeriod() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        runService.log(user, TODAY, 5_000, 1500, com.dailyforge.run.domain.RunType.TEMPO, null, null);

        Goal goal =
                goalService.create(
                        user, "10 km this week", null, GoalKind.RUN_DISTANCE, GoalPeriodType.WEEK, TODAY, null, 50, null, null, BigDecimal.TEN);

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.ACTIVE);
        assertThat(goal.getCurrentValue()).isEqualByComparingTo("5"); // 5 km logged so far, 10 km target

        runService.log(user, TODAY, 5_000, 1500, com.dailyforge.run.domain.RunType.TEMPO, null, null);
        Goal refreshed = goalService.list(user, null).stream().filter(g -> g.getId().equals(goal.getId())).findFirst().orElseThrow();
        assertThat(refreshed.getStatus()).isEqualTo(GoalStatus.COMPLETED);
    }

    @Test
    void aCustomGoalIsCompletedManuallyAndNeverAutoCompletes() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        Goal goal = goalService.create(user, "Buy new shoes", null, GoalKind.CUSTOM, GoalPeriodType.WEEK, TODAY, null, 30, null, null, null);

        // Listing (the read path that recomputes everything else) must not auto-complete this.
        Goal afterList = goalService.list(user, null).stream().filter(g -> g.getId().equals(goal.getId())).findFirst().orElseThrow();
        assertThat(afterList.getStatus()).isEqualTo(GoalStatus.ACTIVE);

        Goal completed = goalService.complete(goal.getId(), user);
        assertThat(completed.getStatus()).isEqualTo(GoalStatus.COMPLETED);
        assertThat(entries.sumAmountForUser(user)).isEqualTo(30);
    }

    @Test
    void reopeningACompletedGoalReversesItsAward() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        Goal goal = goalService.create(user, "Custom", null, GoalKind.CUSTOM, GoalPeriodType.WEEK, TODAY, null, 40, null, null, null);
        goalService.complete(goal.getId(), user);
        assertThat(entries.sumAmountForUser(user)).isEqualTo(40);

        goalService.reopen(goal.getId(), user);

        assertThat(entries.sumAmountForUser(user)).isZero();
        Goal reloaded = goalService.requireOwned(goal.getId(), user);
        assertThat(reloaded.getStatus()).isEqualTo(GoalStatus.ACTIVE);
    }

    @Test
    void rolloverFailsAnExpiredActiveGoalAndChargesItsMissPenalty() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        goalService.create(user, "10 km this week", null, GoalKind.RUN_DISTANCE, GoalPeriodType.WEEK, TODAY, null, 50, null, null, BigDecimal.TEN);
        // Never logged any distance — the goal will still be ACTIVE when its week ends.

        LocalDate weekEnd = TODAY.plusDays(6);
        rolloverParticipant.onDayClosed(user, weekEnd);

        Goal reloaded = goalService.list(user, null).stream().findFirst().orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(GoalStatus.FAILED);
        // Points idea 17: 5% of the 50-point payout, fixed when the goal was made.
        assertThat(reloaded.getMissPenalty()).isEqualTo(3);
        assertThat(entries.sumAmountForUser(user)).isEqualTo(-3);

        rolloverParticipant.onDayClosed(user, weekEnd); // replayed: charged once
        assertThat(entries.sumAmountForUser(user)).isEqualTo(-3);
    }

    @Test
    void oneUserCannotReachAnotherUsersGoal() {
        UUID userA = TestUsers.create(users, settings);
        UUID userB = TestUsers.create(users, settings);
        Goal goal = goalService.create(userA, "Custom", null, GoalKind.CUSTOM, GoalPeriodType.WEEK, TODAY, null, 10, null, null, null);

        assertThatThrownBy(() -> goalService.requireOwned(goal.getId(), userB)).isInstanceOf(ApiException.class);
    }

    private Goal reload(UUID user, Goal goal) {
        return goalService.list(user, null).stream().filter(g -> g.getId().equals(goal.getId())).findFirst().orElseThrow();
    }

    @Test
    void aWeightGoalBelowTheStartingWeightIsALossAndDoesNotCompleteAtOnce() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        bodyMetrics.setWeight(user, TODAY, new BigDecimal("80"));

        Goal goal = goalService.create(user, "Lose to 75", null, GoalKind.BODY_METRIC, GoalPeriodType.MONTH, TODAY, null, 50, null, null, new BigDecimal("75"));

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.ACTIVE);
        assertThat(goal.lowering()).isTrue();
        assertThat(goal.progressFraction()).isZero();

        bodyMetrics.setWeight(user, TODAY, new BigDecimal("77"));
        assertThat(reload(user, goal).progressFraction()).isCloseTo(0.6, org.assertj.core.data.Offset.offset(0.001));

        bodyMetrics.setWeight(user, TODAY, new BigDecimal("74.8"));
        assertThat(reload(user, goal).getStatus()).isEqualTo(GoalStatus.COMPLETED);
    }

    @Test
    void aWeightGoalNeedsALoggedWeightToStartFrom() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        assertThatThrownBy(() -> goalService.create(
                        user, "Lose", null, GoalKind.BODY_METRIC, GoalPeriodType.MONTH, TODAY, null, 50, null, null, new BigDecimal("75")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void aReachedHabitGoalStaysClaimableAfterTheStreakBreaksAndTheWeekEnds() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        var habit = habitService.create(user, "Read", "book", 10, HabitType.NORMAL, 0, 20, new BigDecimal("1.5"), 127, TODAY);
        habitLogService.log(habit.getId(), user, TODAY);
        Goal goal = goalService.create(
                user, "Read 1 day", null, GoalKind.HABIT_ADHERENCE, GoalPeriodType.WEEK, TODAY, null, 75, habit.getId(), null, BigDecimal.ONE);
        assertThat(goal.getReachedOn()).isEqualTo(TODAY);

        // Days go by without a log, and the week closes.
        setToday(TODAY.plusDays(8));
        rolloverParticipant.onDayClosed(user, TODAY.plusDays(6));

        Goal later = reload(user, goal);
        assertThat(later.getStatus()).isEqualTo(GoalStatus.ACTIVE);
        assertThat(later.isComplete()).isTrue();
        assertThat(goalService.complete(goal.getId(), user).getStatus()).isEqualTo(GoalStatus.COMPLETED);
    }

    @Test
    void aCustomGoalWithANumberCompletesWhenTheCountReachesIt() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        Goal goal = goalService.create(user, "Read 3 books", null, GoalKind.CUSTOM, GoalPeriodType.MONTH, TODAY, null, 30, null, null,
                new BigDecimal("3"), "books", null, GoalService.Extras.NONE);
        assertThat(goal.getUnit()).isEqualTo("books");

        goalService.adjustProgress(goal.getId(), user, BigDecimal.ONE);
        goalService.adjustProgress(goal.getId(), user, BigDecimal.ONE);
        assertThat(goalService.adjustProgress(goal.getId(), user, BigDecimal.ONE.negate()).getCurrentValue()).isEqualByComparingTo("1");
        goalService.adjustProgress(goal.getId(), user, BigDecimal.ONE);
        Goal done = goalService.adjustProgress(goal.getId(), user, BigDecimal.ONE);

        assertThat(done.getStatus()).isEqualTo(GoalStatus.COMPLETED);
        assertThat(entries.sumAmountForUser(user)).isEqualTo(30);
    }

    @Test
    void aStepDaysGoalCountsDaysAtTheStepTargetFromItsStart() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        steps.set(user, TODAY.minusDays(1), 12_000); // before the goal: does not count
        steps.set(user, TODAY, 9_000);

        Goal goal = goalService.create(user, "Steps 5 days", null, GoalKind.STEP_DAYS, GoalPeriodType.WEEK, TODAY, null, 40, null, null, new BigDecimal("5"));

        assertThat(goal.getCurrentValue()).isEqualByComparingTo("1");
    }

    @Test
    void aDayCountTargetCannotBeMoreDaysThanTheGoalHas() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        assertThatThrownBy(() -> goalService.create(
                        user, "Train 8 days", null, GoalKind.WORKOUT_DAYS, GoalPeriodType.WEEK, TODAY, null, 40, null, null, new BigDecimal("8")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void aShortActiveGoalCanBeExtendedOnlyInItsLastThreeDays() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        Goal goal = goalService.create(user, "10 km", null, GoalKind.RUN_DISTANCE, GoalPeriodType.WEEK, TODAY, null, 50, null, null, BigDecimal.TEN);
        LocalDate end = goal.getEndDate();

        assertThatThrownBy(() -> goalService.extend(goal.getId(), user, end.plusDays(7))).isInstanceOf(ApiException.class);

        setToday(end.minusDays(1));
        Goal extended = goalService.extend(goal.getId(), user, end.plusDays(7));
        assertThat(extended.getEndDate()).isEqualTo(end.plusDays(7));
        assertThat(extended.getStatus()).isEqualTo(GoalStatus.ACTIVE);
    }

    @Test
    void aGoalReachedOnItsLastDayCompletesAtRolloverEvenUnread() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        Goal goal = goalService.create(user, "10 km", null, GoalKind.RUN_DISTANCE, GoalPeriodType.WEEK, TODAY, null, 50, null, null, BigDecimal.TEN);
        LocalDate end = goal.getEndDate();

        setToday(end);
        runService.log(user, end, 10_000, 3000, com.dailyforge.run.domain.RunType.TEMPO, null, null);
        setToday(end.plusDays(1));
        rolloverParticipant.onDayClosed(user, end);

        assertThat(goalService.requireOwned(goal.getId(), user).getStatus()).isEqualTo(GoalStatus.COMPLETED);
    }

    @Test
    void theEndingSoonNudgeIsClaimedOncePerGoal() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        Goal goal = goalService.create(user, "10 km", null, GoalKind.RUN_DISTANCE, GoalPeriodType.WEEK, TODAY, null, 50, null, null, BigDecimal.TEN);
        assertThat(goalService.claimEndingSoon(user, TODAY)).isEmpty(); // 7 days left

        LocalDate threeLeft = goal.getEndDate().minusDays(2);
        setToday(threeLeft);
        assertThat(goalService.claimEndingSoon(user, threeLeft)).extracting(Goal::getId).containsExactly(goal.getId());
        assertThat(goalService.claimEndingSoon(user, threeLeft)).isEmpty();
    }

    @Test
    void unhidingAGoalBringsBackTheStatusItWouldHaveHad() {
        setToday(TODAY);
        UUID user = TestUsers.create(users, settings);
        Goal running = goalService.create(user, "10 km", null, GoalKind.RUN_DISTANCE, GoalPeriodType.WEEK, TODAY, null, 50, null, null, BigDecimal.TEN);
        Goal done = goalService.create(user, "Done", null, GoalKind.CUSTOM, GoalPeriodType.WEEK, TODAY, null, 20, null, null, null);
        goalService.complete(done.getId(), user);
        goalService.archive(running.getId(), user);
        goalService.archive(done.getId(), user);

        assertThat(goalService.unarchive(running.getId(), user).getStatus()).isEqualTo(GoalStatus.ACTIVE);
        assertThat(goalService.unarchive(done.getId(), user).getStatus()).isEqualTo(GoalStatus.COMPLETED);
        assertThat(entries.sumAmountForUser(user)).isEqualTo(20); // hiding and unhiding moved no points

        goalService.archive(running.getId(), user);
        setToday(TODAY.plusDays(10));
        assertThat(goalService.unarchive(running.getId(), user).getStatus()).isEqualTo(GoalStatus.FAILED);
        assertThatThrownBy(() -> goalService.unarchive(running.getId(), user)).isInstanceOf(ApiException.class);
    }
}
