package com.dailyforge.challenge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.challenge.domain.ChallengeService;
import com.dailyforge.challenge.domain.ChallengeService.Kind;
import com.dailyforge.challenge.domain.ChallengeService.Status;
import com.dailyforge.challenge.domain.ExercisePlan;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.forge.ForgeClockTestConfig;
import com.dailyforge.habit.domain.HabitBoardService;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** A 30-day exercise challenge end to end (owner decisions 2026-12-12). */
@SpringBootTest
@Import(ForgeClockTestConfig.class)
@ActiveProfiles("test")
class ExerciseChallengeTest {

    @Autowired private ChallengeService challenges;
    @Autowired private HabitBoardService board;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private ForgeClockTestConfig.MutableClock clock;

    private static final LocalDate DAY_ONE = LocalDate.of(2026, 5, 4);
    private UUID user;

    @BeforeEach
    void setUp() {
        setToday(DAY_ONE);
        user = TestUsers.create(users, settings);
    }

    private void setDay(int dayNumber) {
        setToday(DAY_ONE.plusDays(dayNumber - 1L));
    }

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    @Test
    void dayOneIsTheTestThenEachDayNeedsItsTarget() {
        var c = challenges.createExercise(user, ExercisePlan.Exercise.PLANK);
        assertThat(c.kind()).isEqualTo(Kind.EXERCISE);
        assertThat(c.lengthDays()).isEqualTo(30);
        assertThat(c.bonusPoints()).isEqualTo(300);
        assertThat(c.testValue()).isNull();
        assertThat(c.targetToday()).isNull();

        // Its habit is hidden from the Habits board.
        assertThat(board.board(user, DAY_ONE).habits()).noneMatch(h -> h.id().equals(c.habitId()));

        var test = challenges.logAttempt(user, c.id(), 60);
        assertThat(test.met()).isTrue();
        assertThat(test.challenge().testValue()).isEqualTo(60);
        assertThat(test.challenge().doneToday()).isTrue();
        assertThat(test.points().delta()).isZero();

        setDay(2);
        var day2 = challenges.list(user).get(0);
        assertThat(day2.targetToday()).isEqualTo(30);
        var short1 = challenges.logAttempt(user, c.id(), 20);
        assertThat(short1.met()).isFalse();
        assertThat(short1.challenge().doneToday()).isFalse();
        // Logging again keeps the best and counts once the target is reached.
        var hit = challenges.logAttempt(user, c.id(), 35);
        assertThat(hit.met()).isTrue();
        assertThat(hit.challenge().todayValue()).isEqualTo(35);
        assertThat(hit.challenge().doneInARow()).isEqualTo(2);
    }

    @Test
    void restDaysTakeNoLogAndAMissedDayRestarts() {
        var c = challenges.createExercise(user, ExercisePlan.Exercise.HYPEREXTENSION);
        challenges.logAttempt(user, c.id(), 20);
        for (int day = 2; day <= 6; day++) {
            setDay(day);
            challenges.logAttempt(user, c.id(), 40);
        }
        setDay(7);
        var rest = challenges.list(user).get(0);
        assertThat(rest.restToday()).isTrue();
        assertThat(rest.targetToday()).isNull();
        assertThatThrownBy(() -> challenges.logAttempt(user, c.id(), 40)).isInstanceOf(ApiException.class);

        setDay(8);
        var after = challenges.list(user).get(0);
        assertThat(after.status()).isEqualTo(Status.ACTIVE);
        assertThat(after.dayNumber()).isEqualTo(8);
        assertThat(after.restarts()).isZero();

        // Day 8 missed: day 9 starts again at day 1, with no new test.
        setDay(9);
        var restarted = challenges.list(user).get(0);
        assertThat(restarted.dayNumber()).isEqualTo(1);
        assertThat(restarted.restarts()).isEqualTo(1);
        assertThat(restarted.testValue()).isEqualTo(20);
        assertThat(restarted.targetToday()).isEqualTo(10);
    }
}
