package com.dailyforge.play.domain;

import com.dailyforge.body.domain.BodyInsightService;
import com.dailyforge.body.domain.BodyMetricService;
import com.dailyforge.common.time.DayService;
import com.dailyforge.goal.domain.BenchmarkService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.identity.domain.UserSettings;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fitness age (fun idea F3, owner decision 2026-12-12): each benchmark result is matched to
 * the age at which it would be typical, and the fitness age is the average of those ages.
 * Needs a birth date, a sex (the norms differ) and at least three tests done.
 *
 * The norms are rough rules of thumb for a reasonably active adult: a typical value at 25,
 * and how much it typically drops each decade after. Good enough for a fun number, not a
 * medical one.
 */
@Service
public class FitnessAgeService {

    public static final int MIN_TESTS = 3;

    /** A typical result at 25 and the change per decade (negative: it drops with age). */
    record Norm(String key, double at25Male, double perDecadeMale, double at25Female, double perDecadeFemale,
                boolean perBodyWeight) {}

    static final List<Norm> NORMS = List.of(
            new Norm("bench", 0.90, -0.06, 0.50, -0.04, true),
            new Norm("squat", 1.10, -0.08, 0.80, -0.06, true),
            new Norm("pullups", 8, -1.2, 2, -0.4, false),
            new Norm("hang", 60, -6, 40, -5, false),
            // 5 km in seconds: slower with age, so the change is positive.
            new Norm("run5k", 1650, 60, 1950, 70, false));

    public record Part(String key, String title, int matchedAge) {}

    /**
     * {@code missing}: what's needed before there's a number (BIRTH_DATE, SEX or TESTS);
     * null when there is one.
     */
    public record FitnessAge(Integer age, Integer fitnessAge, List<Part> parts, String missing, int testsDone) {}

    private final BenchmarkService benchmarks;
    private final BodyInsightService insights;
    private final BodyMetricService body;
    private final IdentityService identity;
    private final DayService dayService;

    public FitnessAgeService(BenchmarkService benchmarks, BodyInsightService insights, BodyMetricService body,
                             IdentityService identity, DayService dayService) {
        this.benchmarks = benchmarks;
        this.insights = insights;
        this.body = body;
        this.identity = identity;
        this.dayService = dayService;
    }

    @Transactional(readOnly = true)
    public FitnessAge get(UUID userId) {
        UserSettings settings = identity.requireSettings(userId);
        LocalDate today = dayService.today(dayService.zoneOf(settings.getTimeZone()));
        Integer age = settings.getBirthDate() == null ? null : Period.between(settings.getBirthDate(), today).getYears();
        BodyInsightService.Sex sex = insights.profile(userId).sex();
        BigDecimal weight = body.latestWeightKg(userId, today);

        List<BenchmarkService.View> views = benchmarks.all(userId, today);
        List<Part> parts = new ArrayList<>();
        for (BenchmarkService.View v : views) {
            if (v.best() == null || sex == null) continue;
            NORMS.stream().filter(n -> n.key().equals(v.test().key())).findFirst().ifPresent(n -> {
                Double value = n.perBodyWeight()
                        ? (weight == null || weight.signum() <= 0 ? null : v.best().value() / weight.doubleValue())
                        : v.best().value();
                if (value != null) {
                    parts.add(new Part(n.key(), v.test().title(), matchedAge(n, sex, value)));
                }
            });
        }
        int done = (int) views.stream().filter(v -> v.best() != null).count();
        String missing = age == null ? "BIRTH_DATE" : sex == null ? "SEX" : parts.size() < MIN_TESTS ? "TESTS" : null;
        Integer fitnessAge = missing == null
                ? (int) Math.round(parts.stream().mapToInt(Part::matchedAge).average().orElse(age))
                : null;
        return new FitnessAge(age, fitnessAge, parts, missing, done);
    }

    /** The age at which this result is typical, between 18 and 80. */
    static int matchedAge(Norm n, BodyInsightService.Sex sex, double value) {
        boolean male = sex == BodyInsightService.Sex.MALE;
        double at25 = male ? n.at25Male() : n.at25Female();
        double perDecade = male ? n.perDecadeMale() : n.perDecadeFemale();
        double age = 25 + (value - at25) / perDecade * 10;
        return (int) Math.round(Math.max(18, Math.min(80, age)));
    }
}
