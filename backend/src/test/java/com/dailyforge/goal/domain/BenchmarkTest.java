package com.dailyforge.goal.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Benchmarks: best of the last 4 weeks against the 4 before, targets, due dates, hand entries. */
@SpringBootTest
@ActiveProfiles("test")
class BenchmarkTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    @Autowired private BenchmarkService benchmarks;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;

    private static BenchmarkService.Test test(String key) {
        return BenchmarkService.TESTS.stream().filter(t -> t.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void theBestOfTheLastFourWeeksIsComparedWithTheFourBefore() {
        var view = BenchmarkService.view(test("bench"), List.of(
                new BenchmarkService.Result(TODAY.minusDays(3), 70),
                new BenchmarkService.Result(TODAY.minusDays(10), 72.5),
                new BenchmarkService.Result(TODAY.minusDays(30), 67.5),
                new BenchmarkService.Result(TODAY.minusDays(70), 80)), TODAY, new BigDecimal("74"));

        assertThat(view.best().value()).isEqualTo(72.5);
        assertThat(view.previous().value()).isEqualTo(67.5); // 70 days ago is outside both windows
        assertThat(view.lastDone()).isEqualTo(TODAY.minusDays(3));
        assertThat(view.dueOn()).isEqualTo(TODAY.plusDays(25));
        assertThat(view.target()).isEqualTo("75 kg × 5 (body weight)");
    }

    @Test
    void theFiveKmIsBetterWhenFasterAndDueEveryEightWeeks() {
        var view = BenchmarkService.view(test("run5k"), List.of(
                new BenchmarkService.Result(TODAY.minusDays(1), 1700),
                new BenchmarkService.Result(TODAY.minusDays(5), 1620)), TODAY, null);
        assertThat(view.best().value()).isEqualTo(1620);
        assertThat(view.dueOn()).isEqualTo(TODAY.minusDays(1).plusDays(56));
    }

    @Test
    void aTestDoneLongAgoStillShowsItsLastResultAndIsOverdue() {
        var view = BenchmarkService.view(test("hang"), List.of(new BenchmarkService.Result(TODAY.minusDays(90), 40)), TODAY, null);
        assertThat(view.best().value()).isEqualTo(40);
        assertThat(view.previous()).isNull();
        assertThat(view.dueOn()).isBefore(TODAY);
        assertThat(BenchmarkService.view(test("hang"), List.of(), TODAY, null).dueOn()).isNull();
    }

    @Test
    void mobilityTestsAreEnteredByHandOncePerDay() {
        UUID user = TestUsers.create(users, settings);
        benchmarks.record(user, "kneewall", new BigDecimal("7"), TODAY.minusDays(30), TODAY);
        benchmarks.record(user, "kneewall", new BigDecimal("8"), TODAY, TODAY);
        benchmarks.record(user, "kneewall", new BigDecimal("9.5"), TODAY, TODAY); // replaces today's

        var knee = benchmarks.all(user, TODAY).stream().filter(v -> v.test().key().equals("kneewall")).findFirst().orElseThrow();
        assertThat(knee.best().value()).isEqualTo(9.5);
        assertThat(knee.previous().value()).isEqualTo(7);
        assertThat(benchmarks.all(user, TODAY)).hasSize(7);

        assertThatThrownBy(() -> benchmarks.record(user, "bench", BigDecimal.TEN, TODAY, TODAY)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> benchmarks.record(user, "squathold", BigDecimal.TEN, TODAY.plusDays(1), TODAY))
                .isInstanceOf(ApiException.class);
    }
}
