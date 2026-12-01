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
    void futureDaysAndImpossibleCountsAreRefused() {
        UUID user = TestUsers.create(users, settings);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        assertThatThrownBy(() -> steps.set(user, today.plusDays(2), 100)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> steps.set(user, today, 200_000)).isInstanceOf(ApiException.class);
    }
}
