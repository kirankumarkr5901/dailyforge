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
import com.dailyforge.workout.domain.PlanExercise;
import com.dailyforge.workout.domain.SessionPlanService;
import com.dailyforge.workout.domain.SessionSummaryService;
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

/** Swapping an exercise for one session, supersets, and the finished session's summary. */
@SpringBootTest
@ActiveProfiles("test")
class WorkoutRoundTest {

    @Autowired private WorkoutCompletionService completions;
    @Autowired private WorkoutBoardService board;
    @Autowired private WorkoutSetService setService;
    @Autowired private ExerciseService exercises;
    @Autowired private WorkoutPlanService plans;
    @Autowired private SessionPlanService sessionPlan;
    @Autowired private SessionSummaryService summaries;
    @Autowired private WorkoutSessionRepository sessions;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private UUID user;
    private UUID planId;
    private WorkoutSession session;
    private final List<UUID> ids = new ArrayList<>();
    private final List<PlanExercise> rows = new ArrayList<>();
    private UUID substitute;

    private UUID exercise(String name) {
        return exercises.create(user, name + " " + UUID.randomUUID(), ExerciseKind.STRENGTH, Equipment.DUMBBELL, List.of("chest"), false).getId();
    }

    @BeforeEach
    void setUp() {
        user = TestUsers.create(users, settings);
        planId = plans.create(user, "Round plan", 3).getId();
        ids.clear();
        rows.clear();
        for (int i = 0; i < 3; i++) {
            UUID id = exercise("Lift " + i);
            rows.add(plans.addExercise(planId, user, id, 1, 2, 8, null));
            ids.add(id);
        }
        substitute = exercise("Dumbbell press");
        session = setService.getOrCreateSession(user, TODAY, planId, 1);
    }

    private void log(LocalDate date, UUID exerciseId, String kg, int reps) {
        setService.logSet(user, date, exerciseId, planId, 1, new BigDecimal(kg), WeightMode.COMBINED, null, reps);
    }

    private WorkoutBoardService.BoardExercise entry(UUID exerciseId) {
        return board.board(user, session).stream().filter(b -> b.exercise().getId().equals(exerciseId)).findFirst().orElseThrow();
    }

    private boolean complete() {
        return sessions.findById(session.getId()).orElseThrow().isCompleted();
    }

    @Test
    void aSwapReplacesThePlannedExerciseForTodayAndCountsTowardFinishing() {
        sessionPlan.swapFor(user, session.getId(), ids.get(0), substitute);

        var swapped = entry(substitute);
        assertThat(swapped.swappedFrom().getId()).isEqualTo(ids.get(0));
        assertThat(swapped.targetSets()).isEqualTo(2);
        assertThat(board.board(user, session)).noneMatch(b -> b.exercise().getId().equals(ids.get(0)));

        // Two sets reach the slot's target and finish the substitute on their own.
        log(TODAY, substitute, "20", 8);
        log(TODAY, substitute, "20", 8);
        completions.markComplete(session.getId(), ids.get(1), user);
        assertThat(complete()).isFalse();
        completions.markComplete(session.getId(), ids.get(2), user);
        assertThat(complete()).isTrue();
    }

    @Test
    void aStartedExerciseCannotBeSwappedAndAStartedSwapStays() {
        log(TODAY, ids.get(0), "40", 8);
        assertThatThrownBy(() -> sessionPlan.swapFor(user, session.getId(), ids.get(0), substitute)).isInstanceOf(ApiException.class);

        sessionPlan.swapFor(user, session.getId(), ids.get(1), substitute);
        log(TODAY, substitute, "20", 8);
        assertThatThrownBy(() -> sessionPlan.unswapFor(user, session.getId(), substitute)).isInstanceOf(ApiException.class);
    }

    @Test
    void undoingASwapBringsThePlannedExerciseBack() {
        sessionPlan.swapFor(user, session.getId(), ids.get(0), substitute);
        sessionPlan.unswapFor(user, session.getId(), ids.get(0));
        assertThat(entry(ids.get(0)).swappedFrom()).isNull();
        assertThat(board.board(user, session)).noneMatch(b -> b.exercise().getId().equals(substitute));
    }

    @Test
    void aPlanSupersetShowsEveryWeekAndATodayPairOnlyToday() {
        plans.setSuperset(planId, user, rows.get(0).getId(), rows.get(1).getId());
        assertThat(entry(ids.get(0)).superset().exerciseId()).isEqualTo(ids.get(1));
        assertThat(entry(ids.get(1)).superset().inPlan()).isTrue();

        // Swapping one of the pair today keeps the pair, with the substitute in it.
        sessionPlan.swapFor(user, session.getId(), ids.get(1), substitute);
        assertThat(entry(ids.get(0)).superset().exerciseId()).isEqualTo(substitute);

        assertThatThrownBy(() -> sessionPlan.pairFor(user, session.getId(), ids.get(0), ids.get(2))).isInstanceOf(ApiException.class);
        plans.setSuperset(planId, user, rows.get(0).getId(), null);
        assertThat(entry(ids.get(0)).superset()).isNull();

        sessionPlan.pairFor(user, session.getId(), ids.get(0), ids.get(2));
        assertThat(entry(ids.get(2)).superset().inPlan()).isFalse();
        var yesterday = setService.getOrCreateSession(user, TODAY.minusDays(1), planId, 1);
        assertThat(board.board(user, yesterday)).allMatch(b -> b.superset() == null);

        sessionPlan.unpairFor(user, session.getId(), ids.get(2));
        assertThat(entry(ids.get(0)).superset()).isNull();
    }

    @Test
    void theSummaryComparesWithTheLastTimeThisPlanDayWasTrained() {
        LocalDate before = TODAY.minusDays(3);
        log(before, ids.get(0), "40", 8);

        log(TODAY, ids.get(0), "45", 8); // heavier than before: a PR
        log(TODAY, ids.get(1), "30", 10);
        assertThat(summaries.summary(session)).isNull(); // not finished yet

        completions.skip(session.getId(), ids.get(2), user, null);
        completions.markComplete(session.getId(), ids.get(0), user);
        completions.markComplete(session.getId(), ids.get(1), user);

        var summary = summaries.summary(sessions.findById(session.getId()).orElseThrow());
        assertThat(summary.today().sets()).isEqualTo(2);
        assertThat(summary.today().volumeKg()).isEqualByComparingTo("660"); // 45x8 + 30x10
        assertThat(summary.skipped()).isEqualTo(1);
        assertThat(summary.prs()).hasSize(1);
        assertThat(summary.previous().date()).isEqualTo(before);
        assertThat(summary.previous().volumeKg()).isEqualByComparingTo("320");
    }
}
