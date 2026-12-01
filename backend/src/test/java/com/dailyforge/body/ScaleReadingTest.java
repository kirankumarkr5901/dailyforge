package com.dailyforge.body;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.body.domain.ScaleReadingService;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Smart-scale readings: one a day, newest first, sane figures only. */
@SpringBootTest
@ActiveProfiles("test")
class ScaleReadingTest {

    @Autowired private ScaleReadingService readings;
    @Autowired private com.dailyforge.body.domain.BodyForecastService forecasts;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private static ScaleReadingService.Reading reading(LocalDate date, String fat, Integer bmr) {
        return new ScaleReadingService.Reading(date, new BigDecimal("74.55"), new BigDecimal(fat), new BigDecimal("39.21"),
                new BigDecimal("52.6"), new BigDecimal("57.0"), new BigDecimal("2.9"), bmr, new BigDecimal("16.7"), 8,
                new BigDecimal("19.6"), 27);
    }

    @Test
    void aDayHoldsOneReadingAndTheLatestBmrIsKept() {
        UUID user = TestUsers.create(users, settings);
        readings.save(user, reading(TODAY.minusDays(7), "22.4", 1580));
        readings.save(user, reading(TODAY.minusDays(1), "21.9", 1596));
        readings.save(user, reading(TODAY.minusDays(1), "21.8", null));

        var list = readings.list(user, 10);
        assertThat(list).hasSize(2);
        assertThat(list.get(0).date()).isEqualTo(TODAY.minusDays(1));
        assertThat(list.get(0).bodyFatPct()).isEqualByComparingTo("21.8");
        assertThat(list.get(0).visceralFat()).isEqualTo(8);
        // The day's reading was replaced without a BMR, so the latest BMR is the week before's.
        assertThat(readings.latestBmr(user)).isEqualTo(1580);
    }

    @Test
    void impossibleOrEmptyOrFutureReadingsAreRefused() {
        UUID user = TestUsers.create(users, settings);
        assertThatThrownBy(() -> readings.save(user, reading(TODAY, "95", 1596)))
                .isInstanceOf(ApiException.class).hasMessageContaining("body fat");
        assertThatThrownBy(() -> readings.save(user, new ScaleReadingService.Reading(
                        TODAY, null, null, null, null, null, null, null, null, null, null, null)))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> readings.save(user, reading(TODAY.plusDays(2), "21.9", 1596)))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void theForecastUsesTheReadingsAndOwnTargetsReplaceSuggestions() {
        UUID user = TestUsers.create(users, settings);
        readings.save(user, reading(TODAY.minusWeeks(3), "22.8", 1580));
        readings.save(user, reading(TODAY.minusWeeks(2), "22.5", 1585));
        readings.save(user, reading(TODAY.minusWeeks(1), "22.2", 1590));
        readings.save(user, reading(TODAY, "21.9", 1596));

        var fat = forecasts.forecast(user).get(0);
        assertThat(fat.metric()).isEqualTo(com.dailyforge.body.domain.BodyForecastService.Metric.BODY_FAT);
        assertThat(fat.status()).isEqualTo(com.dailyforge.body.domain.BodyForecastService.Status.ON_TRACK);
        assertThat(fat.target()).isEqualTo(20.0); // no sex set: the middle suggestion
        assertThat(fat.ownTarget()).isFalse();

        forecasts.saveTargets(user, new com.dailyforge.body.domain.BodyForecastService.Targets(
                new BigDecimal("18"), null, null, null));
        fat = forecasts.forecast(user).get(0);
        assertThat(fat.target()).isEqualTo(18.0);
        assertThat(fat.ownTarget()).isTrue();
        assertThatThrownBy(() -> forecasts.saveTargets(user, new com.dailyforge.body.domain.BodyForecastService.Targets(
                new BigDecimal("80"), null, null, null))).isInstanceOf(ApiException.class);
    }
}
