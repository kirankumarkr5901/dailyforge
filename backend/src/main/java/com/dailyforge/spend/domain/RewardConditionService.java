package com.dailyforge.spend.domain;

import com.dailyforge.body.domain.BodyMetricService;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.goal.domain.BenchmarkService;
import com.dailyforge.habit.domain.HabitStreak;
import com.dailyforge.habit.repo.HabitStreakRepository;
import com.dailyforge.run.domain.Run;
import com.dailyforge.run.repo.RunRepository;
import com.dailyforge.workout.domain.WorkoutSet;
import com.dailyforge.workout.repo.WorkoutSetRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Rewards with a condition (points idea 13, owner decision 2026-12-12: any metric). A
 * reward can need a real achievement as well as its points, e.g. new shoes = 1,500 points
 * and 150 km run since the last pair. Counting metrics (km, workouts) count from the day
 * after the reward was last taken; state metrics (a streak, body weight, a one-rep max,
 * a benchmark target) are read as they stand today.
 */
@Service
public class RewardConditionService {

    public enum Metric {
        /** Km run since the reward was last taken. */
        RUN_KM,
        /** Days trained since the reward was last taken. */
        WORKOUTS,
        /** A benchmark test (ref = its key) has reached its target. */
        BENCHMARK,
        /** A habit's (ref = its id) current streak, in days. */
        HABIT_STREAK,
        /** Latest body weight at or below the target, in kg. */
        BODY_WEIGHT,
        /** Best estimated one-rep max of an exercise (ref = its id), in kg. */
        LIFT_1RM
    }

    /** Where a condition stands: the figure now, and whether it is met. */
    public record Progress(BigDecimal current, boolean met) {}

    private final RunRepository runs;
    private final WorkoutSetRepository sets;
    private final HabitStreakRepository streaks;
    private final BodyMetricService body;
    private final BenchmarkService benchmarks;

    public RewardConditionService(
            RunRepository runs,
            WorkoutSetRepository sets,
            HabitStreakRepository streaks,
            BodyMetricService body,
            BenchmarkService benchmarks) {
        this.runs = runs;
        this.sets = sets;
        this.streaks = streaks;
        this.body = body;
        this.benchmarks = benchmarks;
    }

    /** Checks a condition before it is saved on a reward. */
    public void validate(Metric metric, BigDecimal target, String ref) {
        if (metric == null) {
            return;
        }
        if (metric != Metric.BENCHMARK && (target == null || target.signum() <= 0)) {
            throw ApiException.outOfRange("conditionTarget", "The condition needs a number above zero.");
        }
        boolean needsRef = metric == Metric.BENCHMARK || metric == Metric.HABIT_STREAK || metric == Metric.LIFT_1RM;
        if (needsRef && (ref == null || ref.isBlank())) {
            throw ApiException.outOfRange("conditionRef", "Pick what the condition is about.");
        }
        if (metric == Metric.BENCHMARK && BenchmarkService.TESTS.stream().noneMatch(t -> t.key().equals(ref))) {
            throw ApiException.outOfRange("conditionRef", "That benchmark test doesn't exist.");
        }
    }

    /**
     * @param countFrom the first day a counting metric counts (the day after the reward
     *                  was last taken, or the day it was made)
     */
    public Progress progress(UUID userId, Metric metric, BigDecimal target, String ref, LocalDate countFrom, LocalDate today) {
        return switch (metric) {
            case RUN_KM -> {
                int meters = countFrom.isAfter(today) ? 0
                        : runs.findAllByUserIdAndDeletedAtIsNullAndOccurredOnBetweenOrderByOccurredOnDescCreatedAtDesc(userId, countFrom, today)
                                .stream().mapToInt(Run::getDistanceMeters).sum();
                BigDecimal km = BigDecimal.valueOf(meters).divide(BigDecimal.valueOf(1000), 1, RoundingMode.HALF_UP);
                yield new Progress(km, km.compareTo(target) >= 0);
            }
            case WORKOUTS -> {
                int days = countFrom.isAfter(today) ? 0 : sets.findTrainingDays(userId, countFrom, today).size();
                yield new Progress(BigDecimal.valueOf(days), days >= target.intValue());
            }
            case BENCHMARK -> {
                boolean reached = benchmarks.awards(userId).stream()
                        .anyMatch(a -> a.test().key().equals(ref) && a.kind().equals("target"));
                yield new Progress(reached ? BigDecimal.ONE : BigDecimal.ZERO, reached);
            }
            case HABIT_STREAK -> {
                int streak = parse(ref).flatMap(streaks::findById).map(HabitStreak::getCurrentStreak).orElse(0);
                yield new Progress(BigDecimal.valueOf(streak), streak >= target.intValue());
            }
            case BODY_WEIGHT -> {
                BigDecimal kg = body.latestWeightKg(userId, today);
                yield new Progress(kg, kg != null && kg.compareTo(target) <= 0);
            }
            case LIFT_1RM -> {
                double best = parse(ref).map(id -> sets.findAllForUserAndExercise(userId, id).stream()
                                .filter(s -> s.getDeletedAt() == null && s.getTotalWeightKg() != null && s.getReps() > 0)
                                .mapToDouble(RewardConditionService::e1rm)
                                .max().orElse(0))
                        .orElse(0.0);
                BigDecimal kg = BigDecimal.valueOf(best).setScale(1, RoundingMode.HALF_UP);
                yield new Progress(kg, kg.compareTo(target) >= 0);
            }
        };
    }

    /** Epley, the same estimate the one-rep max chart uses. */
    private static double e1rm(WorkoutSet s) {
        double kg = s.getTotalWeightKg().doubleValue();
        return s.getReps() <= 1 ? kg : kg * (1 + s.getReps() / 30.0);
    }

    private static java.util.Optional<UUID> parse(String ref) {
        try {
            return java.util.Optional.of(UUID.fromString(ref));
        } catch (IllegalArgumentException | NullPointerException e) {
            return java.util.Optional.empty();
        }
    }
}
