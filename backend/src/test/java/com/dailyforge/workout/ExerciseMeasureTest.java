package com.dailyforge.workout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.Equipment;
import com.dailyforge.workout.domain.ExerciseKind;
import com.dailyforge.workout.domain.ExerciseMeasure;
import com.dailyforge.workout.domain.ExerciseService;
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutSetService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Timed and distance exercises: their own limits; a record is more added weight, then longer. */
@SpringBootTest
@Import(WorkoutClockTestConfig.class)
@ActiveProfiles("test")
class ExerciseMeasureTest {

    @Autowired private ExerciseService exercises;
    @Autowired private WorkoutSetService sets;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private WorkoutClockTestConfig.MutableClock clock;

    @Test
    void aTimedHoldLogsSecondsAndItsRecordIsAddedWeightThenTime() {
        clock.set(java.time.Instant.now());
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        UUID user = TestUsers.create(users, settings);
        var plank = exercises.create(user, "Weighted plank", ExerciseKind.STRENGTH, Equipment.BODYWEIGHT,
                List.of("abs"), List.of("obliques"), false, ExerciseMeasure.TIME);
        assertThat(plank.getMeasure()).isEqualTo(ExerciseMeasure.TIME);

        // Two minutes is fine for a hold (well past any rep limit).
        sets.logSet(user, today, plank.getId(), null, null, BigDecimal.ZERO, WeightMode.COMBINED, new BigDecimal("10"), 120);
        sets.logSet(user, today, plank.getId(), null, null, BigDecimal.ZERO, WeightMode.COMBINED, new BigDecimal("15"), 60);
        // Only added weight counts for bodyweight: +15 kg for 60 s beats +10 kg for 120 s.
        var pr = sets.lifetimePr(user, plank.getId());
        assertThat(pr.totalWeightKg()).isEqualByComparingTo("15");
        assertThat(pr.reps()).isEqualTo(60);

        assertThatThrownBy(() -> sets.logSet(user, today, plank.getId(), null, null, BigDecimal.ZERO, WeightMode.COMBINED,
                null, 15000)).isInstanceOf(ApiException.class).hasMessageContaining("seconds");
    }
}
