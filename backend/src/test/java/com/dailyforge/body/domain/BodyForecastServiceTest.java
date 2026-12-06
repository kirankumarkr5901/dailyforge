package com.dailyforge.body.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.body.domain.BodyForecastService.Metric;
import com.dailyforge.body.domain.BodyForecastService.Point;
import com.dailyforge.body.domain.BodyForecastService.Status;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The straight-line trend and when a target is reached. No database. */
class BodyForecastServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    private static List<Point> weekly(double... values) {
        LocalDate start = TODAY.minusWeeks(values.length - 1);
        return java.util.stream.IntStream.range(0, values.length)
                .mapToObj(i -> new Point(start.plusWeeks(i), values[i]))
                .toList();
    }

    @Test
    void bodyFatFallingTowardItsTargetGetsADate() {
        // 0.3 % a week down from 21.9: 15 % is 23 weeks away.
        var f = BodyForecastService.build(Metric.BODY_FAT, "Body fat", "%", weekly(22.8, 22.5, 22.2, 21.9), TODAY,
                null, 15.0, true);
        assertThat(f.status()).isEqualTo(Status.ON_TRACK);
        assertThat(f.perWeek()).isEqualTo(-0.3);
        assertThat(f.ownTarget()).isFalse();
        assertThat(f.reachBy()).isEqualTo(TODAY.plusDays(161));
        assertThat(f.in4Weeks()).isEqualTo(20.7);
    }

    @Test
    void movingTheWrongWayHasNoDateAndAnOwnTargetWins() {
        var f = BodyForecastService.build(Metric.BODY_FAT, "Body fat", "%", weekly(21.0, 21.3, 21.6), TODAY,
                new BigDecimal("18"), 15.0, true);
        assertThat(f.status()).isEqualTo(Status.AWAY);
        assertThat(f.target()).isEqualTo(18.0);
        assertThat(f.ownTarget()).isTrue();
        assertThat(f.reachBy()).isNull();
    }

    @Test
    void reachedFlatAndTooLittleData() {
        assertThat(BodyForecastService.build(Metric.VISCERAL_FAT, "Visceral fat", "", weekly(9, 8, 8), TODAY, null, 9.0, true)
                .status()).isEqualTo(Status.REACHED);
        assertThat(BodyForecastService.build(Metric.WEIGHT, "Weight", "kg", weekly(74.5, 74.5, 74.5), TODAY, null, 64.4, null)
                .status()).isEqualTo(Status.FLAT);
        var few = BodyForecastService.build(Metric.BODY_FAT, "Body fat", "%", weekly(22, 21.9), TODAY, null, 15.0, true);
        assertThat(few.status()).isEqualTo(Status.NOT_ENOUGH_DATA);
        assertThat(few.current()).isEqualTo(21.9);
        // Three readings, but all within a week: still not enough.
        var close = List.of(new Point(TODAY.minusDays(4), 22.0), new Point(TODAY.minusDays(2), 21.9), new Point(TODAY, 21.8));
        assertThat(BodyForecastService.build(Metric.BODY_FAT, "Body fat", "%", close, TODAY, null, 15.0, true).status())
                .isEqualTo(Status.NOT_ENOUGH_DATA);
    }

    @Test
    void suggestedTargets() {
        assertThat(BodyForecastService.suggestedBodyFat(BodyInsightService.Sex.MALE)).isEqualTo(15.0);
        assertThat(BodyForecastService.suggestedBodyFat(BodyInsightService.Sex.FEMALE)).isEqualTo(24.0);
        assertThat(BodyForecastService.suggestedWeight(new BigDecimal("171"))).isEqualTo(64.33);
        assertThat(BodyForecastService.suggestedWeight(null)).isNull();
        // Anchored to the first reading, so it stays put while the readings move.
        assertThat(BodyForecastService.suggestedMuscle(BodyInsightService.Goal.BUILD_MUSCLE, weekly(39.2, 39.6, 40.0)))
                .isEqualTo(41.2);
        assertThat(BodyForecastService.suggestedMuscle(BodyInsightService.Goal.LOSE_FAT, weekly(39.2, 39.0))).isEqualTo(39.2);
        assertThat(BodyForecastService.suggestedMuscle(null, List.of())).isNull();
    }

    @Test
    void readingsTooOldAreNotProjected() {
        List<Point> old = List.of(new Point(TODAY.minusWeeks(9), 23.0), new Point(TODAY.minusWeeks(7), 22.4),
                new Point(TODAY.minusWeeks(6), 22.1));
        var f = BodyForecastService.build(Metric.BODY_FAT, "Body fat", "%", old, TODAY, null, 15.0, true);
        assertThat(f.status()).isEqualTo(Status.STALE);
        assertThat(f.reachBy()).isNull();
        assertThat(f.in4Weeks()).isNull();
    }
}
