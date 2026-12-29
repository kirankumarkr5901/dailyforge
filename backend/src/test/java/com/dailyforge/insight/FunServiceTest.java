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
    @Autowired private com.dailyforge.insight.domain.YearWrappedService years;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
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

    private void page(UUID user, LocalDate on, Integer mood, String win) {
        var now = java.sql.Timestamp.from(java.time.Instant.now());
        jdbc.update("INSERT INTO journal_entry (user_id, entry_date, note, win, grateful, first_written_on, created_at, updated_at, mood) "
                + "VALUES (?, ?, 'n', ?, '', ?, ?, ?, ?)", user, java.sql.Date.valueOf(on), win, java.sql.Date.valueOf(on), now, now, mood);
    }

    @Test
    void theYearWrappedTellsTheYearAndKeepsTheJournalOutOfThePicture() {
        UUID user = TestUsers.create(users, settings);
        jdbc.update("UPDATE app_user SET created_at = ? WHERE id = ?", java.sql.Timestamp.valueOf("2025-12-01 00:00:00"), user);
        bench(user, LocalDate.of(2025, 12, 30), 150, 5); // another year
        bench(user, LocalDate.of(2026, 1, 5), 60, 5);
        bench(user, LocalDate.of(2026, 3, 9), 80, 5);
        runs.log(user, LocalDate.of(2026, 3, 9), 5000, 1800, RunType.EASY, null, null);
        for (int d = 1; d <= 4; d++) {
            page(user, LocalDate.of(2026, 1, d), 2, "");
            page(user, LocalDate.of(2026, 2, d), 5, d == 1 ? "Secret win" : "");
        }
        page(user, LocalDate.of(2026, 3, 1), 5, ""); // one page is not a month
        page(user, LocalDate.of(2026, 1, 9), null, "Quiet win");
        setToday(TODAY);

        var w = years.wrapped(user, 2026);
        var byKey = w.cards().stream().collect(java.util.stream.Collectors.toMap(FunService.WrappedCard::key, c -> c));
        assertThat(w.title()).isEqualTo("Your 2026 so far");
        assertThat(byKey.get("lift").detail()).startsWith("80 kg");
        assertThat(byKey.get("gain").headline()).isEqualTo(byKey.get("lift").headline());
        assertThat(byKey.get("gain").detail()).contains("From about 70 kg to 93.3 kg").contains("+23.3 kg");
        assertThat(byKey.get("bestmonth").headline()).isEqualTo("March");
        assertThat(byKey.get("mood").headline()).isEqualTo("February");
        assertThat(byKey.get("wins").detail()).isEqualTo("9 January: Quiet win\n1 February: Secret win");
        assertThat(w.share()).extracting(s -> s.label()).contains("Workout days", "Lifted", "Ran", "Top lift", "Biggest gain");
        assertThat(w.share().toString()).doesNotContain("Secret").doesNotContain("February");

        setToday(LocalDate.of(2027, 1, 1));
        assertThat(years.wrapped(user, 2026).title()).isEqualTo("Your 2026");
        assertThat(years.wrapped(user, 2024).cards()).isEmpty();
        assertThat(years.wrapped(user, 2028).cards()).isEmpty();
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
