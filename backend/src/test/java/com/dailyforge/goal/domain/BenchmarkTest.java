package com.dailyforge.goal.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.ReconcileScope;
import com.dailyforge.testsupport.TestUsers;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.TreeMap;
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
    @Autowired private PointsService points;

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

    /** The first day of a test's n-th window after the epoch. */
    private static LocalDate windowStart(BenchmarkService.Test t, int n) {
        return BenchmarkService.EPOCH.plusDays((long) n * t.everyDays());
    }

    private static List<String> kinds(List<BenchmarkService.Award> awards) {
        return awards.stream().map(a -> a.kind() + "@" + a.window()).toList();
    }

    @Test
    void aTestRedoneInTheNextWindowIsOnTimeAndANewBestWhenItBeatsTheOneBefore() {
        var t = test("pullups");
        var awards = BenchmarkService.awardsFor(t, List.of(
                new BenchmarkService.Result(windowStart(t, 30).plusDays(2), 6),
                new BenchmarkService.Result(windowStart(t, 31).plusDays(1), 6),   // on time, not better
                new BenchmarkService.Result(windowStart(t, 31).plusDays(5), 7),   // better: new best
                new BenchmarkService.Result(windowStart(t, 31).plusDays(9), 8),   // only one best per window
                new BenchmarkService.Result(windowStart(t, 33).plusDays(1), 9)),  // skipped a window: nothing
                new TreeMap<>());
        assertThat(kinds(awards)).containsExactly("ontime@31", "best@31");
        assertThat(awards.get(1).on()).isEqualTo(windowStart(t, 31).plusDays(5));
    }

    @Test
    void theTargetPaysOnceAndLiftsUseTheBodyWeightOfThatDay() {
        var t = test("bench");
        var weights = new TreeMap<LocalDate, Double>();
        weights.put(windowStart(t, 30), 80.0);
        weights.put(windowStart(t, 32), 76.0);
        var awards = BenchmarkService.awardsFor(t, List.of(
                new BenchmarkService.Result(windowStart(t, 31), 77.5),            // short of 80
                new BenchmarkService.Result(windowStart(t, 32).plusDays(1), 75),  // meets 75 (76 rounded)
                new BenchmarkService.Result(windowStart(t, 32).plusDays(3), 80)),
                weights);
        assertThat(kinds(awards)).containsExactly("target@0", "ontime@32", "best@32");
        assertThat(awards.get(0).on()).isEqualTo(windowStart(t, 32).plusDays(1));
        // No body weight, no lift target.
        assertThat(kinds(BenchmarkService.awardsFor(t, List.of(new BenchmarkService.Result(windowStart(t, 31), 200)), new TreeMap<>())))
                .isEmpty();
    }

    @Test
    void theFiveKmHasNoTargetAndFasterIsTheBest() {
        var t = test("run5k");
        var awards = BenchmarkService.awardsFor(t, List.of(
                new BenchmarkService.Result(windowStart(t, 10), 1700),
                new BenchmarkService.Result(windowStart(t, 11).plusDays(3), 1650)),
                new TreeMap<>());
        assertThat(kinds(awards)).containsExactly("ontime@11", "best@11");
    }

    @Test
    void recordingATestReconcilesItsPointsOnce() {
        UUID user = TestUsers.create(users, settings);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        benchmarks.record(user, "kneewall", new BigDecimal("8"), today.minusDays(28), today);
        benchmarks.record(user, "kneewall", new BigDecimal("11"), today, today);

        var first = points.reconcile(user, new ReconcileScope.Benchmark(user));
        assertThat(first.delta()).isEqualTo(100 + 20 + 10); // target 10 cm, new best, on time
        assertThat(first.celebrations()).isNotEmpty();
        assertThat(points.reconcile(user, new ReconcileScope.Benchmark(user)).delta()).isZero();

        // Today's result taken down to below the old one: the best and the target go back.
        benchmarks.record(user, "kneewall", new BigDecimal("7"), today, today);
        assertThat(points.reconcile(user, new ReconcileScope.Benchmark(user)).delta()).isEqualTo(-120);
    }
}
