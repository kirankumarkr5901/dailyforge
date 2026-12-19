package com.dailyforge.nutrition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.nutrition.domain.DietBreakBudget;
import com.dailyforge.nutrition.domain.TreatMealService;
import com.dailyforge.nutrition.domain.TreatMealService.State;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.reward.RewardClockTestConfig;
import com.dailyforge.testsupport.TestUsers;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(RewardClockTestConfig.class)
@ActiveProfiles("test")
class TreatMealServiceTest {

    private static final LocalDate START = LocalDate.of(2026, 5, 1);

    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private RewardClockTestConfig.MutableClock clock;
    @Autowired private TreatMealService treats;
    @Autowired private DietBreakBudget budgets;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PointsService points;

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    private void entry(UUID user, LocalDate on, String rule, int amount) {
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO points_entry (id, user_id, occurred_on, category, rule_code, amount, description,"
                        + " idempotency_key, created_at, updated_at) VALUES (?, ?, ?, 'NUTRITION', ?, ?, 'test', ?, ?, ?)",
                UUID.randomUUID(), user, Date.valueOf(on), rule, amount, "test:" + UUID.randomUUID(), now, now);
    }

    /** A day that earned both the protein target and the calorie budget. */
    private void hit(UUID user, LocalDate on) {
        entry(user, on, "PROTEIN_TARGET", 10);
        entry(user, on, "CALORIE_BUDGET", 10);
    }

    private UUID userWithPoints(int points) {
        UUID user = TestUsers.create(users, settings);
        if (points > 0) {
            setToday(START);
            this.points.award(new AwardCommand(user, START, PointsCategory.REWARD, "TEST_BALANCE", points,
                    "TEST", UUID.randomUUID(), "Test balance", "test-balance:" + UUID.randomUUID()));
        }
        return user;
    }

    private int total(UUID user) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ?", Integer.class, user);
    }

    @Test
    void tenOfFourteenBothTargetDaysEarnATreatMealForSevenDays() {
        UUID user = userWithPoints(1000);
        LocalDate today = START.plusDays(14);
        setToday(today);
        for (int i = 1; i <= 9; i++) {
            hit(user, today.minusDays(i));
        }
        // Protein alone doesn't count.
        entry(user, today.minusDays(12), "PROTEIN_TARGET", 10);
        assertThat(treats.status(user).state()).isEqualTo(State.NONE);

        hit(user, today.minusDays(13));
        var status = treats.status(user);
        assertThat(status.state()).isEqualTo(State.READY);
        assertThat(status.useBy()).isEqualTo(today.plusDays(6));
        assertThat(status.canPostpone()).isTrue();

        // Unused past its week, it's gone, and the same days don't earn another.
        setToday(today.plusDays(7));
        assertThat(treats.status(user).state()).isEqualTo(State.NONE);
    }

    @Test
    void usingItCostsThePriceAndGrowsTodaysBudgetUntilUndone() {
        UUID user = userWithPoints(1000);
        LocalDate today = START.plusDays(14);
        setToday(today);
        for (int i = 1; i <= 10; i++) {
            hit(user, today.minusDays(i));
        }
        int before = total(user);

        treats.use(user);
        assertThat(total(user)).isEqualTo(before - 250);
        assertThat(budgets.budgetFor(user, today, 2000)).isEqualTo(2700);
        assertThat(budgets.budgetFor(user, today.minusDays(1), 2000)).isEqualTo(2000);
        assertThat(treats.status(user).state()).isEqualTo(State.USED_TODAY);

        treats.undo(user);
        assertThat(total(user)).isEqualTo(before);
        assertThat(budgets.budgetFor(user, today, 2000)).isEqualTo(2000);
        assertThat(treats.status(user).state()).isEqualTo(State.READY);

        // Used, the next one needs fresh days: tomorrow there's nothing to use.
        treats.use(user);
        setToday(today.plusDays(1));
        assertThat(treats.status(user).state()).isEqualTo(State.NONE);
        assertThatThrownBy(() -> treats.use(user)).isInstanceOf(ApiException.class);
    }

    @Test
    void notEnoughPointsIsRefused() {
        UUID user = userWithPoints(0);
        LocalDate today = START.plusDays(14);
        setToday(today);
        for (int i = 1; i <= 10; i++) {
            hit(user, today.minusDays(i));
        }
        assertThatThrownBy(() -> treats.use(user)).isInstanceOf(ApiException.class);
        assertThat(treats.status(user).state()).isEqualTo(State.READY);
    }

    @Test
    void postponedOnceItUnlocksAfterFiveOfTheNextSevenDays() {
        UUID user = userWithPoints(1000);
        LocalDate today = START.plusDays(14);
        setToday(today);
        for (int i = 1; i <= 10; i++) {
            hit(user, today.minusDays(i));
        }
        var waiting = treats.postpone(user);
        assertThat(waiting.state()).isEqualTo(State.WAITING);
        assertThat(waiting.useBy()).isEqualTo(today.plusDays(7));
        assertThatThrownBy(() -> treats.postpone(user)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> treats.use(user)).isInstanceOf(ApiException.class);

        for (int i = 1; i <= 4; i++) {
            hit(user, today.plusDays(i));
        }
        setToday(today.plusDays(5));
        var four = treats.status(user);
        assertThat(four.state()).isEqualTo(State.WAITING);
        assertThat(four.postponedHits()).isEqualTo(4);

        hit(user, today.plusDays(5));
        setToday(today.plusDays(6));
        var ready = treats.status(user);
        assertThat(ready.state()).isEqualTo(State.READY);
        assertThat(ready.canPostpone()).isFalse();
        treats.use(user);
        assertThat(budgets.budgetFor(user, today.plusDays(6), 2000)).isEqualTo(2700);
    }

    @Test
    void aPostponedTreatThatCanNoLongerReachFiveDaysIsLost() {
        UUID user = userWithPoints(1000);
        LocalDate today = START.plusDays(14);
        setToday(today);
        for (int i = 1; i <= 10; i++) {
            hit(user, today.minusDays(i));
        }
        treats.postpone(user);
        // Three days in with none counted: at most 3 more can close before its last day.
        setToday(today.plusDays(4));
        assertThat(treats.status(user).state()).isEqualTo(State.NONE);
    }
}
