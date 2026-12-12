package com.dailyforge.workout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.adventure.domain.AdventureMetrics;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.reward.RewardClockTestConfig;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.CardioDetails;
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutSetService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Treadmill details on a timed set, and the metres they climb (owner request 2026-12-12). */
@SpringBootTest
@Import(RewardClockTestConfig.class)
@ActiveProfiles("test")
class TreadmillSetTest {

    private static final UUID TREADMILL = UUID.fromString("0c2f5b20-0000-4000-8000-000000000010");
    private static final UUID BENCH = UUID.fromString("0c2f5b20-0000-4000-8000-000000000001");
    private static final LocalDate DAY = LocalDate.of(2026, 3, 13);

    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private RewardClockTestConfig.MutableClock clock;
    @Autowired private WorkoutSetService sets;
    @Autowired private AdventureMetrics metrics;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void aTreadmillSetKeepsInclineSpeedAndDistanceAndClimbsFromThem() {
        clock.set(DAY.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
        jdbc.update("UPDATE exercise SET measure = 'TIME' WHERE id = ?", TREADMILL);
        UUID user = TestUsers.create(users, settings);

        // 25 minutes, past the old one-hour seconds ceiling being the only option.
        var write = sets.logSet(user, DAY, TREADMILL, null, null, null, WeightMode.COMBINED, null, 1500, null,
                new CardioDetails(new BigDecimal("12.0"), new BigDecimal("5.5"), new BigDecimal("2.30")));
        assertThat(write.set().getInclinePct()).isEqualByComparingTo("12.0");
        assertThat(write.set().getSpeedKmh()).isEqualByComparingTo("5.5");
        assertThat(write.set().getDistanceKm()).isEqualByComparingTo("2.30");
        // 2.3 km at 12% climbs 276 m.
        assertThat(metrics.climbMetres(user, DAY, DAY)).isEqualTo(276);

        // Not a treadmill exercise: the details are dropped.
        var bench = sets.logSet(user, DAY, BENCH, null, null, BigDecimal.valueOf(60), WeightMode.COMBINED, null, 5, null,
                new CardioDetails(new BigDecimal("5"), null, null));
        assertThat(bench.set().getInclinePct()).isNull();

        assertThatThrownBy(() -> sets.logSet(user, DAY, TREADMILL, null, null, null, WeightMode.COMBINED, null, 600, null,
                new CardioDetails(new BigDecimal("55"), null, null))).isInstanceOf(ApiException.class);
    }
}
