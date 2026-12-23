package com.dailyforge.play.domain;

import com.dailyforge.body.domain.BodyInsightService;
import com.dailyforge.body.domain.BodyMetricService;
import com.dailyforge.goal.domain.BenchmarkService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.identity.domain.UserSettings;
import com.dailyforge.play.domain.FitnessAgeModel.Assessment;
import com.dailyforge.play.domain.FitnessAgeModel.Milestone;
import com.dailyforge.play.domain.FitnessAgeModel.TestScore;
import com.dailyforge.play.domain.FitnessAgeModel.Trend;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fitness age (fun idea F3, reworked 2026-12-12): gathers the benchmark results, body weight,
 * age and sex, and hands them to {@link FitnessAgeModel}, which does all the arithmetic.
 *
 * The trend compares with the earlier assessment: the results as they stood on the last
 * benchmark day at least {@link #ASSESSMENT_GAP_DAYS} days before the newest result, so the
 * days of one round of testing (bench Monday, 5 km Thursday) count as one assessment.
 */
@Service
public class FitnessAgeService {

    static final int ASSESSMENT_GAP_DAYS = 14;

    /**
     * {@code missing}: what's needed before there's a number (BIRTH_DATE, SEX or TESTS), null
     * when there is one. {@code testsDone}: tests that can be scored; {@code untested}: the
     * names of fitness-age tests with no result yet.
     */
    public record FitnessAge(Integer actualAge, Integer fitnessAge, Integer overallScore, List<TestScore> tests,
                             Milestone nextMilestone, boolean maintain, Trend trend, String missing,
                             int testsDone, List<String> untested) {}

    private final BenchmarkService benchmarks;
    private final BodyInsightService insights;
    private final BodyMetricService body;
    private final IdentityService identity;

    public FitnessAgeService(BenchmarkService benchmarks, BodyInsightService insights, BodyMetricService body,
                             IdentityService identity) {
        this.benchmarks = benchmarks;
        this.insights = insights;
        this.body = body;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public FitnessAge get(UUID userId) {
        return asOf(userId, identity.today(userId));
    }

    /** Fitness age as it stood on {@code today}: results, weight and age from after that day don't count. */
    @Transactional(readOnly = true)
    public FitnessAge asOf(UUID userId, LocalDate today) {
        UserSettings settings = identity.requireSettings(userId);
        LocalDate birth = settings.getBirthDate();
        BodyInsightService.Sex sex = insights.profile(userId).sex();
        Map<BenchmarkService.Test, List<BenchmarkService.Result>> history = scoredHistory(userId, today);

        Integer age = birth == null ? null : Period.between(birth, today).getYears();
        List<String> untested = history.entrySet().stream()
                .filter(e -> e.getValue().isEmpty())
                .map(e -> FitnessAgeModel.reference(e.getKey().key()).title())
                .toList();
        if (age == null || sex == null) {
            return empty(age, age == null ? "BIRTH_DATE" : "SEX", 0, untested);
        }

        Double weight = toDouble(body.latestWeightKg(userId, today));
        Map<String, Double> results = resultsAsOf(history, today, weight);
        int scorable = (int) results.keySet().stream()
                .filter(k -> !FitnessAgeModel.reference(k).perBodyWeight() || weight != null)
                .count();
        Optional<Assessment> current = FitnessAgeModel.assess(age, sex, weight, results);
        if (current.isEmpty()) {
            return empty(age, "TESTS", scorable, untested);
        }

        Assessment a = current.get();
        Trend trend = earlierOn(history)
                .map(on -> FitnessAgeModel.trend(a, earlier(userId, birth, sex, history, on), on))
                .orElse(null);
        return new FitnessAge(a.actualAge(), a.fitnessAge(), a.overallScore(), a.tests(), a.nextMilestone(),
                a.maintain(), trend, null, scorable, untested);
    }

    /** The benchmark history up to {@code day} of the tests fitness age uses, newest result first. */
    private Map<BenchmarkService.Test, List<BenchmarkService.Result>> scoredHistory(UUID userId, LocalDate day) {
        Map<BenchmarkService.Test, List<BenchmarkService.Result>> out = new java.util.LinkedHashMap<>();
        benchmarks.history(userId).forEach((test, results) -> {
            if (FitnessAgeModel.REFERENCES.stream().anyMatch(r -> r.key().equals(test.key()))) {
                out.put(test, results.stream().filter(r -> !r.on().isAfter(day)).toList());
            }
        });
        return out;
    }

    /** Each test's result as Goals shows it on {@code day}, using only results up to that day. */
    private static Map<String, Double> resultsAsOf(Map<BenchmarkService.Test, List<BenchmarkService.Result>> history,
                                                   LocalDate day, Double weight) {
        Map<String, Double> out = new HashMap<>();
        BigDecimal w = weight == null ? null : BigDecimal.valueOf(weight);
        history.forEach((test, results) -> {
            List<BenchmarkService.Result> upTo = results.stream().filter(r -> !r.on().isAfter(day)).toList();
            BenchmarkService.Result best = BenchmarkService.view(test, upTo, day, w).best();
            if (best != null) out.put(test.key(), best.value());
        });
        return out;
    }

    /** The day of the earlier assessment, if there was one. */
    static Optional<LocalDate> earlierOn(Map<BenchmarkService.Test, List<BenchmarkService.Result>> history) {
        List<LocalDate> days = new ArrayList<>(history.values().stream()
                .flatMap(List::stream).map(BenchmarkService.Result::on).distinct().toList());
        if (days.isEmpty()) return Optional.empty();
        days.sort(java.util.Comparator.reverseOrder());
        LocalDate cutoff = days.get(0).minusDays(ASSESSMENT_GAP_DAYS);
        return days.stream().filter(d -> !d.isAfter(cutoff)).findFirst();
    }

    private Assessment earlier(UUID userId, LocalDate birth, BodyInsightService.Sex sex,
                               Map<BenchmarkService.Test, List<BenchmarkService.Result>> history, LocalDate on) {
        int ageThen = Period.between(birth, on).getYears();
        Double weightThen = toDouble(body.latestWeightKg(userId, on));
        return FitnessAgeModel.assess(ageThen, sex, weightThen, resultsAsOf(history, on, weightThen)).orElse(null);
    }

    private static FitnessAge empty(Integer age, String missing, int testsDone, List<String> untested) {
        return new FitnessAge(age, null, null, List.of(), null, false, null, missing, testsDone, untested);
    }

    private static Double toDouble(BigDecimal value) {
        return value == null || value.signum() <= 0 ? null : value.doubleValue();
    }
}
