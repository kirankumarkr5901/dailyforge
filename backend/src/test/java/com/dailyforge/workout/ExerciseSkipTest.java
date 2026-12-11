package com.dailyforge.workout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.Equipment;
import com.dailyforge.workout.domain.ExerciseKind;
import com.dailyforge.workout.domain.ExerciseService;
import com.dailyforge.workout.domain.SkipReason;
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutBoardService;
import com.dailyforge.workout.domain.WorkoutCompletionService;
import com.dailyforge.workout.domain.WorkoutPlanService;
import com.dailyforge.workout.domain.WorkoutSession;
import com.dailyforge.workout.domain.WorkoutSetService;
import com.dailyforge.workout.repo.WorkoutSessionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Skipping one exercise of a plan day: it counts toward finishing the session, up to half the day. */
@SpringBootTest
@ActiveProfiles("test")
class ExerciseSkipTest {

    @Autowired private WorkoutCompletionService completions;
    @Autowired private WorkoutBoardService board;
    @Autowired private WorkoutSetService setService;
    @Autowired private ExerciseService exercises;
    @Autowired private WorkoutPlanService plans;
    @Autowired private WorkoutSessionRepository sessions;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private UUID user;
    private WorkoutSession session;
    private final List<UUID> ids = new ArrayList<>();

    @BeforeEach
    void setUp() {
        user = TestUsers.create(users, settings);
        var plan = plans.create(user, "Skip plan", 3);
        ids.clear();
        for (int i = 0; i < 4; i++) {
            UUID id = exercises.create(user, "Lift " + i + " " + UUID.randomUUID(), ExerciseKind.STRENGTH, Equipment.BARBELL, List.of("chest"), false)
                    .getId();
            plans.addExercise(plan.getId(), user, id, 1, 3, 8, null);
            ids.add(id);
        }
        session = setService.getOrCreateSession(user, TODAY, plan.getId(), 1);
    }

    private void logAndFinish(UUID exerciseId) {
        setService.logSet(user, TODAY, exerciseId, session.getPlanId(), session.getDayIndex(), new BigDecimal("60"), WeightMode.COMBINED, null, 8);
        completions.markComplete(session.getId(), exerciseId, user);
    }

    private boolean sessionComplete() {
        return sessions.findById(session.getId()).orElseThrow().isCompleted();
    }

    @Test
    void aSkippedExerciseLetsTheSessionComplete() {
        completions.skip(session.getId(), ids.get(0), user, SkipReason.MACHINE_TAKEN);
        logAndFinish(ids.get(1));
        logAndFinish(ids.get(2));
        assertThat(sessionComplete()).isFalse();

        logAndFinish(ids.get(3));

        assertThat(sessionComplete()).isTrue();
        var skipped = board.board(user, session).stream().filter(b -> b.exercise().getId().equals(ids.get(0))).findFirst().orElseThrow();
        assertThat(skipped.skipped()).isTrue();
        assertThat(skipped.skipReason()).isEqualTo(SkipReason.MACHINE_TAKEN);
        assertThat(skipped.completedAt()).isNotNull();
    }

    @Test
    void atMostHalfTheDayCanBeSkipped() {
        completions.skip(session.getId(), ids.get(0), user, null);
        completions.skip(session.getId(), ids.get(1), user, null);
        assertThatThrownBy(() -> completions.skip(session.getId(), ids.get(2), user, null)).isInstanceOf(ApiException.class);
    }

    @Test
    void anExerciseWithSetsCannotBeSkipped() {
        setService.logSet(user, TODAY, ids.get(0), session.getPlanId(), session.getDayIndex(), new BigDecimal("60"), WeightMode.COMBINED, null, 8);
        assertThatThrownBy(() -> completions.skip(session.getId(), ids.get(0), user, null)).isInstanceOf(ApiException.class);
    }

    @Test
    void undoingASkipFreesTheSlotAndASecondTapIsHarmless() {
        completions.skip(session.getId(), ids.get(0), user, null);
        completions.skip(session.getId(), ids.get(0), user, null); // second tap
        completions.clearComplete(session.getId(), ids.get(0), user);

        completions.skip(session.getId(), ids.get(1), user, null);
        completions.skip(session.getId(), ids.get(2), user, null);
        var row = board.board(user, session).stream().filter(b -> b.exercise().getId().equals(ids.get(0))).findFirst().orElseThrow();
        assertThat(row.skipped()).isFalse();
        assertThat(row.completedAt()).isNull();
    }

    @Test
    void doingASkippedExerciseAfterAllTurnsItIntoAnOrdinaryFinish() {
        completions.skip(session.getId(), ids.get(0), user, SkipReason.NO_TIME);
        completions.markComplete(session.getId(), ids.get(0), user);

        var row = board.board(user, session).stream().filter(b -> b.exercise().getId().equals(ids.get(0))).findFirst().orElseThrow();
        assertThat(row.skipped()).isFalse();
        assertThat(row.skipReason()).isNull();
        assertThat(row.completedAt()).isNotNull();
    }
}
