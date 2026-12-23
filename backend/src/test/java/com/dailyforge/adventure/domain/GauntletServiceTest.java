package com.dailyforge.adventure.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.habit.domain.Habit;
import com.dailyforge.habit.domain.HabitLogService;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.reward.RewardClockTestConfig;
import com.dailyforge.testsupport.TestUsers;
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** The Gauntlet (owner design 2026-12-23). */
@SpringBootTest
@Import(RewardClockTestConfig.class)
@ActiveProfiles("test")
class GauntletServiceTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 3, 16);

    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private RewardClockTestConfig.MutableClock clock;
    @Autowired private GauntletService gauntlet;
    @Autowired private HabitService habits;
    @Autowired private HabitLogService habitLogs;
    @Autowired private JdbcTemplate jdbc;

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    private static LocalDate opening(UUID user, LocalDate from) {
        return from.datesUntil(from.plusDays(15)).filter(d -> GauntletService.opensOn(user, d)).findFirst().orElseThrow();
    }

    /** Puts a known card down, in place of the random one. */
    private void card(UUID user, LocalDate on, String key, String status, Integer score) {
        jdbc.update("DELETE FROM gauntlet_day WHERE user_id = ? AND on_date = ?", user, Date.valueOf(on));
        jdbc.update("INSERT INTO gauntlet_day (user_id, on_date, closes_on, challenge_key, status, opened, score) VALUES (?, ?, ?, ?, ?, ?, ?)",
                user, Date.valueOf(on), Date.valueOf(on), key, status, !"DEALT".equals(status), score);
    }

    private int paid(UUID user, String rule) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM points_entry WHERE user_id = ? AND rule_code = ? AND reversed = FALSE",
                Integer.class, user, rule);
        return n == null ? 0 : n;
    }

    @Test
    void opensOnceOrTwiceAWeekNeverTwoDaysRunningAndNotOnAPattern() {
        Set<Integer> weekdays = new HashSet<>();
        for (int u = 0; u < 20; u++) {
            UUID user = UUID.randomUUID();
            for (int w = 0; w < 52; w++) {
                LocalDate monday = MONDAY.plusWeeks(w);
                assertThat(GauntletService.days(user, monday)).hasSizeBetween(1, 2);
                monday.datesUntil(monday.plusWeeks(1)).filter(d -> GauntletService.opensOn(user, d)).forEach(d -> {
                    weekdays.add(d.getDayOfWeek().getValue());
                    assertThat(GauntletService.opensOn(user, d.plusDays(1))).isFalse();
                });
            }
        }
        assertThat(weekdays).hasSize(7);
    }

    @Test
    void theCardStaysSealedUntilOpenedSwapsOnceAndIsGoneAtMidnight() {
        UUID user = TestUsers.create(users, settings);
        LocalDate day = opening(user, MONDAY);
        setToday(day);
        var sealed = gauntlet.status(user).card();
        assertThat(sealed.opened()).isFalse();
        assertThat(sealed.challenge()).isNull();
        assertThatThrownBy(() -> gauntlet.finish(user, 5)).isInstanceOf(ApiException.class);
        assertThat(gauntlet.home(user).open()).isTrue();
        assertThat(gauntlet.home(user).title()).isNull();

        String first = gauntlet.open(user).card().challenge().key();
        assertThat(gauntlet.status(user).card().challenge().key()).isEqualTo(first);
        String second = gauntlet.swap(user).card().challenge().key();
        assertThat(second).isNotEqualTo(first);
        assertThatThrownBy(() -> gauntlet.swap(user)).isInstanceOf(ApiException.class);

        jdbc.update("UPDATE gauntlet_day SET closes_on = on_date WHERE user_id = ?", user); // in case it's tomorrow's 5 am
        setToday(day.plusDays(1));
        var after = gauntlet.status(user);
        assertThat(after.card()).isNull();
        assertThat(after.dodged()).isEqualTo(1);
        assertThat(after.faced()).isZero();
        assertThat(gauntlet.home(user)).isNull();
    }

    @Test
    void finishingPaysOnceAndOnlyBeatingAnEarlierScorePaysMore() {
        UUID user = TestUsers.create(users, settings);
        LocalDate day = opening(user, MONDAY);
        card(user, day.minusDays(40), "TOM_HOLLAND", "DONE", 11);
        card(user, day, "TOM_HOLLAND", "DEALT", null);
        setToday(day);
        gauntlet.open(user);
        assertThat(gauntlet.status(user).card().best()).isEqualTo(11);
        assertThatThrownBy(() -> gauntlet.finish(user, null)).isInstanceOf(ApiException.class);

        assertThat(gauntlet.finish(user, 12).delta()).isEqualTo(100);

        assertThatThrownBy(() -> gauntlet.finish(user, 13)).isInstanceOf(ApiException.class);
        assertThat(paid(user, "GAUNTLET_DONE")).isEqualTo(1);
        assertThat(paid(user, "GAUNTLET_BEST")).isEqualTo(1);
        var after = gauntlet.status(user);
        assertThat(after.card().beatBest()).isTrue();
        assertThat(after.faced()).isEqualTo(2);
        assertThat(after.bests()).singleElement().satisfies(b -> assertThat(b.score()).isEqualTo(12));
    }

    @Test
    void anAlarmForTomorrowIsMarkedDoneTomorrow() {
        UUID user = TestUsers.create(users, settings);
        LocalDate day = opening(user, MONDAY);
        card(user, day, "FIVE_AM", "DEALT", null);
        jdbc.update("UPDATE gauntlet_day SET closes_on = ? WHERE user_id = ?", Date.valueOf(day.plusDays(1)), user);
        setToday(day);
        gauntlet.open(user);
        assertThatThrownBy(() -> gauntlet.finish(user, null)).isInstanceOf(ApiException.class);
        setToday(day.plusDays(1));
        assertThat(gauntlet.finish(user, null).delta()).isEqualTo(50);
    }

    private UUID onTrial(LocalDate[] day) {
        UUID user = TestUsers.create(users, settings);
        day[0] = opening(user, MONDAY);
        card(user, day[0], "HABIT", "DEALT", null);
        setToday(day[0]);
        var opened = gauntlet.open(user).card();
        assertThat(opened.challenge().title()).isNotBlank();
        gauntlet.accept(user);
        return user;
    }

    @Test
    void aHabitSeenThroughForSevenDaysPaysAndCanBeKept() {
        LocalDate[] day = new LocalDate[1];
        UUID user = onTrial(day);
        Habit habit = habits.listVisible(user).get(0);
        assertThatThrownBy(() -> gauntlet.decide(user, true)).isInstanceOf(ApiException.class);
        for (int i = 0; i < 6; i++) {
            setToday(day[0].plusDays(i));
            habitLogs.log(habit.getId(), user, day[0].plusDays(i));
        }
        assertThat(gauntlet.status(user).trial().over()).isFalse();
        setToday(day[0].plusDays(7));
        assertThat(gauntlet.status(user).trial().over()).isTrue();
        assertThat(gauntlet.home(user).trialOver()).isEqualTo(habit.getName());

        assertThat(gauntlet.decide(user, true).delta()).isEqualTo(50);

        assertThat(habits.listVisible(user)).hasSize(1);
        assertThat(gauntlet.status(user).trial()).isNull();
    }

    @Test
    void droppingAHabitTakesItOffThePageAndPaysNothingWhenUnfinished() {
        LocalDate[] day = new LocalDate[1];
        UUID user = onTrial(day);
        setToday(day[0].plusDays(2));
        assertThat(gauntlet.decide(user, false).delta()).isZero();
        assertThat(habits.listVisible(user)).isEmpty();
        assertThat(gauntlet.status(user).trial()).isNull();
    }

    @Test
    void removingTheHabitOnTheHabitsPageEndsTheTrial() {
        LocalDate[] day = new LocalDate[1];
        UUID user = onTrial(day);
        habits.deleteOrArchive(habits.listVisible(user).get(0).getId(), user);
        assertThat(gauntlet.status(user).trial()).isNull();
    }

    @Test
    void thePushIsClaimedOnceAndNotAfterTheCardWasOpened() {
        UUID user = TestUsers.create(users, settings);
        LocalDate day = opening(user, MONDAY);
        assertThat(gauntlet.claimPush(user, day)).isTrue();
        assertThat(gauntlet.claimPush(user, day)).isFalse();
    }

    @Test
    void ownChallengesAreAddedAndRemoved() {
        UUID user = TestUsers.create(users, settings);
        var own = gauntlet.addOwn(user, "  Swim 20 lengths ");
        assertThat(gauntlet.status(user).own()).containsExactly(own);
        assertThatThrownBy(() -> gauntlet.addOwn(user, "x")).isInstanceOf(ApiException.class);
        gauntlet.deleteOwn(user, own.id());
        assertThat(gauntlet.own(user)).isEmpty();
    }
}
