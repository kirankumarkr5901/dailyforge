package com.dailyforge.body.api;

import com.dailyforge.body.domain.BmiBand;
import com.dailyforge.body.domain.BodyMetric;
import com.dailyforge.body.domain.BodyMetricService.MovingAveragePoint;
import com.dailyforge.body.domain.BodyMetricService.Summary;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class BodyDtos {

    private BodyDtos() {}

    public record LogWeightRequest(
            @NotNull LocalDate date,
            @NotNull @DecimalMin(value = "1", message = "Weight: enter your weight in kg.") BigDecimal weightKg,
            BigDecimal heightCm,
            @DecimalMin(value = "0", message = "Body fat: between 0 and 100 %.") @DecimalMax(value = "100", message = "Body fat: between 0 and 100 %.") BigDecimal bodyFatPct,
            String note,
            @DecimalMin(value = "15", message = "Neck: between 15 and 80 cm (around, with a tape).") @DecimalMax(value = "80", message = "Neck: between 15 and 80 cm (around, with a tape).") BigDecimal neckCm,
            @DecimalMin(value = "50", message = "Shoulders: between 50 and 250 cm (around, with a tape). Measure around both shoulders at the widest point, not across.") @DecimalMax(value = "250", message = "Shoulders: between 50 and 250 cm (around, with a tape). Measure around both shoulders at the widest point, not across.") BigDecimal shouldersCm,
            @DecimalMin(value = "20", message = "Chest: between 20 and 250 cm (around, with a tape).") @DecimalMax(value = "250", message = "Chest: between 20 and 250 cm (around, with a tape).") BigDecimal chestCm,
            @DecimalMin(value = "20", message = "Waist: between 20 and 250 cm (around, with a tape).") @DecimalMax(value = "250", message = "Waist: between 20 and 250 cm (around, with a tape).") BigDecimal waistCm,
            @DecimalMin(value = "20", message = "Hips: between 20 and 250 cm (around, with a tape).") @DecimalMax(value = "250", message = "Hips: between 20 and 250 cm (around, with a tape).") BigDecimal hipsCm,
            @DecimalMin(value = "10", message = "Left biceps: between 10 and 100 cm (around, with a tape).") @DecimalMax(value = "100", message = "Left biceps: between 10 and 100 cm (around, with a tape).") BigDecimal bicepsLeftCm,
            @DecimalMin(value = "10", message = "Right biceps: between 10 and 100 cm (around, with a tape).") @DecimalMax(value = "100", message = "Right biceps: between 10 and 100 cm (around, with a tape).") BigDecimal bicepsRightCm,
            @DecimalMin(value = "10", message = "Left forearm: between 10 and 80 cm (around, with a tape).") @DecimalMax(value = "80", message = "Left forearm: between 10 and 80 cm (around, with a tape).") BigDecimal forearmLeftCm,
            @DecimalMin(value = "10", message = "Right forearm: between 10 and 80 cm (around, with a tape).") @DecimalMax(value = "80", message = "Right forearm: between 10 and 80 cm (around, with a tape).") BigDecimal forearmRightCm,
            @DecimalMin(value = "10", message = "Left thigh: between 10 and 150 cm (around, with a tape).") @DecimalMax(value = "150", message = "Left thigh: between 10 and 150 cm (around, with a tape).") BigDecimal thighLeftCm,
            @DecimalMin(value = "10", message = "Right thigh: between 10 and 150 cm (around, with a tape).") @DecimalMax(value = "150", message = "Right thigh: between 10 and 150 cm (around, with a tape).") BigDecimal thighRightCm,
            @DecimalMin(value = "10", message = "Left calf: between 10 and 100 cm (around, with a tape).") @DecimalMax(value = "100", message = "Left calf: between 10 and 100 cm (around, with a tape).") BigDecimal calfLeftCm,
            @DecimalMin(value = "10", message = "Right calf: between 10 and 100 cm (around, with a tape).") @DecimalMax(value = "100", message = "Right calf: between 10 and 100 cm (around, with a tape).") BigDecimal calfRightCm) {}

    public record MetricResponse(
            UUID id,
            LocalDate date,
            BigDecimal weightKg,
            BigDecimal heightCm,
            BigDecimal bodyFatPct,
            String note,
            BigDecimal neckCm,
            BigDecimal shouldersCm,
            BigDecimal chestCm,
            BigDecimal waistCm,
            BigDecimal hipsCm,
            BigDecimal bicepsLeftCm,
            BigDecimal bicepsRightCm,
            BigDecimal forearmLeftCm,
            BigDecimal forearmRightCm,
            BigDecimal thighLeftCm,
            BigDecimal thighRightCm,
            BigDecimal calfLeftCm,
            BigDecimal calfRightCm) {
        public static MetricResponse of(BodyMetric metric) {
            var m = metric.getMeasurements();
            return new MetricResponse(
                    metric.getId(),
                    metric.getOccurredOn(),
                    metric.getWeightKg(),
                    metric.getHeightCm(),
                    metric.getBodyFatPct(),
                    metric.getNote(),
                    m.neckCm(),
                    m.shouldersCm(),
                    m.chestCm(),
                    m.waistCm(),
                    m.hipsCm(),
                    m.bicepsLeftCm(),
                    m.bicepsRightCm(),
                    m.forearmLeftCm(),
                    m.forearmRightCm(),
                    m.thighLeftCm(),
                    m.thighRightCm(),
                    m.calfLeftCm(),
                    m.calfRightCm());
        }
    }

    public record MovingAveragePointResponse(LocalDate date, BigDecimal average) {
        public static MovingAveragePointResponse of(MovingAveragePoint point) {
            return new MovingAveragePointResponse(point.date(), point.average());
        }
    }

    public record SummaryResponse(
            List<MetricResponse> entries,
            BigDecimal currentWeightKg,
            BigDecimal bmi,
            BmiBand band,
            BigDecimal deltaSinceLastLog,
            BigDecimal deltaSince30Days,
            List<MovingAveragePointResponse> movingAverage,
            int weeklyStreak,
            /** Latest 7-day average weight. */
            BigDecimal weeklyAverageKg,
            /** How much that average moved over two weeks; null without enough history. */
            BigDecimal weeklyAverageChange14Days,
            /** The average moved less than 0.2 kg in two weeks. */
            boolean stalled) {

        public static SummaryResponse of(Summary summary) {
            return new SummaryResponse(
                    summary.entries().stream().map(MetricResponse::of).toList(),
                    summary.currentWeightKg(),
                    summary.bmi(),
                    summary.band(),
                    summary.deltaSinceLastLog(),
                    summary.deltaSince30Days(),
                    summary.movingAverage().stream().map(MovingAveragePointResponse::of).toList(),
                    summary.weeklyStreak(),
                    summary.trend().weeklyAverageKg(),
                    summary.trend().change14Days(),
                    summary.trend().stalled());
        }
    }
}
