package com.dailyforge.insight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.insight.domain.FunService;
import com.dailyforge.journal.domain.LetterService;
import com.dailyforge.reward.RewardClockTestConfig;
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
import org.springframework.test.context.ActiveProfiles;

/** The fun stats and letters to future you (owner decisions 2026-12-12). */
@SpringBootTest
@Import(RewardClockTestConfig.class)
@ActiveProfiles("test")
class FunServiceTest {

    private static final UUID BENCH = UUID.fromString("0c2f5b20-0000-4000-8000-000000000001");
    /** A Wednesday. */
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 11);

    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private RewardClockTestConfig.MutableClock clock;
    @Autowired private FunService fun;
    @Autowired private LetterService letters;
    @Autowired private RunService runs;
    @Autowired private WorkoutSetService sets;

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    private void bench(UUID user, LocalDate on, double kg, int reps) {
        setToday(on);
        sets.logSet(user, on, BENCH, null, null, BigDecimal.valueOf(kg), WeightMode.COMBINED, null, reps);
    }

    @Test
    void theForecastFollowsARisingBench() {
        UUID user = TestUsers.create(users, settings);
        // Monday-to-Sunday weeks before this one, each a little heavier.
        for (int w = 6; w >= 1; w--) {
            bench(user, TODAY.minusWeeks(w), 60 + (6 - w) * 2.5, 5);
        }
        setToday(TODAY);
        var lift = fun.forecast(user).lifts().stream().filter(l -> l.lift().equals("Bench press")).findFirst().orElseThrow();

        assertThat(lift.reachBy()).isNotNull().isAfter(TODAY.minusDays(7));
        assertThat(lift.targetKg()).isGreaterThan(lift.currentKg());
    }

    @Test
    void onThisDayFallsBackToAMonthAgo() {
        UUID user = TestUsers.create(users, settings);
        setToday(TODAY.minusMonths(1));
        runs.log(user, TODAY.minusMonths(1), 5000, 1800, RunType.EASY, null, null);
        setToday(TODAY);
        runs.log(user, TODAY, 6000, 2000, RunType.EASY, null, null);

        var day = fun.onThisDay(user);

        assertThat(day.label()).isEqualTo("A month ago today");
        assertThat(day.then()).contains("5 km");
        assertThat(day.now()).contains("6 km");
    }

    @Test
    void theEmberCountsActiveDaysAndWrappedHasCards() {
        UUID user = TestUsers.create(users, settings);
        setToday(TODAY.minusDays(2));
        runs.log(user, TODAY.minusDays(2), 5000, 1800, RunType.EASY, null, null);
        setToday(TODAY);
        runs.log(user, TODAY, 5000, 1800, RunType.EASY, null, null);

        assertThat(fun.ember(user).activeDays()).isEqualTo(2);
        assertThat(fun.ember(user).todayActive()).isTrue();
        assertThat(fun.wrapped(user, TODAY).cards()).extracting(FunService.WrappedCard::key).contains("points", "distance");
    }

    @Test
    void aLetterStaysLockedUntilItsDay() {
        UUID user = TestUsers.create(users, settings);
        setToday(TODAY);
        assertThatThrownBy(() -> letters.write(user, "Hello from March.", TODAY.plusDays(3))).hasMessageContaining("a week");
        var letter = letters.write(user, "Hello from March, keep going.", TODAY.plusWeeks(2));
        assertThat(letter.body()).isNull();
        assertThatThrownBy(() -> letters.open(user, letter.id())).hasMessageContaining("opens on");

        setToday(TODAY.plusWeeks(2));
        assertThat(letters.claimDue(user, TODAY.plusWeeks(2))).isEqualTo(1);
        assertThat(letters.claimDue(user, TODAY.plusWeeks(2))).isZero();
        assertThat(letters.ready(user)).hasSize(1);
        assertThat(letters.open(user, letter.id()).body()).isEqualTo("Hello from March, keep going.");
        assertThat(letters.ready(user)).isEmpty();
    }
}
