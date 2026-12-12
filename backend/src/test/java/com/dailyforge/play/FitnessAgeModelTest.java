package com.dailyforge.play;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.body.domain.BodyInsightService.Sex;
import com.dailyforge.play.domain.FitnessAgeModel;
import com.dailyforge.play.domain.FitnessAgeModel.Assessment;
import com.dailyforge.play.domain.FitnessAgeModel.Tier;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The fitness age arithmetic, without Spring or a database (owner rework 2026-12-12). */
class FitnessAgeModelTest {

    private static final int AGE = 25;
    private static final double WEIGHT = 75;

    private static Assessment assess(Map<String, Double> results) {
        return FitnessAgeModel.assess(AGE, Sex.MALE, WEIGHT, results).orElseThrow();
    }

    /** The owner's case: bench and pull-ups strong, squat solid, 5 km weak (33:00). */
    private static final Map<String, Double> OWNER = Map.of(
            "bench", 85.0, "squat", 80.0, "pullups", 12.0, "run5k", 1980.0);

    @Test
    void oneWeakTestNoLongerMakesAStrongPersonLookDecadesOlder() {
        Assessment a = assess(OWNER);

        // The old plain average of matched ages gave 36 here.
        assertThat(a.fitnessAge()).isLessThanOrEqualTo(AGE + 3);
        assertThat(a.actualAge()).isEqualTo(AGE);
        assertThat(a.tests()).extracting(FitnessAgeModel.TestScore::key)
                .first().isIn("bench", "pullups");
        assertThat(a.tests()).extracting(FitnessAgeModel.TestScore::key).last().isEqualTo("run5k");
    }

    @Test
    void testsAreListedHighestScoreFirst() {
        var scores = assess(OWNER).tests().stream().map(FitnessAgeModel.TestScore::score).toList();
        assertThat(scores).isSortedAccordingTo((x, y) -> Integer.compare(y, x));
    }

    @Test
    void allEliteClampsFifteenYearsYounger() {
        Assessment a = assess(Map.of(
                "bench", 200.0, "squat", 250.0, "pullups", 40.0, "hang", 300.0, "run5k", 900.0));

        assertThat(a.tests()).allMatch(t -> t.tier() == Tier.ELITE);
        assertThat(a.fitnessAge()).isEqualTo(AGE - 15);
        assertThat(a.maintain()).isTrue();
        assertThat(a.nextMilestone()).isNull();
    }

    @Test
    void allWeakClampsFifteenYearsOlder() {
        Assessment a = assess(Map.of(
                "bench", 10.0, "squat", 10.0, "pullups", 0.0, "hang", 1.0, "run5k", 4000.0));

        assertThat(a.tests()).allMatch(t -> t.tier() == Tier.STARTING);
        assertThat(a.fitnessAge()).isEqualTo(AGE + 15);
        assertThat(a.maintain()).isFalse();
    }

    @Test
    void tierBoundariesSitAt20_40_60_75_90() {
        assertThat(Tier.of(0)).isEqualTo(Tier.STARTING);
        assertThat(Tier.of(19)).isEqualTo(Tier.STARTING);
        assertThat(Tier.of(20)).isEqualTo(Tier.BUILDING);
        assertThat(Tier.of(39)).isEqualTo(Tier.BUILDING);
        assertThat(Tier.of(40)).isEqualTo(Tier.FIT);
        assertThat(Tier.of(59)).isEqualTo(Tier.FIT);
        assertThat(Tier.of(60)).isEqualTo(Tier.STRONG);
        assertThat(Tier.of(74)).isEqualTo(Tier.STRONG);
        assertThat(Tier.of(75)).isEqualTo(Tier.ADVANCED);
        assertThat(Tier.of(89)).isEqualTo(Tier.ADVANCED);
        assertThat(Tier.of(90)).isEqualTo(Tier.ELITE);
        assertThat(Tier.of(100)).isEqualTo(Tier.ELITE);
    }

    @Test
    void aTypicalResultScores50AndSoGivesTheRealAge() {
        // Typical at 25 for a man: bench 0.9 x body weight, squat 1.1 x, 8 pull-ups, 5 km in 27:30.
        Assessment a = assess(Map.of("bench", 67.5, "squat", 82.5, "pullups", 8.0, "run5k", 1650.0));

        assertThat(a.tests()).allMatch(t -> t.score() == 50);
        assertThat(a.overallScore()).isEqualTo(50);
        assertThat(a.fitnessAge()).isEqualTo(AGE);
    }

    @Test
    void theMilestoneTargetsTheWeakestTestsNextTier() {
        Assessment a = assess(OWNER);
        var weakest = a.tests().get(a.tests().size() - 1);
        var m = a.nextMilestone();

        assertThat(m.key()).isEqualTo(weakest.key()).isEqualTo("run5k");
        assertThat(m.targetTier()).isEqualTo(weakest.tier().next());

        // Hitting the target really reaches the tier, and only improves the fitness age.
        var withTarget = new java.util.HashMap<>(OWNER);
        withTarget.put("run5k", m.targetResult());
        Assessment after = assess(withTarget);
        var run = after.tests().stream().filter(t -> t.key().equals("run5k")).findFirst().orElseThrow();
        assertThat(run.tier()).isEqualTo(m.targetTier());
        assertThat(m.projectedFitnessAge()).isEqualTo(after.fitnessAge());
        assertThat(m.projectedFitnessAge()).isLessThanOrEqualTo(a.fitnessAge());
    }

    @Test
    void timedTestsScoreLowerTimesHigher() {
        Assessment fast = assess(Map.of("bench", 67.5, "squat", 82.5, "pullups", 8.0, "run5k", 1400.0));
        Assessment slow = assess(Map.of("bench", 67.5, "squat", 82.5, "pullups", 8.0, "run5k", 1900.0));

        int fastScore = fast.tests().stream().filter(t -> t.key().equals("run5k")).findFirst().orElseThrow().score();
        int slowScore = slow.tests().stream().filter(t -> t.key().equals("run5k")).findFirst().orElseThrow().score();
        assertThat(fastScore).isGreaterThan(50);
        assertThat(slowScore).isLessThan(50);
        assertThat(fast.fitnessAge()).isLessThan(slow.fitnessAge());

        // A 5 km target is a time to beat: below the current time, in whole seconds.
        var m = slow.nextMilestone();
        assertThat(m.key()).isEqualTo("run5k");
        assertThat(m.targetResult()).isLessThan(1900.0);
        assertThat(m.targetResult() % 1).isZero();
    }

    @Test
    void liftTargetsRoundUpToHalfAKilo() {
        Assessment a = assess(Map.of("bench", 40.0, "squat", 120.0, "pullups", 15.0, "run5k", 1400.0));
        var m = a.nextMilestone();

        assertThat(m.key()).isEqualTo("bench");
        assertThat(m.targetResult()).isGreaterThan(40.0);
        assertThat(m.targetResult() % 0.5).isZero();
    }

    @Test
    void fewerThanThreeScorableTestsGiveNoNumber() {
        assertThat(FitnessAgeModel.assess(AGE, Sex.MALE, WEIGHT, Map.of("bench", 80.0, "run5k", 1600.0))).isEmpty();
        // Without a body weight the lifts can't be compared, so they don't count.
        assertThat(FitnessAgeModel.assess(AGE, Sex.MALE, null,
                Map.of("bench", 80.0, "squat", 100.0, "run5k", 1600.0))).isEmpty();
    }

    @Test
    void theTrendIsTheChangeSinceTheEarlierAssessment() {
        Assessment now = assess(OWNER);
        var slower = new java.util.HashMap<>(OWNER);
        slower.put("run5k", 2300.0);
        Assessment before = assess(slower);
        LocalDate on = LocalDate.of(2026, 11, 12);

        var trend = FitnessAgeModel.trend(now, before, on);
        assertThat(trend.delta()).isEqualTo(now.fitnessAge() - before.fitnessAge()).isNegative();
        assertThat(trend.sinceDate()).isEqualTo(on);
        assertThat(FitnessAgeModel.trend(now, null, on)).isNull();
    }
}
