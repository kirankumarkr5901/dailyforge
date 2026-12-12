package com.dailyforge.play.domain;

import com.dailyforge.body.domain.BodyInsightService.Sex;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The fitness age calculation (owner rework 2026-12-12), pure so it can be tested without
 * the database. Each test scores 0–100, the percentile of the result against typical
 * results for the user's age and sex; the weighted average of those scores moves the
 * fitness age up to 15 years either side of the real age. Scores are never rounded up:
 * a test reads Elite only at the 90th percentile or better.
 */
public final class FitnessAgeModel {

    private FitnessAgeModel() {}

    /** The fewest scored tests that give a fitness age. */
    public static final int MIN_TESTS = 3;

    /** Years of fitness age per score point away from 50. */
    static final double YEARS_PER_POINT = 0.4;

    /** The furthest the fitness age moves from the real age, either way. */
    static final int MAX_SHIFT = 15;

    /** Strength and endurance norms here start dropping at this age; younger uses this age's. */
    static final int PEAK_AGE = 25;

    public enum Tier {
        STARTING(0, "Starting"),
        BUILDING(20, "Building"),
        FIT(40, "Fit"),
        STRONG(60, "Strong"),
        ADVANCED(75, "Advanced"),
        ELITE(90, "Elite");

        public final int minScore;
        public final String label;

        Tier(int minScore, String label) {
            this.minScore = minScore;
            this.label = label;
        }

        public static Tier of(int score) {
            Tier tier = STARTING;
            for (Tier t : values()) {
                if (score >= t.minScore) tier = t;
            }
            return tier;
        }

        /** The tier above, or null for Elite. */
        public Tier next() {
            return this == ELITE ? null : values()[ordinal() + 1];
        }
    }

    /**
     * Typical results, the one place they live. {@code at25*}: the typical result (the 50th
     * percentile) at 25; {@code perDecade*}: how it changes each decade after; {@code spread}:
     * one standard deviation, as a share of the typical result at that age; {@code weight}:
     * the test's share of the overall score. Lifts are compared per kg of body weight.
     */
    public record Reference(String key, String title, String unit,
                            double at25Male, double perDecadeMale, double at25Female, double perDecadeFemale,
                            boolean perBodyWeight, boolean lowerIsBetter, double spread, double weight) {

        double typical(Sex sex, int age) {
            boolean male = sex == Sex.MALE;
            double at25 = male ? at25Male : at25Female;
            double perDecade = male ? perDecadeMale : perDecadeFemale;
            return at25 + perDecade * (Math.max(age, PEAK_AGE) - PEAK_AGE) / 10.0;
        }
    }

    public static final List<Reference> REFERENCES = List.of(
            // 5 km in seconds: lower is better, and it gets slower with age.
            new Reference("run5k", "5 km", "time", 1650, 60, 1950, 70, false, true, 0.18, 0.27),
            new Reference("squat", "Back squat", "kg", 1.10, -0.08, 0.80, -0.06, true, false, 0.25, 0.225),
            new Reference("pullups", "Pull-ups", "reps", 8, -1.2, 2, -0.4, false, false, 0.50, 0.225),
            new Reference("bench", "Bench press", "kg", 0.90, -0.06, 0.50, -0.04, true, false, 0.25, 0.18),
            new Reference("hang", "Dead hang", "s", 60, -6, 40, -5, false, false, 0.40, 0.10));

    public record TestScore(String key, String name, String unit, double result, int score, Tier tier) {}

    public record Milestone(String key, String test, String unit, double targetResult, Tier targetTier,
                            int projectedFitnessAge) {}

    public record Trend(int delta, LocalDate sinceDate) {}

    /**
     * {@code tests}: highest score first. {@code nextMilestone}: null when there's nothing to
     * unlock; then {@code maintain} says whether that's because every test is Elite.
     */
    public record Assessment(int fitnessAge, int actualAge, int overallScore, List<TestScore> tests,
                             Milestone nextMilestone, boolean maintain) {}

    /**
     * The assessment from raw results by test key (kg for a set of 5, reps, seconds), or empty
     * with fewer than {@link #MIN_TESTS} scorable tests. A lift without a body weight can't be
     * scored and is left out.
     */
    public static Optional<Assessment> assess(int age, Sex sex, Double bodyWeightKg, Map<String, Double> results) {
        List<TestScore> tests = new ArrayList<>();
        for (Reference ref : REFERENCES) {
            Double raw = results.get(ref.key());
            if (raw == null || (ref.perBodyWeight() && (bodyWeightKg == null || bodyWeightKg <= 0))) continue;
            int score = score(ref, sex, age, bodyWeightKg, raw);
            tests.add(new TestScore(ref.key(), ref.title(), ref.unit(), raw, score, Tier.of(score)));
        }
        if (tests.size() < MIN_TESTS) return Optional.empty();

        double overall = overall(tests);
        TestScore weakest = tests.stream()
                .min(Comparator.comparingInt(TestScore::score)
                        .thenComparing(t -> -reference(t.key()).weight()))
                .orElseThrow();
        Milestone milestone = null;
        boolean maintain = weakest.tier() == Tier.ELITE;
        if (!maintain) {
            milestone = milestone(age, sex, bodyWeightKg, tests, weakest);
        }

        List<TestScore> sorted = new ArrayList<>(tests);
        sorted.sort(Comparator.comparingInt(TestScore::score).reversed());
        return Optional.of(new Assessment(fitnessAge(age, overall), age, (int) Math.floor(overall), sorted,
                milestone, maintain));
    }

    /** The change from an earlier assessment, or null without one. */
    public static Trend trend(Assessment current, Assessment earlier, LocalDate earlierOn) {
        if (current == null || earlier == null || earlierOn == null) return null;
        return new Trend(current.fitnessAge() - earlier.fitnessAge(), earlierOn);
    }

    /** The result's percentile among people of this age and sex, 0–100, rounded down. */
    static int score(Reference ref, Sex sex, int age, Double bodyWeightKg, double raw) {
        double value = ref.perBodyWeight() ? raw / bodyWeightKg : raw;
        double typical = ref.typical(sex, age);
        double z = (value - typical) / (ref.spread() * typical);
        if (ref.lowerIsBetter()) z = -z;
        // The tiny epsilon keeps an exactly typical result at 50 despite the approximation.
        return (int) Math.max(0, Math.min(100, Math.floor(normalCdf(z) * 100 + 1e-9)));
    }

    /** Real age, moved by how far the weighted score sits from 50, within {@link #MAX_SHIFT} years. */
    static int fitnessAge(int age, double overallScore) {
        long raw = Math.round(age - (overallScore - 50) * YEARS_PER_POINT);
        return (int) Math.max(age - MAX_SHIFT, Math.min(age + MAX_SHIFT, raw));
    }

    /** The weighted average score; the weights of the tests done are scaled to add to 1. */
    static double overall(List<TestScore> tests) {
        double sum = 0;
        double weights = 0;
        for (TestScore t : tests) {
            double w = reference(t.key()).weight();
            sum += w * t.score();
            weights += w;
        }
        return sum / weights;
    }

    /**
     * What the weakest test needs to reach its next tier, rounded so that hitting it really
     * does reach the tier (lifts up to 0.5 kg, reps and holds up a whole one, 5 km times down
     * a whole second), and the fitness age with that result and every other test unchanged.
     */
    static Milestone milestone(int age, Sex sex, Double bodyWeightKg, List<TestScore> tests, TestScore weakest) {
        Reference ref = reference(weakest.key());
        Tier target = weakest.tier().next();
        double z = inverseNormalCdf(target.minScore / 100.0);
        double typical = ref.typical(sex, age);
        double value = typical + (ref.lowerIsBetter() ? -z : z) * ref.spread() * typical;
        double raw = ref.perBodyWeight() ? value * bodyWeightKg : value;
        double step = ref.perBodyWeight() ? 0.5 : 1;
        raw = ref.lowerIsBetter() ? Math.floor(raw / step) * step : Math.ceil(raw / step) * step;
        // Floating-point edges: step on until the rounded result really scores the tier.
        while (score(ref, sex, age, bodyWeightKg, raw) < target.minScore) {
            raw += ref.lowerIsBetter() ? -step : step;
        }

        int newScore = score(ref, sex, age, bodyWeightKg, raw);
        List<TestScore> projected = new ArrayList<>();
        for (TestScore t : tests) {
            projected.add(t.key().equals(ref.key())
                    ? new TestScore(t.key(), t.name(), t.unit(), raw, newScore, Tier.of(newScore))
                    : t);
        }
        return new Milestone(ref.key(), ref.title(), ref.unit(), raw, target, fitnessAge(age, overall(projected)));
    }

    static Reference reference(String key) {
        return REFERENCES.stream().filter(r -> r.key().equals(key)).findFirst().orElseThrow();
    }

    /** Standard normal CDF (Abramowitz and Stegun 7.1.26, error under 1.5e-7). */
    static double normalCdf(double z) {
        double x = Math.abs(z) / Math.sqrt(2);
        double t = 1 / (1 + 0.3275911 * x);
        double erf = 1 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t
                + 0.254829592) * t * Math.exp(-x * x);
        return z >= 0 ? 0.5 * (1 + erf) : 0.5 * (1 - erf);
    }

    /** The z with {@code normalCdf(z) == p}, by bisection; p in (0, 1). */
    static double inverseNormalCdf(double p) {
        double lo = -8;
        double hi = 8;
        for (int i = 0; i < 100; i++) {
            double mid = (lo + hi) / 2;
            if (normalCdf(mid) < p) lo = mid;
            else hi = mid;
        }
        return hi;
    }
}
