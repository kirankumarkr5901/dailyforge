package com.dailyforge.nutrition;

import static org.assertj.core.api.Assertions.assertThat;

import com.dailyforge.body.domain.BodyMetric;
import com.dailyforge.body.domain.BodyMetricService;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.nutrition.domain.DietBreakService;
import com.dailyforge.testsupport.TestUsers;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** The diet-break status for someone with a weight logged and no break yet (found by the smoke test, 2026-12-21). */
@SpringBootTest
@ActiveProfiles("test")
class DietBreakStatusTest {

    @Autowired private DietBreakService dietBreaks;
    @Autowired private BodyMetricService body;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;

    @Test
    void aWeightAndNoBreakYetGivesAStatusNotACrash() {
        UUID user = TestUsers.create(users, settings);
        body.upsert(user, LocalDate.now().minusDays(1), new BigDecimal("80"), new BigDecimal("175"), null, null,
                new BodyMetric.Measurements(null, null, null, null, null, null, null, null, null, null, null, null, null));

        var status = dietBreaks.status(user);

        assertThat(status.maintenanceKcal()).isNotNull();
        assertThat(status.active()).isNull();
        assertThat(status.suggest()).isFalse();
    }
}
