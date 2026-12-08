package com.dailyforge.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.activity.domain.StepsService;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Daily steps: one count a day, 15 points once it reaches 8,000, taken back below it. */
@SpringBootTest
@ActiveProfiles("test")
class StepsTest {

    @Autowired private StepsService steps;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private JdbcTemplate jdbc;

    private int points(UUID user) {
        Integer sum = jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ? AND rule_code = 'STEPS_TARGET'",
                Integer.class, user);
        return sum == null ? 0 : sum;
    }

    @Test
    void reachingTheTargetPaysOnceAndDroppingBelowTakesItBack() {
        UUID user = TestUsers.create(users, settings);
        LocalDate today = steps.today(user);
        steps.set(user, today, 5000);
        assertThat(points(user)).isZero();
        var w = steps.set(user, today, 8200);
        assertThat(w.day().steps()).isEqualTo(8200);
        assertThat(w.day().target()).isEqualTo(8000);
        assertThat(points(user)).isEqualTo(15);
        steps.set(user, today, 9000);
        assertThat(points(user)).isEqualTo(15);
        steps.set(user, today, 7000);
        assertThat(points(user)).isZero();
        assertThat(steps.get(user, today).steps()).isEqualTo(7000);
    }

    @Test
    void aSecondInsertForTheSameDayIsSkippedNotAnError() {
        // The lost side of two saves at once: it must see 0 rows, not a duplicate-key error,
        // which on PostgreSQL would abort the transaction and fail the save.
        UUID user = TestUsers.create(users, settings);
        LocalDate today = steps.today(user);
        steps.set(user, today, 4000);
        int inserted = jdbc.update(
                "INSERT INTO daily_steps (user_id, occurred_on, steps, reached_on, updated_at) "
                        + "VALUES (?, ?, ?, NULL, CURRENT_TIMESTAMP) ON CONFLICT DO NOTHING",
                user, today, 6000);
        assertThat(inserted).isZero();
        assertThat(steps.set(user, today, 6000).day().steps()).isEqualTo(6000);
    }

    @Test
    void futureDaysAndImpossibleCountsAreRefused() {
        UUID user = TestUsers.create(users, settings);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        assertThatThrownBy(() -> steps.set(user, today.plusDays(2), 100)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> steps.set(user, today, 200_000)).isInstanceOf(ApiException.class);
    }

    @Test
    void aMissedDayCanBeFilledInButOnlyYesterdayStillPays() {
        UUID user = TestUsers.create(users, settings);
        LocalDate today = steps.today(user);
        var yesterday = steps.set(user, today.minusDays(1), 9000);
        assertThat(yesterday.day().earnsPoints()).isTrue();
        assertThat(points(user)).isEqualTo(15);

        var older = steps.set(user, today.minusDays(3), 9500);
        assertThat(older.day().earnsPoints()).isFalse();
        assertThat(older.day().steps()).isEqualTo(9500);
        assertThat(points(user)).isEqualTo(15); // saved, but no points for three days ago
    }

    @Test
    void eachPersonCanSetTheirOwnTarget() {
        UUID user = TestUsers.create(users, settings);
        var mine = settings.findById(user).orElseThrow();
        mine.setStepsTarget(6000);
        settings.save(mine);
        LocalDate today = steps.today(user);
        var w = steps.set(user, today, 6500);
        assertThat(w.day().target()).isEqualTo(6000);
        assertThat(points(user)).isEqualTo(15);
    }
}
