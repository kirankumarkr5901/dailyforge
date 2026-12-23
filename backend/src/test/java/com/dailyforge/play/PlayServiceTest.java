package com.dailyforge.play;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.body.domain.BodyInsightService;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.play.domain.CoachService;
import com.dailyforge.play.domain.FitnessAgeModel;
import com.dailyforge.play.domain.FitnessAgeService;
import com.dailyforge.play.domain.PredictionService;
import com.dailyforge.play.domain.RouletteService;
import com.dailyforge.play.domain.TrophyService;
import com.dailyforge.reward.RewardClockTestConfig;
import com.dailyforge.run.domain.RunService;
import com.dailyforge.run.domain.RunType;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutSetService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** The third batch of fun ideas (owner decisions 2026-12-12). */
@SpringBootTest
@Import(RewardClockTestConfig.class)
@ActiveProfiles("test")
class PlayServiceTest {

    private static final UUID BENCH = UUID.fromString("0c2f5b20-0000-4000-8000-000000000001");
    private static final UUID PULL_UP = UUID.fromString("0c2f5b20-0000-4000-8000-00000000000c");
    /** A Monday. */
    private static final LocalDate MONDAY = LocalDate.of(2026, 3, 9);

    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private RewardClockTestConfig.MutableClock clock;
    @Autowired private FitnessAgeService fitnessAge;
    @Autowired private com.dailyforge.insight.domain.FunService fun;
    @Autowired private PredictionService predictions;
    @Autowired private RouletteService roulette;
    @Autowired private TrophyService trophies;
    @Autowired private CoachService coach;
    @Autowired private BodyInsightService insights;
    @Autowired private com.dailyforge.body.domain.BodyMetricService body;
    @Autowired private RunService runs;
    @Autowired private WorkoutSetService sets;
    @Autowired private JdbcTemplate jdbc;

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    private void birthDate(UUID user, LocalDate date) {
        var s = settings.findById(user).orElseThrow();
        s.setBirthDate(date);
        settings.save(s);
    }

    private void run(UUID user, LocalDate on, int metres, int seconds) {
        setToday(on);
        runs.log(user, on, metres, seconds, RunType.EASY, null, null);
    }

    private void bench(UUID user, LocalDate on, double kg) {
        setToday(on);
        sets.logSet(user, on, BENCH, null, null, BigDecimal.valueOf(kg), WeightMode.COMBINED, null, 5);
    }

    @Test
    void fitnessAgeNeedsABirthDateASexAndThreeTests() {
        UUID user = TestUsers.create(users, settings);
        setToday(MONDAY);
        assertThat(fitnessAge.get(user).missing()).isEqualTo("BIRTH_DATE");
        birthDate(user, LocalDate.of(1996, 1, 1));
        assertThat(fitnessAge.get(user).missing()).isEqualTo("SEX");
        insights.saveProfile(user, BodyInsightService.Sex.MALE, null);
        assertThat(fitnessAge.get(user).missing()).isEqualTo("TESTS");

        // Typical at 25 for a man: 8 pull-ups, bench 0.9 x body weight for 5, 5 km in 27:30.
        body.setWeight(user, MONDAY, BigDecimal.valueOf(80));
        sets.logSet(user, MONDAY, PULL_UP, null, null, BigDecimal.ZERO, WeightMode.COMBINED, null, 8);
        sets.logSet(user, MONDAY, BENCH, null, null, BigDecimal.valueOf(72), WeightMode.COMBINED, null, 5);
        run(user, MONDAY, 5000, 1650);
        setToday(MONDAY);
        var fa = fitnessAge.get(user);

        assertThat(fa.missing()).isNull();
        assertThat(fa.actualAge()).isEqualTo(30);
        // A little better than typical for 30, so a little younger, and exactly what the model says.
        var expected = FitnessAgeModel.assess(30, BodyInsightService.Sex.MALE, 80.0,
                Map.of("bench", 72.0, "pullups", 8.0, "run5k", 1650.0)).orElseThrow();
        assertThat(fa.fitnessAge()).isEqualTo(expected.fitnessAge()).isBetween(27, 30);
        assertThat(fa.tests()).hasSize(3);
        assertThat(fa.untested()).containsExactlyInAnyOrder("Back squat", "Dead hang");
        assertThat(fa.trend()).isNull();
    }

    @Test
    void fitnessAgeShowsTheChangeSinceTheEarlierAssessment() {
        UUID user = TestUsers.create(users, settings);
        LocalDate before = MONDAY.minusDays(28);
        setToday(before);
        birthDate(user, LocalDate.of(1996, 1, 1));
        insights.saveProfile(user, BodyInsightService.Sex.MALE, null);
        body.setWeight(user, before, BigDecimal.valueOf(80));
        sets.logSet(user, before, PULL_UP, null, null, BigDecimal.ZERO, WeightMode.COMBINED, null, 8);
        sets.logSet(user, before, BENCH, null, null, BigDecimal.valueOf(72), WeightMode.COMBINED, null, 5);
        run(user, before, 5000, 2100);

        setToday(MONDAY);
        sets.logSet(user, MONDAY, PULL_UP, null, null, BigDecimal.ZERO, WeightMode.COMBINED, null, 8);
        sets.logSet(user, MONDAY, BENCH, null, null, BigDecimal.valueOf(72), WeightMode.COMBINED, null, 5);
        run(user, MONDAY, 5000, 1650);
        setToday(MONDAY);
        var fa = fitnessAge.get(user);

        assertThat(fa.trend()).isNotNull();
        assertThat(fa.trend().sinceDate()).isEqualTo(before);
        assertThat(fa.trend().delta()).isNegative();

        // Each month's Wrapped shows fitness age as it stood then, not today's.
        var then = fitnessAge.asOf(user, before);
        assertThat(then.fitnessAge()).isGreaterThan(fa.fitnessAge());
        assertThat(then.trend()).isNull();
        assertThat(wrappedAge(user, before)).isEqualTo(String.valueOf(then.fitnessAge()));
        assertThat(wrappedAge(user, MONDAY)).isEqualTo(String.valueOf(fa.fitnessAge()));
        // Nothing logged yet, or not started: no card.
        assertThat(fun.wrapped(user, before.minusMonths(2)).cards()).isEmpty();
        assertThat(fun.wrapped(user, MONDAY.plusMonths(1)).cards()).isEmpty();
    }

    private String wrappedAge(UUID user, LocalDate month) {
        return fun.wrapped(user, month).cards().stream().filter(c -> c.key().equals("fitnessage"))
                .map(com.dailyforge.insight.domain.FunService.WrappedCard::headline).findFirst().orElse(null);
    }

    @Test
    void aWeekPredictionIsMadeOnMondayAndScoredAfterSunday() {
        UUID user = TestUsers.create(users, settings);
        setToday(MONDAY);
        predictions.predict(user, 2, 10);
        assertThatThrownBy(() -> predictions.predict(user, 3, 10)).isInstanceOf(ApiException.class);

        bench(user, MONDAY, 60);
        bench(user, MONDAY.plusDays(2), 60);
        run(user, MONDAY.plusDays(3), 10_200, 3600);
        setToday(MONDAY.plusDays(7));
        predictions.onDayClosed(user, MONDAY.plusDays(6));
        predictions.onDayClosed(user, MONDAY.plusDays(6));

        var last = predictions.status(user).last();
        assertThat(last.result()).isEqualTo(PredictionService.Result.EXACT);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ? AND rule_code = 'PREDICT_WEEK'",
                Integer.class, user)).isEqualTo(40);

        setToday(MONDAY.plusDays(9));
        assertThatThrownBy(() -> predictions.predict(user, 3, 10)).isInstanceOf(ApiException.class);
    }

    @Test
    void theRouletteAllowsOneRespinAndKeepsTheDaysResult() {
        UUID user = TestUsers.create(users, settings);
        setToday(MONDAY);
        roulette.addOption(user, "Rock climbing");
        assertThat(roulette.status(user).options()).hasSize(6);

        var first = roulette.spin(user).today();
        assertThat(first.spinsLeft()).isEqualTo(1);
        var second = roulette.spin(user).today();
        assertThat(second.label()).isNotEqualTo(first.label());
        assertThat(second.spinsLeft()).isZero();
        assertThatThrownBy(() -> roulette.spin(user)).isInstanceOf(ApiException.class);
        assertThat(roulette.status(user).today().label()).isEqualTo(second.label());
    }

    @Test
    void trophiesShowTheBestAsGoldAndTheBestBeforeItAsSilver() {
        UUID user = TestUsers.create(users, settings);
        bench(user, MONDAY.minusDays(20), 60);
        bench(user, MONDAY.minusDays(10), 70);
        bench(user, MONDAY.minusDays(5), 65);
        run(user, MONDAY.minusDays(8), 5000, 1800);
        run(user, MONDAY.minusDays(2), 5000, 1700);
        setToday(MONDAY);

        var shelf = trophies.shelf(user);
        var lift = shelf.stream().filter(t -> t.group() == TrophyService.Group.LIFT).findFirst().orElseThrow();
        assertThat(lift.gold().on()).isEqualTo(MONDAY.minusDays(10));
        assertThat(lift.silver().on()).isEqualTo(MONDAY.minusDays(20));
        var fiveK = shelf.stream().filter(t -> t.key().equals("run:5000")).findFirst().orElseThrow();
        assertThat(fiveK.gold().on()).isEqualTo(MONDAY.minusDays(2));
        assertThat(fiveK.silver().on()).isEqualTo(MONDAY.minusDays(8));
    }

    @Test
    void theCoachKnowsTheBirthdayAndTheTrainingDays() {
        UUID user = TestUsers.create(users, settings);
        bench(user, MONDAY.minusDays(1), 60);
        bench(user, MONDAY, 60);
        birthDate(user, LocalDate.of(1990, 3, 9));
        setToday(MONDAY);

        var today = coach.today(user);
        assertThat(today.birthday()).isTrue();
        assertThat(today.trainingDays()).isEqualTo(2);
        assertThat(today.trainedToday()).isTrue();
        assertThat(today.voice()).isEqualTo("STANDARD");
    }
}
