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
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutBoardService;
import com.dailyforge.workout.domain.WorkoutCompletionService;
import com.dailyforge.workout.domain.WorkoutSession;
import com.dailyforge.workout.domain.WorkoutPlanService;
import com.dailyforge.workout.domain.WorkoutSetService;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * The board's three states: to do, in progress, finished.
 *
 * The distinction that matters is the one between the last two. Sets logged says work
 * started; only an explicit mark says it finished. Nothing else can stand in for it —
 * three sets is a full job for one lift and a warm-up for another — so these tests pin
 * that the two facts stay independent of each other.
 */
@SpringBootTest
@ActiveProfiles("test")
class WorkoutCompletionTest {

    @Autowired private WorkoutCompletionService completions;
    @Autowired private WorkoutBoardService board;
    @Autowired private WorkoutSetService setService;
    @Autowired private ExerciseService exercises;
    @Autowired private WorkoutPlanService plans;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private com.dailyforge.workout.domain.DeloadService deload;

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private UUID user;
    private WorkoutSession session;
    private UUID exerciseId;

    /**
     * A planned day, not a freeform session. A freeform session's board only contains
     * exercises that already have sets — there is nothing to *plan* to do — so "to do"
     * is a state that only exists against a plan, which is exactly the case the three
     * states were asked for.
     */
    @BeforeEach
    void setUp() {
        user = TestUsers.create(users, settings);
        exerciseId =
                exercises.create(user, "Bench press " + UUID.randomUUID(), ExerciseKind.STRENGTH, Equipment.BARBELL, List.of("chest"), false)
                        .getId();
        var plan = plans.create(user, "Test plan", 3);
        plans.addExercise(plan.getId(), user, exerciseId, 1, 3, 8, null);
        session = setService.getOrCreateSession(user, TODAY, plan.getId(), 1);
    }

    @Autowired private com.dailyforge.workout.repo.WorkoutExerciseCompletionRepository completionRows;

    /** A second tap racing the first: skipped, not an error that would abort PostgreSQL's transaction. */
    @Test
    @org.springframework.transaction.annotation.Transactional
    void aSecondMarkOfTheSameExerciseIsSkippedNotAnError() {
        var now = java.time.Instant.now();
        assertThat(completionRows.insertIfAbsent(UUID.randomUUID(), session.getId(), exerciseId, now)).isEqualTo(1);
        assertThat(completionRows.insertIfAbsent(UUID.randomUUID(), session.getId(), exerciseId, now)).isZero();
        completions.markComplete(session.getId(), exerciseId, user);
        assertThat(completionRows.findAllBySessionId(session.getId())).hasSize(1);
    }

    private WorkoutBoardService.BoardExercise entry() {
        return board.board(user, session).stream()
                .filter(be -> be.exercise().getId().equals(exerciseId))
                .findFirst()
                .orElseThrow();
    }

    private void logASet() {
        setService.logSet(
                user,
                TODAY,
                exerciseId,
                session.getPlanId(),
                session.getDayIndex(),
                new java.math.BigDecimal("60"),
                WeightMode.COMBINED,
                null,
                8);
    }

    @Test
    void anExerciseWithNoSetsAndNoMarkIsStillToDo() {
        var e = entry();
        assertThat(e.sets()).isEmpty();
        assertThat(e.completedAt()).isNull();
    }

    /** The whole point: logging work does not finish it. */
    @Test
    void loggingASetStartsTheExerciseButDoesNotFinishIt() {
        logASet();

        var e = entry();
        assertThat(e.sets()).hasSize(1);
        assertThat(e.completedAt()).isNull();
    }

    @Test
    void markingCompleteRecordsIt() {
        logASet();

        completions.markComplete(session.getId(), exerciseId, user);

        assertThat(entry().completedAt()).isNotNull();
    }

    /**
     * An exercise can be finished without a set logged through the app — you did it, you
     * just did not record the numbers. Refusing the mark would make the board disagree
     * with the gym.
     */
    @Test
    void anExerciseCanBeMarkedCompleteWithoutAnySetsLogged() {
        completions.markComplete(session.getId(), exerciseId, user);

        var e = entry();
        assertThat(e.sets()).isEmpty();
        assertThat(e.completedAt()).isNotNull();
    }

    /** Taps and networks both stutter; pressing twice must not be an error or a second row. */
    @Test
    void markingCompleteTwiceIsHarmless() {
        completions.markComplete(session.getId(), exerciseId, user);
        var first = entry().completedAt();

        completions.markComplete(session.getId(), exerciseId, user);

        assertThat(entry().completedAt()).isEqualTo(first);
    }

    @Test
    void theMarkCanBeTakenBack() {
        completions.markComplete(session.getId(), exerciseId, user);
        completions.clearComplete(session.getId(), exerciseId, user);

        assertThat(entry().completedAt()).isNull();
    }

    /** Logging more sets afterwards does not silently un-finish it. */
    @Test
    void loggingAfterCompletingLeavesItCompleted() {
        completions.markComplete(session.getId(), exerciseId, user);

        logASet();

        var e = entry();
        assertThat(e.sets()).hasSize(1);
        assertThat(e.completedAt()).isNotNull();
    }

    /** The plan says 3 sets; the third one finishes the exercise. */
    @Test
    void reachingTheTargetSetsFinishesTheExercise() {
        logASet();
        logASet();
        assertThat(entry().completedAt()).isNull();

        logASet();

        assertThat(entry().completedAt()).isNotNull();
    }

    /** Reopened to do an extra set: that set must not close it again. */
    @Test
    void anExtraSetAfterReopeningDoesNotFinishItAgain() {
        logASet();
        logASet();
        logASet();
        completions.clearComplete(session.getId(), exerciseId, user);

        logASet();

        assertThat(entry().completedAt()).isNull();
    }

    @Test
    void lastTimeOnTargetShowsTheAddWeightHint() {
        LocalDate yesterday = TODAY.minusDays(1);
        for (int i = 0; i < 3; i++) {
            setService.logSet(user, yesterday, exerciseId, session.getPlanId(), session.getDayIndex(),
                    new java.math.BigDecimal("60"), WeightMode.COMBINED, null, 8);
        }

        var hint = entry().progression();

        assertThat(hint).isNotNull();
        assertThat(hint.lastDate()).isEqualTo(yesterday);
        assertThat(hint.suggestedWeightKg()).isEqualByComparingTo("62.5");
    }

    @Test
    void noHistoryMeansNoHint() {
        assertThat(entry().progression()).isNull();
    }

    /** Deload: 3 planned sets become 2, the second set finishes it, and there is no add-weight nudge. */
    @Test
    void aDeloadWeekHalvesTheTargetAndDropsTheHint() {
        for (int i = 0; i < 3; i++) {
            setService.logSet(user, TODAY.minusDays(1), exerciseId, session.getPlanId(), session.getDayIndex(),
                    new java.math.BigDecimal("60"), WeightMode.COMBINED, null, 8);
        }
        deload.set(user, TODAY, true);
        // Yesterday may sit in last week; mark it too so its sets count the same way.
        deload.set(user, TODAY.minusDays(1), true);

        assertThat(entry().targetSets()).isEqualTo(2);
        assertThat(entry().progression()).isNull();

        logASet();
        logASet();
        assertThat(entry().completedAt()).isNotNull();
    }

    /** 8-12 reps: 8 on every set is in range but not the top, so no nudge yet; 12 everywhere is. */
    @Test
    void aRepRangeWaitsForTheTopBeforeSuggestingMoreWeight() {
        var pe = plans.addExercise(session.getPlanId(), user, exercises.create(user, "Row " + UUID.randomUUID(),
                ExerciseKind.STRENGTH, Equipment.BARBELL, List.of("back"), false).getId(), 1, 2, 8, null);
        plans.updateExercise(session.getPlanId(), user, pe.getId(), 2, 8, 12, null, 120);
        LocalDate yesterday = TODAY.minusDays(1);
        for (int i = 0; i < 2; i++) {
            setService.logSet(user, yesterday, pe.getExerciseId(), session.getPlanId(), session.getDayIndex(),
                    new java.math.BigDecimal("50"), WeightMode.COMBINED, null, 8);
        }

        var row = board.board(user, session).stream()
                .filter(be -> be.exercise().getId().equals(pe.getExerciseId())).findFirst().orElseThrow();
        assertThat(row.targetReps()).isEqualTo(8);
        assertThat(row.targetRepsMax()).isEqualTo(12);
        assertThat(row.restSeconds()).isEqualTo(120);
        assertThat(row.progression()).isNull();
    }

    @Test
    void aRangeWithTheSameTopAndBottomIsOneNumberAndABackwardsRangeIsRefused() {
        var pe = plans.addExercise(session.getPlanId(), user, exercises.create(user, "Curl " + UUID.randomUUID(),
                ExerciseKind.STRENGTH, Equipment.DUMBBELL, List.of("biceps"), false).getId(), 1, 3, 10, null);

        assertThat(plans.updateExercise(session.getPlanId(), user, pe.getId(), 3, 10, 10, null, null).getTargetRepsMax()).isNull();
        assertThatThrownBy(() -> plans.updateExercise(session.getPlanId(), user, pe.getId(), 3, 12, 8, null, null))
                .isInstanceOf(ApiException.class);
    }

    /** An offline set resent after its first send got through is saved once. */
    @Test
    void aSetResentWithTheSameClientIdIsSavedOnce() {
        UUID clientId = UUID.randomUUID();
        var first = setService.logSet(user, TODAY, exerciseId, session.getPlanId(), session.getDayIndex(),
                new java.math.BigDecimal("60"), WeightMode.COMBINED, null, 8, clientId);
        var again = setService.logSet(user, TODAY, exerciseId, session.getPlanId(), session.getDayIndex(),
                new java.math.BigDecimal("60"), WeightMode.COMBINED, null, 8, clientId);

        assertThat(again.set().getId()).isEqualTo(first.set().getId());
        assertThat(again.points().delta()).isZero();
        assertThat(entry().sets()).hasSize(1);
    }

    @Test
    void theBoardCarriesThePlanTargets() {
        var e = entry();
        assertThat(e.targetSets()).isEqualTo(3);
        assertThat(e.targetReps()).isEqualTo(8);
    }

    @Test
    void anotherUsersSessionCannotBeMarked() {
        UUID intruder = TestUsers.create(users, settings);

        assertThatThrownBy(() -> completions.markComplete(session.getId(), exerciseId, intruder))
                .isInstanceOf(ApiException.class);

        assertThat(entry().completedAt()).isNull();
    }
}
