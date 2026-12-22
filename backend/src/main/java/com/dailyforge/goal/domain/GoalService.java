package com.dailyforge.goal.domain;

import com.dailyforge.activity.domain.StepsService;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.body.domain.BodyMetricService;
import com.dailyforge.goal.repo.GoalRepository;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.habit.domain.HabitStreakService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.nutrition.domain.NutritionHistoryService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.run.domain.RunService;
import com.dailyforge.workout.domain.WorkoutSetService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Goals (spec §5.4, §8.6): progress is computed on read from each kind's own module
 * (habit, workout, run, body), never pushed to reactively on every write — the same
 * on-demand pattern M4 and M5 used for a PR view, applied here across four different
 * source modules instead of one. Completing a goal is a direct award, reversed on
 * reopen, exactly like a workout session's completion celebration — not routed through
 * the reconciliation engine, because "the current goal state" has no history to diff
 * against the way a PR or a streak does.
 */
@Service
public class GoalService {

    private final GoalRepository goals;
    private final PointsService points;
    private final HabitService habitService;
    private final HabitStreakService habitStreakService;
    private final WorkoutSetService workoutSetService;
    private final RunService runService;
    private final BodyMetricService bodyMetricService;
    private final IdentityService identity;
    private final StepsService stepsService;
    private final NutritionHistoryService nutritionHistory;
    private final com.dailyforge.points.domain.PointsRuleConfigService rules;
    private final GoalCheckpoints checkpoints;

    public static final int MAX_YEAR_GOALS = 3;
    static final String CHECKPOINT_SOURCE = "GOAL_CHECKPOINT";
    private static final LocalDate LONG_AGO = LocalDate.of(1970, 1, 1);

    /** What only the goal form sends: the "why" line, and whether it is one of the year's goals. */
    public record Extras(String why, boolean yearGoal) {
        public static final Extras NONE = new Extras(null, false);
    }

    /** Where a missed deadline's charge is written (points idea 17). */
    static final String MISSED_SOURCE = "GOAL_MISSED";

    public GoalService(
            GoalRepository goals,
            PointsService points,
            HabitService habitService,
            HabitStreakService habitStreakService,
            WorkoutSetService workoutSetService,
            RunService runService,
            BodyMetricService bodyMetricService,
            IdentityService identity,
            StepsService stepsService,
            NutritionHistoryService nutritionHistory,
            com.dailyforge.points.domain.PointsRuleConfigService rules,
            GoalCheckpoints checkpoints) {
        this.rules = rules;
        this.checkpoints = checkpoints;
        this.goals = goals;
        this.points = points;
        this.habitService = habitService;
        this.habitStreakService = habitStreakService;
        this.workoutSetService = workoutSetService;
        this.runService = runService;
        this.bodyMetricService = bodyMetricService;
        this.identity = identity;
        this.stepsService = stepsService;
        this.nutritionHistory = nutritionHistory;
    }

    /** The short form: no unit, nutrition metric, why line or year goal. */
    @Transactional
    public Goal create(
            UUID userId,
            String title,
            String description,
            GoalKind kind,
            GoalPeriodType periodType,
            LocalDate startDate,
            LocalDate targetDate,
            Integer rewardPoints,
            UUID habitId,
            UUID exerciseId,
            BigDecimal targetValue) {
        return create(userId, title, description, kind, periodType, startDate, targetDate, rewardPoints, habitId, exerciseId,
                targetValue, null, null, Extras.NONE);
    }

    @Transactional
    public Goal create(
            UUID userId,
            String title,
            String description,
            GoalKind kind,
            GoalPeriodType periodType,
            LocalDate startDate,
            LocalDate targetDate,
            Integer rewardPoints,
            UUID habitId,
            UUID exerciseId,
            BigDecimal targetValue,
            String unit,
            Goal.NutritionMetric nutritionMetric,
            Extras extras) {
        LocalDate today = today(userId);
        if (extras.yearGoal()) {
            requireYearGoal(userId, kind, periodType, startDate, targetValue, today);
        }
        if (kind == GoalKind.HABIT_ADHERENCE) {
            if (habitId == null || targetValue == null) {
                throw ApiException.outOfRange("habitId", "A habit-adherence goal needs a habit and a day count.");
            }
            habitService.requireOwned(habitId, userId); // 404s if it is not this user's
        }
        if (kind == GoalKind.EXERCISE_TARGET) {
            if (exerciseId == null || targetValue == null) {
                throw ApiException.outOfRange("exerciseId", "An exercise-target goal needs an exercise and a weight.");
            }
        }
        if (kind != GoalKind.CUSTOM && kind != GoalKind.HABIT_ADHERENCE && kind != GoalKind.EXERCISE_TARGET && targetValue == null) {
            throw ApiException.outOfRange("targetValue", "That kind of goal needs a target value.");
        }
        if (targetValue != null && targetValue.signum() <= 0) {
            throw ApiException.outOfRange("targetValue", "The target has to be more than zero.");
        }
        if (kind == GoalKind.NUTRITION_DAYS && nutritionMetric == null) {
            throw ApiException.outOfRange("nutritionMetric", "Pick protein days or calorie days.");
        }

        LocalDate endDate = resolveEndDate(periodType, startDate, targetDate);
        if (isDayCount(kind) && endDate != null) {
            long days = endDate.toEpochDay() - startDate.toEpochDay() + 1;
            if (targetValue.compareTo(BigDecimal.valueOf(days)) > 0) {
                throw ApiException.outOfRange("targetValue", "That's more days than the goal has (" + days + ").");
            }
        }

        // A weight goal's direction comes from the weight it starts at: below it is losing.
        BigDecimal startValue = null;
        if (kind == GoalKind.BODY_METRIC) {
            // A year goal set in January still starts from the weight on 1 January, when there is one.
            startValue = startDate.isBefore(today) ? bodyMetricService.latestWeightKg(userId, startDate) : null;
            if (startValue == null) {
                startValue = bodyMetricService.latestWeightKg(userId, today);
            }
            if (startValue == null) {
                throw ApiException.outOfRange("targetValue", "Log your weight first, so the goal knows where you start.");
            }
            if (startValue.compareTo(targetValue) == 0) {
                throw ApiException.outOfRange("targetValue", "That's the weight you're at already.");
            }
        }
        // A lift goal's bar starts at the best before it began, so 90 of 100 kg is not "90% there".
        if (kind == GoalKind.EXERCISE_TARGET) {
            startValue = workoutSetService.heaviestKg(userId, exerciseId, LONG_AGO, startDate.minusDays(1));
            if (extras.yearGoal()) {
                if (startValue == null) {
                    throw ApiException.outOfRange("exerciseId", "Log this lift first, so the goal knows where you start.");
                }
                if (startValue.compareTo(targetValue) >= 0) {
                    throw ApiException.outOfRange("targetValue", "Your best is already " + startValue.stripTrailingZeros().toPlainString() + " kg.");
                }
            }
        }
        String cleanUnit = kind == GoalKind.CUSTOM && targetValue != null && unit != null && !unit.isBlank()
                ? unit.trim().substring(0, Math.min(20, unit.trim().length()))
                : null;

        int reward = rewardPoints != null ? rewardPoints : 100;

        Goal goal = Goal.create(userId, title, description, kind, periodType, startDate, endDate, reward, habitId, exerciseId, targetValue);
        goal.setExtras(startValue, cleanUnit, kind == GoalKind.NUTRITION_DAYS ? nutritionMetric : null);
        goal.setMissPenalty(missPenaltyFor(userId, reward, endDate));
        goal.setWhy(extras.why());
        if (extras.yearGoal()) {
            goal.markYearGoal();
            // Its checkpoints go in by plain SQL: the goal row must be written first.
            goal = goals.saveAndFlush(goal);
        }
        return goals.save(refreshProgress(goal));
    }

    private void requireYearGoal(UUID userId, GoalKind kind, GoalPeriodType period, LocalDate start, BigDecimal target, LocalDate today) {
        if (period != GoalPeriodType.YEAR || start.getDayOfYear() != 1
                || (start.getYear() != today.getYear() && start.getYear() != today.getYear() + 1)) {
            throw ApiException.outOfRange("startDate", "A year goal runs from 1 January of this year or next.");
        }
        if (kind == GoalKind.HABIT_ADHERENCE || target == null) {
            throw ApiException.outOfRange("kind", "A year goal needs something to count, so each quarter can be measured.");
        }
        long already = goals.findAllByUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(g -> g.isYearGoal() && g.getStatus() != GoalStatus.ARCHIVED && g.getStartDate().getYear() == start.getYear())
                .count();
        if (already >= MAX_YEAR_GOALS) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT,
                    "You have " + MAX_YEAR_GOALS + " goals for " + start.getYear() + " already. Three is the limit, so each gets a real chance.");
        }
    }

    /** Kinds whose target is a number of days within the goal. */
    static boolean isDayCount(GoalKind kind) {
        return kind == GoalKind.STEP_DAYS || kind == GoalKind.NUTRITION_DAYS || kind == GoalKind.WORKOUT_DAYS;
    }

    /** Whether a weight goal can be set now: it needs a logged weight to start from. */
    public boolean hasWeight(UUID userId) {
        return bodyMetricService.latestWeightKg(userId, today(userId)) != null;
    }

    public LocalDate today(UUID userId) {
        return identity.today(userId);
    }

    private LocalDate resolveEndDate(GoalPeriodType periodType, LocalDate startDate, LocalDate targetDate) {
        return switch (periodType) {
            case WEEK -> startDate.plusDays(6);
            case MONTH -> startDate.with(TemporalAdjusters.lastDayOfMonth());
            case YEAR -> startDate.with(TemporalAdjusters.lastDayOfYear());
            case TARGET_DATE -> {
                if (targetDate == null) {
                    throw ApiException.outOfRange("targetDate", "A target-date goal needs a target date.");
                }
                yield targetDate;
            }
        };
    }

    @Transactional
    public List<Goal> list(UUID userId, GoalStatus status) {
        List<Goal> found = status != null ? goals.findAllByUserIdAndStatusOrderByCreatedAtDesc(userId, status) : goals.findAllByUserIdOrderByCreatedAtDesc(userId);
        return found.stream().map(this::refreshProgress).map(goals::save).toList();
    }

    /**
     * Recomputes {@code currentValue} from the owning module's own data, and
     * auto-completes a goal that has just reached its target — except HABIT_ADHERENCE,
     * which instead sits at "reached, not yet claimed" until {@link #complete} is
     * called: owner feedback wanted an explicit claim moment for a habit goal rather
     * than it completing silently on whatever read happened to notice.
     */
    Goal refreshProgress(Goal goal) {
        if (goal.getStatus() != GoalStatus.ACTIVE) {
            return goal;
        }
        LocalDate today = today(goal.getUserId());
        if (goal.notStarted(today)) {
            return goal;
        }
        if (goal.getKind() != GoalKind.CUSTOM) {
            goal.updateProgress(measure(goal, earlier(goal.getEndDate(), today), today));
        }
        settleCheckpoints(goal, today);
        // A custom count moves only by hand (adjustProgress); a target edit can still finish it.
        if (goal.getTargetValue() != null && goal.isComplete() && goal.getKind() != GoalKind.HABIT_ADHERENCE) {
            awardCompletion(goal);
        }
        return goal;
    }

    private static LocalDate earlier(LocalDate a, LocalDate b) {
        return a != null && a.isBefore(b) ? a : b;
    }

    /**
     * Marks and pays each quarterly checkpoint that was reached by its date. Measured as of
     * that date, so it counts even when the app is next opened later; a custom count has no
     * dates, so it counts only while its quarter is still running.
     */
    private void settleCheckpoints(Goal goal, LocalDate today) {
        if (!goal.isYearGoal()) {
            return;
        }
        var reached = checkpoints.reached(goal.getId());
        for (var c : GoalCheckpoints.of(goal)) {
            boolean past = c.dueOn().isBefore(today);
            if (reached.containsKey(c.quarter()) || (past && goal.getKind() == GoalKind.CUSTOM)) {
                continue;
            }
            LocalDate asOf = past ? c.dueOn() : today;
            BigDecimal value = past ? measure(goal, asOf, today) : goal.getCurrentValue();
            boolean there = goal.lowering()
                    ? value.signum() > 0 && value.compareTo(c.target()) <= 0
                    : value.compareTo(c.target()) >= 0;
            if (!there || !checkpoints.mark(goal.getId(), c.quarter(), asOf)) {
                continue;
            }
            var rule = rules.get("GOAL_CHECKPOINT", goal.getUserId());
            int amount = rule.enabled() ? rule.getInt("points") : 0;
            if (amount > 0) {
                points.award(new AwardCommand(goal.getUserId(), today, PointsCategory.GOAL, "GOAL_CHECKPOINT", amount,
                        CHECKPOINT_SOURCE, goal.getId(), "Checkpoint " + c.quarter() + " of 4: " + goal.getTitle(),
                        "goal-checkpoint:" + goal.getId() + ":" + c.quarter()));
            }
        }
    }

    /** What the goal counted up to and including a day, read from the owning module's own data. */
    private BigDecimal measure(Goal goal, LocalDate progressTo, LocalDate today) {
        UUID user = goal.getUserId();
        LocalDate start = goal.getStartDate();
        return switch (goal.getKind()) {
                    // A streak, not a scattered count: reaching the target means that
                    // many *consecutive* scheduled days done, the same "current streak"
                    // the habit tracker itself shows (owner feedback — "the days to
                    // complete should be a streak"). Once it gets there it stays reached.
                    case HABIT_ADHERENCE -> {
                        var habit = habitService.requireOwned(goal.getHabitId(), user);
                        BigDecimal streak = BigDecimal.valueOf(habitStreakService.compute(habit, start).currentStreak());
                        if (goal.getTargetValue() != null && streak.compareTo(goal.getTargetValue()) >= 0) {
                            goal.markReached(today);
                        }
                        yield goal.getReachedOn() != null && goal.getTargetValue() != null ? streak.max(goal.getTargetValue()) : streak;
                    }
                    // Only lifts from the goal's start count: an old PR does not finish a new goal.
                    case EXERCISE_TARGET -> {
                        var best = workoutSetService.heaviestKg(user, goal.getExerciseId(), start, progressTo);
                        yield best != null ? best : BigDecimal.ZERO;
                    }
                    case RUN_DISTANCE -> BigDecimal.valueOf(runService.totalDistanceMeters(user, start, progressTo) / 1000.0);
                    case BODY_METRIC -> {
                        var weight = bodyMetricService.latestWeightKg(user, progressTo);
                        yield weight != null ? weight : BigDecimal.ZERO;
                    }
                    case STEP_DAYS -> BigDecimal.valueOf(stepsService.daysReached(user, start, progressTo));
                    case WORKOUT_DAYS -> BigDecimal.valueOf(workoutSetService.trainingDayCount(user, start, progressTo));
                    case NUTRITION_DAYS -> {
                        if (goal.getNutritionMetric() == Goal.NutritionMetric.CALORIES) {
                            // A day keeps the budget only once it is over: today could still go past it.
                            LocalDate to = progressTo.isBefore(today) ? progressTo : today.minusDays(1);
                            yield to.isBefore(start) ? BigDecimal.ZERO : BigDecimal.valueOf(nutritionHistory.daysOnTarget(user, start, to).caloriesOnTarget());
                        }
                        yield BigDecimal.valueOf(nutritionHistory.daysOnTarget(user, start, progressTo).proteinOnTarget());
                    }
                    case CUSTOM -> goal.getCurrentValue();
        };
    }

    /** A custom goal's +/- buttons. Reaching the number completes it, like any measured goal. */
    @Transactional
    public Goal adjustProgress(UUID id, UUID userId, BigDecimal delta) {
        Goal goal = requireOwned(id, userId);
        if (goal.getStatus() != GoalStatus.ACTIVE || goal.getKind() != GoalKind.CUSTOM || goal.getTargetValue() == null) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Only an active custom goal with a number can be counted.");
        }
        if (goal.notStarted(today(userId))) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That goal hasn't started yet.");
        }
        if (delta == null || delta.signum() == 0 || delta.abs().compareTo(BigDecimal.valueOf(10_000)) > 0) {
            throw ApiException.outOfRange("delta", "Add or take away a sensible amount.");
        }
        goal.adjust(delta);
        return goals.save(refreshProgress(goal));
    }

    /**
     * At rollover: a goal whose end has passed gets one last count (a run on the final
     * day finishes it even if nobody opened the app), and fails only if still short. A
     * habit goal that reached its streak stays active and claimable.
     */
    @Transactional
    public void settleEnded(Goal goal) {
        refreshProgress(goal);
        if (goal.getStatus() == GoalStatus.ACTIVE && goal.getReachedOn() == null) {
            goal.fail();
            if (goal.getMissPenalty() > 0) {
                // Keyed on the end date: a goal extended after failing, then failing
                // again, is charged again (the extension refunded the first charge).
                points.award(new AwardCommand(
                        goal.getUserId(),
                        goal.getEndDate(),
                        PointsCategory.GOAL,
                        "GOAL_MISSED",
                        -goal.getMissPenalty(),
                        MISSED_SOURCE,
                        goal.getId(),
                        "Missed deadline: " + goal.getTitle(),
                        "goal-missed:" + goal.getId() + ":" + goal.getEndDate()));
            }
        }
        goals.save(goal);
    }

    /**
     * What missing this goal's deadline would cost (points idea 17): the GOAL_MISSED share
     * of its payout, fixed now so the price is known up front. A goal with no end has none.
     */
    public int missPenaltyFor(UUID userId, int reward, LocalDate endDate) {
        var rule = rules.get("GOAL_MISSED", userId);
        if (endDate == null || !rule.enabled() || reward <= 0) {
            return 0;
        }
        return (int) Math.round(reward * rule.getDouble("percent") / 100.0);
    }

    /** Active goals ending within three days and still short, whose push has not gone yet; each claimed as it is returned. */
    @Transactional
    public List<Goal> claimEndingSoon(UUID userId, LocalDate today) {
        return goals.findAllByUserIdAndStatusOrderByCreatedAtDesc(userId, GoalStatus.ACTIVE).stream()
                .map(this::refreshProgress)
                .map(goals::save)
                .filter(g -> g.getStatus() == GoalStatus.ACTIVE && g.getNudgedOn() == null && !g.isComplete())
                .filter(g -> {
                    Integer left = g.daysLeft(today);
                    return left != null && left >= 1 && left <= 3;
                })
                .filter(g -> goals.claimNudge(g.getId(), today) == 1)
                .toList();
    }

    /**
     * Also the claim action for a habit-adherence goal once its streak has reached
     * target (see {@link #refreshProgress}) — CUSTOM's own manual "Mark complete" and a
     * habit goal's "Claim" button both land here. Anything else must actually be
     * complete first: unlike CUSTOM, whose only measure of done is the user saying so,
     * a measurable goal claimed early would hand out points nothing was earned.
     */
    /**
     * Edits a goal (owner feedback: "make the goals editable").
     *
     * Only an ACTIVE goal takes edits. A completed goal has already paid its reward into
     * the ledger; changing the reward afterwards would leave the ledger and the goal
     * disagreeing about what was earned, and re-awarding the difference would be the
     * kind of retroactive points nothing else in the app allows. Reopen it first, and
     * the reversal that comes with reopening keeps the books straight.
     *
     * There is no If-Match here, deliberately: Goal carries no version because
     * list() recomputes and saves progress on every read, so a version would advance
     * without anyone editing and every genuine edit would conflict (see V19).
     */
    @Transactional
    public Goal update(
            UUID id, UUID userId, String title, String description, LocalDate endDate, Integer rewardPoints, BigDecimal targetValue) {
        return update(id, userId, title, description, endDate, rewardPoints, targetValue, null);
    }

    /** {@code why}: null leaves it, blank clears it. */
    @Transactional
    public Goal update(UUID id, UUID userId, String title, String description, LocalDate endDate, Integer rewardPoints,
                       BigDecimal targetValue, String why) {
        Goal goal = requireOwned(id, userId);
        if (goal.getStatus() != GoalStatus.ACTIVE) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    HttpStatus.CONFLICT,
                    "Only an active goal can be edited. Reopen this one first if you need to change it.");
        }
        if (rewardPoints != null && rewardPoints < 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, HttpStatus.BAD_REQUEST, "Reward points cannot be negative.");
        }
        goal.update(title, description, endDate, rewardPoints, targetValue);
        if (why != null) {
            goal.setWhy(why);
        }
        return goals.save(goal);
    }

    @Transactional
    public Goal complete(UUID id, UUID userId) {
        Goal goal = requireOwned(id, userId);
        if (goal.getStatus() != GoalStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That goal is not active.");
        }
        if (goal.getKind() != GoalKind.CUSTOM && !goal.isComplete()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That goal has not reached its target yet.");
        }
        awardCompletion(goal);
        return goals.save(goal);
    }

    private static final String SOURCE_TYPE = "GOAL";

    private void awardCompletion(Goal goal) {
        LocalDate today = today(goal.getUserId());
        // A streak ends the day it was reached; anything noticed late, on the goal's last day.
        goal.complete(Instant.now(), goal.getReachedOn() != null ? goal.getReachedOn() : earlier(goal.getEndDate(), today));
        points.award(
                new AwardCommand(
                        goal.getUserId(),
                        identity.today(goal.getUserId()),
                        PointsCategory.GOAL,
                        "GOAL_COMPLETE",
                        goal.getRewardPoints(),
                        SOURCE_TYPE,
                        goal.getId(),
                        "Goal complete — " + goal.getTitle(),
                        "goal-complete:" + goal.getId()));
    }

    /** Reversed exactly like any other source-tracked award (spec §5.4: "Reversed if the goal is reopened"). */
    @Transactional
    public Goal reopen(UUID id, UUID userId) {
        Goal goal = requireOwned(id, userId);
        if (goal.getStatus() != GoalStatus.COMPLETED) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That goal has not been completed.");
        }
        points.reverseBySource(SOURCE_TYPE, goal.getId(), "Goal reopened");
        goal.reopen();
        return goals.save(goal);
    }

    @Transactional
    public Goal extend(UUID id, UUID userId, LocalDate newEndDate) {
        Goal goal = requireOwned(id, userId);
        boolean endingShort = goal.getStatus() == GoalStatus.ACTIVE
                && !goal.isComplete()
                && goal.daysLeft(today(userId)) != null
                && goal.daysLeft(today(userId)) <= 3;
        if (goal.getStatus() != GoalStatus.FAILED && !endingShort) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Only a failed goal, or one in its last 3 days, can be extended.");
        }
        if (goal.getEndDate() != null && !newEndDate.isAfter(goal.getEndDate())) {
            throw ApiException.outOfRange("newEndDate", "The new end has to be after the current one.");
        }
        if (goal.getStatus() == GoalStatus.FAILED) {
            // A second chance gives the missed-deadline charge back.
            points.reverseBySource(MISSED_SOURCE, goal.getId(), "Goal extended");
        }
        goal.extend(newEndDate);
        return goals.save(goal);
    }

    /** The ending was shown, once. A missed goal's reason can come with it, or later from History. */
    @Transactional
    public Goal seeEnding(UUID id, UUID userId, Goal.MissReason reason) {
        Goal goal = requireOwned(id, userId);
        if (goal.getStatus() == GoalStatus.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That goal is still running.");
        }
        goal.seeEnding(reason);
        return goals.save(goal);
    }

    @Transactional
    public Goal archive(UUID id, UUID userId) {
        Goal goal = requireOwned(id, userId);
        goal.archive();
        return goals.save(goal);
    }

    /**
     * Unhides a goal. Hiding keeps no note of what it was, so it is worked out: completed
     * if it was completed (its points never left the ledger), active while its end date
     * hasn't passed, otherwise failed. An active one is then counted again as usual.
     */
    @Transactional
    public Goal unarchive(UUID id, UUID userId) {
        Goal goal = requireOwned(id, userId);
        if (goal.getStatus() != GoalStatus.ARCHIVED) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That goal isn't hidden.");
        }
        LocalDate today = today(userId);
        GoalStatus back = goal.getCompletedAt() != null
                ? GoalStatus.COMPLETED
                : goal.getEndDate() == null || !goal.getEndDate().isBefore(today) || goal.getReachedOn() != null
                        ? GoalStatus.ACTIVE
                        : GoalStatus.FAILED;
        goal.unarchive(back);
        return goals.save(refreshProgress(goal));
    }

    @Transactional
    public void delete(UUID id, UUID userId) {
        Goal goal = requireOwned(id, userId);
        if (goal.getStatus() == GoalStatus.COMPLETED) {
            points.reverseBySource(SOURCE_TYPE, goal.getId(), "Goal deleted");
        }
        if (goal.isYearGoal()) {
            points.reverseBySource(CHECKPOINT_SOURCE, goal.getId(), "Goal deleted");
        }
        goals.delete(goal);
    }

    public Goal requireOwned(UUID id, UUID userId) {
        return goals.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("That goal"));
    }
}
