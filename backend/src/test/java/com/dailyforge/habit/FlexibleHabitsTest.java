package com.dailyforge.habit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.habit.domain.Habit;
import com.dailyforge.habit.domain.HabitBoardService;
import com.dailyforge.habit.domain.HabitDayState;
import com.dailyforge.habit.domain.HabitLogService;
import com.dailyforge.habit.domain.HabitPauseService;
import com.dailyforge.habit.domain.HabitRolloverParticipant;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.habit.domain.HabitStreakService;
import com.dailyforge.habit.domain.HabitType;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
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

/** "N times a week" habits and pauses (owner decisions 2026-12-29). */
@SpringBootTest
@Import(HabitClockTestConfig.class)
@ActiveProfiles("test")
class FlexibleHabitsTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 3, 2);

    @Autowired private HabitService habits;
    @Autowired private HabitLogService logs;
    @Autowired private HabitStreakService streaks;
    @Autowired private HabitBoardService board;
    @Autowired private HabitPauseService pauses;
    @Autowired private HabitRolloverParticipant rollover;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private HabitClockTestConfig.MutableClock clock;
    @Autowired private JdbcTemplate jdbc;

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    private UUID user() {
        setToday(MONDAY);
        return TestUsers.create(users, settings);
    }

    private Habit habit(UUID user, HabitType type, int penalty) {
        return habits.create(user, "Yoga", "x", 10, type, penalty, 20, new BigDecimal("1.5"), 127, MONDAY);
    }

    private void tick(Habit h, int... days) {
        for (int d : days) {
            setToday(MONDAY.plusDays(d));
            logs.log(h.getId(), h.getUserId(), MONDAY.plusDays(d));
        }
    }

    private int streak(Habit h) {
        return streaks.compute(habits.requireOwned(h.getId(), h.getUserId()), MONDAY).currentStreak();
    }

    private int points(UUID user, String rule) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ? AND rule_code = ? "
                + "AND reversed = FALSE AND reverses_id IS NULL", Integer.class, user, rule);
    }

    private HabitDayState state(UUID user, LocalDate on) {
        return board.board(user, on).habits().get(0).state();
    }

    @Test
    void aWeeklyHabitPaysUpToItsTargetAndCountsWeeks() {
        UUID user = user();
        Habit yoga = habits.makeWeekly(habit(user, HabitType.NORMAL, 0).getId(), user, 3);
        tick(yoga, 0, 2, 3, 5); // four ticks, the last one extra
        assertThat(points(user, "HABIT_BASE")).isEqualTo(30);
        assertThat(points(user, "HABIT_CONSISTENCY")).isEqualTo(20);
        assertThat(streak(yoga)).isEqualTo(1);

        tick(yoga, 7, 9, 13); // the second week, on its last day
        assertThat(points(user, "HABIT_CONSISTENCY")).isEqualTo(20 + 30);
        assertThat(streak(yoga)).isEqualTo(2);

        // Unticking takes back the week and its bonus.
        logs.unlog(yoga.getId(), user, MONDAY.plusDays(13));
        assertThat(points(user, "HABIT_CONSISTENCY")).isEqualTo(20);
        setToday(MONDAY.plusDays(14));
        assertThat(streak(yoga)).isZero();
    }

    @Test
    void aShortWeekCostsAStrictHabitOnePenalty() {
        UUID user = user();
        Habit yoga = habits.makeWeekly(habit(user, HabitType.STRICT, 5).getId(), user, 3);
        tick(yoga, 0, 1);
        setToday(MONDAY.plusDays(6));
        rollover.onDayClosed(user, MONDAY.plusDays(5));
        assertThat(points(user, "HABIT_PENALTY")).isZero();
        setToday(MONDAY.plusDays(7));
        rollover.onDayClosed(user, MONDAY.plusDays(6));
        assertThat(points(user, "HABIT_PENALTY")).isEqualTo(-5);
    }

    @Test
    void aWeeklyHabitIsOnlyDueWhenEveryDayLeftIsNeeded() {
        UUID user = user();
        Habit yoga = habits.makeWeekly(habit(user, HabitType.NORMAL, 0).getId(), user, 2);
        assertThat(state(user, MONDAY)).isEqualTo(HabitDayState.FLEX);
        setToday(MONDAY.plusDays(5));
        assertThat(state(user, MONDAY.plusDays(5))).isEqualTo(HabitDayState.PENDING);
        assertThat(state(user, MONDAY.plusDays(2))).isEqualTo(HabitDayState.FLEX); // never "missed" on a day
        tick(yoga, 5);
        setToday(MONDAY.plusDays(6));
        assertThat(board.board(user, MONDAY.plusDays(6)).bonusHint()).contains("1-week streak: +20");
    }

    @Test
    void aNewTargetNeverRewritesWeeksAlreadyDone() {
        UUID user = user();
        Habit yoga = habits.makeWeekly(habit(user, HabitType.NORMAL, 0).getId(), user, 2);
        tick(yoga, 0, 1, 7);
        habits.updateTimesPerWeek(yoga.getId(), user, 4, MONDAY.plusDays(7)); // already ticked: from next Monday
        tick(yoga, 8);
        assertThat(streak(yoga)).isEqualTo(2);
        assertThat(board.board(user, MONDAY.plusDays(8)).habits().get(0).timesPerWeek()).isEqualTo(2);
        setToday(MONDAY.plusDays(14));
        assertThat(board.board(user, MONDAY.plusDays(14)).habits().get(0).timesPerWeek()).isEqualTo(4);

        Habit daily = habit(user, HabitType.NORMAL, 0);
        assertThatThrownBy(() -> habits.updateTimesPerWeek(daily.getId(), user, 3, MONDAY)).hasMessageContaining("fixed days");
    }

    @Test
    void aPauseKeepsTheStreakAndCostsNothing() {
        UUID user = user();
        Habit read = habit(user, HabitType.STRICT, 5);
        Habit yoga = habits.makeWeekly(habit(user, HabitType.NORMAL, 0).getId(), user, 3);
        tick(read, 0, 1);
        tick(yoga, 0, 1);
        setToday(MONDAY.plusDays(2));
        assertThatThrownBy(() -> pauses.pause(user, null, MONDAY.plusDays(1), MONDAY.plusDays(4))).hasMessageContaining("today or later");
        assertThatThrownBy(() -> pauses.pause(user, null, MONDAY.plusDays(2), MONDAY.plusDays(32))).hasMessageContaining("30 days");
        var running = pauses.pause(user, null, MONDAY.plusDays(2), MONDAY.plusDays(9));
        assertThatThrownBy(() -> pauses.pause(user, read.getId(), MONDAY.plusDays(9), MONDAY.plusDays(10))).hasMessageContaining("already paused");
        assertThat(board.board(user, MONDAY.plusDays(2)).habits()).isEmpty();

        // Back early: today is on again, the days before stay off.
        setToday(MONDAY.plusDays(8));
        assertThat(pauses.end(user, running.get(0).id())).isEmpty();
        assertThat(board.board(user, MONDAY.plusDays(8)).habits()).hasSize(2);
        assertThat(board.board(user, MONDAY.plusDays(7)).habits()).isEmpty();
        rollover.onDayClosed(user, MONDAY.plusDays(7));
        assertThat(points(user, "HABIT_PENALTY")).isZero();
        assertThat(streak(read)).isEqualTo(2);
        tick(read, 8);
        assertThat(streak(read)).isEqualTo(3);
    }

    @Test
    void oneHabitCanBePausedAndTheDayBonusStillWorks() {
        UUID user = user();
        jdbc.update("UPDATE user_settings SET commitment_bonus = 50 WHERE user_id = ?", user);
        Habit run = habit(user, HabitType.NORMAL, 0);
        Habit read = habit(user, HabitType.NORMAL, 0);
        habits.makeWeekly(habit(user, HabitType.NORMAL, 0).getId(), user, 3); // never stands in the way
        pauses.pause(user, run.getId(), MONDAY, MONDAY.plusDays(3));
        assertThat(board.board(user, MONDAY).habits()).hasSize(2);
        tick(read, 0);
        assertThat(points(user, "HABIT_COMMITMENT")).isEqualTo(50);
    }
}
