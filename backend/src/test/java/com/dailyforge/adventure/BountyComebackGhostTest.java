package com.dailyforge.adventure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.adventure.domain.BountyService;
import com.dailyforge.adventure.domain.ComebackService;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.habit.domain.Habit;
import com.dailyforge.habit.domain.HabitLogService;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.habit.domain.HabitType;
import com.dailyforge.habit.domain.ScheduleDays;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.insight.domain.GhostService;
import com.dailyforge.reward.RewardClockTestConfig;
import com.dailyforge.run.domain.RunService;
import com.dailyforge.run.domain.RunType;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutSetService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Weekly bounties, the comeback quest and the ghost of last month (owner decisions 2026-12-21). */
@SpringBootTest
@Import(RewardClockTestConfig.class)
@ActiveProfiles("test")
class BountyComebackGhostTest {

    private static final UUID BENCH = UUID.fromString("0c2f5b20-0000-4000-8000-000000000001");
    private static final LocalDate MONDAY = LocalDate.of(2026, 3, 16);

    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private RewardClockTestConfig.MutableClock clock;
    @Autowired private BountyService bounties;
    @Autowired private ComebackService comeback;
    @Autowired private GhostService ghost;
    @Autowired private RunService runs;
    @Autowired private WorkoutSetService sets;
    @Autowired private HabitService habits;
    @Autowired private HabitLogService habitLogs;
    @Autowired private JdbcTemplate jdbc;

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    private void train(UUID user, LocalDate on) {
        setToday(on);
        sets.logSet(user, on, BENCH, null, null, BigDecimal.valueOf(60), WeightMode.COMBINED, null, 5);
    }

    private void run(UUID user, LocalDate on, int metres) {
        setToday(on);
        runs.log(user, on, metres, metres * 6 / 10, RunType.EASY, null, null);
    }

    private int payments(UUID user, String rule) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM points_entry WHERE user_id = ? AND rule_code = ? AND reversed = FALSE",
                Integer.class, user, rule);
        return n == null ? 0 : n;
    }

    @Test
    void bountiesAreATenthAboveTheLastFourWeeksAndPayOnceEach() {
        UUID user = TestUsers.create(users, settings);
        for (int w = 1; w <= 4; w++) {
            LocalDate monday = MONDAY.minusWeeks(w);
            train(user, monday.plusDays(1));
            run(user, monday.plusDays(3), 10_000);
        }
        setToday(MONDAY);

        var week = bounties.week(user, MONDAY);

        Map<BountyService.Metric, Integer> targets = week.bounties().stream()
                .collect(Collectors.toMap(BountyService.Bounty::metric, BountyService.Bounty::target));
        // 1 workout a week -> 2; 300 kg a week -> 400 kg; 10 km a week -> 11 km.
        assertThat(targets).containsExactlyInAnyOrderEntriesOf(Map.of(
                BountyService.Metric.WORKOUTS, 2, BountyService.Metric.VOLUME_KG, 400, BountyService.Metric.RUN_KM, 11));
        assertThat(bounties.week(user, MONDAY).bounties()).extracting(BountyService.Bounty::id)
                .containsExactlyElementsOf(week.bounties().stream().map(BountyService.Bounty::id).toList());

        train(user, MONDAY.plusDays(1));
        train(user, MONDAY.plusDays(2));
        run(user, MONDAY.plusDays(2), 11_000);
        bounties.settle(user, MONDAY.plusDays(2));
        bounties.settle(user, MONDAY.plusDays(3));

        assertThat(payments(user, "BOUNTY")).isEqualTo(3);
        assertThat(payments(user, "BOUNTY_ALL")).isEqualTo(1);
        assertThat(bounties.week(user, MONDAY.plusDays(3)).allDone()).isTrue();
    }

    @Test
    void oneRerollAWeekSwapsABountyForAnotherKind() {
        UUID user = TestUsers.create(users, settings);
        setToday(MONDAY);
        var week = bounties.week(user, MONDAY);
        // Nothing done before: the starters.
        assertThat(week.bounties()).extracting(BountyService.Bounty::metric)
                .containsExactly(BountyService.Metric.WORKOUTS, BountyService.Metric.MOBILITY, BountyService.Metric.STEPS);

        var after = bounties.reroll(user, week.bounties().get(1).id());

        assertThat(after.bounties().get(1).metric()).isEqualTo(BountyService.Metric.HABIT_TICKS);
        assertThat(after.rerollUsed()).isTrue();
        assertThatThrownBy(() -> bounties.reroll(user, after.bounties().get(0).id())).isInstanceOf(ApiException.class);
    }

    @Test
    void threeQuietDaysStartAComebackThatHabitsAloneDontStopAndFinishingPays() {
        UUID user = TestUsers.create(users, settings);
        LocalDate d0 = MONDAY;
        train(user, d0);
        setToday(d0.plusDays(2));
        Habit read = habits.create(user, "Read", "book", 10, HabitType.NORMAL, 0, null, null, ScheduleDays.EVERY_DAY, d0);
        habitLogs.log(read.getId(), user, d0.plusDays(2));

        LocalDate start = d0.plusDays(4);
        setToday(start);
        comeback.settle(user, start);
        var quest = comeback.current(user, start);
        assertThat(quest).isNotNull();
        assertThat(quest.startedOn()).isEqualTo(start);
        assertThat(quest.steps()).extracting(ComebackService.Step::state)
                .containsExactly(ComebackService.StepState.TODAY, ComebackService.StepState.UPCOMING, ComebackService.StepState.UPCOMING);

        train(user, start);
        run(user, start.plusDays(1), 3000);
        comeback.settle(user, start.plusDays(1));
        assertThat(payments(user, "COMEBACK")).isZero();

        run(user, start.plusDays(2), 5000);
        comeback.settle(user, start.plusDays(2));
        assertThat(payments(user, "COMEBACK")).isEqualTo(1);
        assertThat(comeback.current(user, start.plusDays(2)).status()).isEqualTo("DONE");
        comeback.settle(user, start.plusDays(2));
        assertThat(payments(user, "COMEBACK")).isEqualTo(1);
    }

    @Test
    void aMissedQuestDayEndsItQuietly() {
        UUID user = TestUsers.create(users, settings);
        train(user, MONDAY);
        LocalDate start = MONDAY.plusDays(4);
        setToday(start);
        comeback.settle(user, start);
        train(user, start);

        setToday(start.plusDays(2));
        comeback.settle(user, start.plusDays(2));

        assertThat(comeback.current(user, start.plusDays(2))).isNull();
        assertThat(payments(user, "COMEBACK")).isZero();
    }

    @Test
    void noQuestWithoutRecentMovementOrWhileMoving() {
        UUID user = TestUsers.create(users, settings);
        setToday(MONDAY);
        comeback.settle(user, MONDAY);
        assertThat(comeback.current(user, MONDAY)).isNull();

        train(user, MONDAY.plusDays(1));
        setToday(MONDAY.plusDays(3));
        comeback.settle(user, MONDAY.plusDays(3));
        assertThat(comeback.current(user, MONDAY.plusDays(3))).isNull();
    }

    @Test
    void theGhostComparesThisMonthWithLastMonthToTheSameDay() {
        UUID user = TestUsers.create(users, settings);
        run(user, LocalDate.of(2026, 2, 10), 5000);
        train(user, LocalDate.of(2026, 2, 20)); // after day 13 of February: not compared
        run(user, LocalDate.of(2026, 3, 5), 8000);
        train(user, LocalDate.of(2026, 3, 6));
        setToday(LocalDate.of(2026, 3, 13));

        var g = ghost.ghost(user);

        assertThat(g.day()).isEqualTo(13);
        Map<String, GhostService.Line> lines = g.lines().stream().collect(Collectors.toMap(GhostService.Line::key, l -> l));
        assertThat(lines.get("runKm").now()).isEqualTo(8.0);
        assertThat(lines.get("runKm").then()).isEqualTo(5.0);
        assertThat(lines.get("workouts").now()).isEqualTo(1);
        assertThat(lines.get("workouts").then()).isZero();
        assertThat(g.ahead()).isGreaterThanOrEqualTo(2);
    }
}
