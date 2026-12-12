package com.dailyforge.challenge.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.habit.domain.Habit;
import com.dailyforge.habit.domain.HabitLog;
import com.dailyforge.habit.domain.HabitLogService;
import com.dailyforge.habit.domain.HabitLogState;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.habit.domain.HabitType;
import com.dailyforge.habit.domain.ScheduleDays;
import com.dailyforge.habit.repo.HabitLogRepository;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.spend.domain.FrozenDays;
import com.dailyforge.workout.domain.Exercise;
import com.dailyforge.workout.domain.ExerciseService;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Challenges: "Plank for 30 days straight".
 *
 * <p>Starting one creates a daily habit, which is the tick (and keeps paying its own
 * points, like any habit). The challenge tracks the current run of consecutive done
 * days; a closed day without a tick restarts it at day 1 (see {@link ChallengeRun}).
 * Settling happens on every read, so a miss while the app was closed is applied the next
 * time anyone looks. Reaching the length freezes the run as REACHED until it is claimed,
 * so a miss after reaching it never takes it away; claiming pays the bonus once.
 */
@Service
public class ChallengeService {

    static final String SOURCE_TYPE = "CHALLENGE";

    private final JdbcTemplate jdbc;
    private final HabitService habits;
    private final HabitLogRepository habitLogs;
    private final PointsService points;
    private final DayService dayService;
    private final IdentityService identity;
    private final jakarta.persistence.EntityManager entityManager;
    private final FrozenDays frozenDays;
    private final HabitLogService habitLogService;
    private final PointsRuleConfigService rules;
    private final ExerciseService exercises;

    public ChallengeService(
            JdbcTemplate jdbc,
            HabitService habits,
            HabitLogRepository habitLogs,
            PointsService points,
            DayService dayService,
            IdentityService identity,
            jakarta.persistence.EntityManager entityManager,
            FrozenDays frozenDays,
            HabitLogService habitLogService,
            PointsRuleConfigService rules,
            ExerciseService exercises) {
        this.jdbc = jdbc;
        this.exercises = exercises;
        this.habitLogService = habitLogService;
        this.rules = rules;
        this.frozenDays = frozenDays;
        this.entityManager = entityManager;
        this.habits = habits;
        this.habitLogs = habitLogs;
        this.points = points;
        this.dayService = dayService;
        this.identity = identity;
    }

    public enum Kind {
        TICK,
        EXERCISE
    }

    public enum Status {
        ACTIVE,
        REACHED,
        COMPLETED,
        ABANDONED
    }

    /** A challenge as the screens show it, already settled for today. */
    public record View(
            UUID id,
            UUID habitId,
            String title,
            String icon,
            int lengthDays,
            int bonusPoints,
            LocalDate startedOn,
            LocalDate runStart,
            int restarts,
            Status status,
            int dayNumber,
            int doneInARow,
            boolean doneToday,
            Kind kind,
            /** Exercise challenges only (the rest are null): which exercise, and its unit. */
            UUID exerciseId,
            ExercisePlan.Unit unit,
            /** The day-1 max test; null until it's done. */
            Integer testValue,
            /** Today's target; null on the test day or a tick challenge. */
            Integer targetToday,
            /** Day 7, 14, 21 or 28: training counts, skipping doesn't break the run. */
            boolean restToday,
            /** The best logged today, if anything. */
            Integer todayValue) {}

    /** Logging today's hold or reps, with what it paid (nothing until the finish claim). */
    public record Attempt(View challenge, boolean met, PointsResult points) {}

    public record Claim(View challenge, PointsResult points) {}

    private record Row(
            UUID id,
            UUID habitId,
            String title,
            int lengthDays,
            int bonusPoints,
            LocalDate startedOn,
            LocalDate runStart,
            int restarts,
            Status status,
            Kind kind,
            UUID exerciseId,
            ExercisePlan.Unit unit,
            Integer testValue) {}

    public LocalDate today(UUID userId) {
        return dayService.today(zoneOf(userId));
    }

    @Transactional
    public View create(UUID userId, String title, String icon, int habitPoints, int lengthDays, int bonusPoints) {
        if (lengthDays < 2 || lengthDays > 365) {
            throw ApiException.outOfRange("lengthDays", "A challenge lasts between 2 and 365 days.");
        }
        if (bonusPoints < 0 || bonusPoints > 10000) {
            throw ApiException.outOfRange("bonusPoints", "The bonus must be between 0 and 10,000 points.");
        }
        LocalDate today = today(userId);
        Habit habit = habits.create(
                userId, title, icon, habitPoints, HabitType.NORMAL, 0, null, null, ScheduleDays.EVERY_DAY, today);
        // The habit is a JPA entity; write it now so the challenge row below can point at it.
        entityManager.flush();
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update(
                "INSERT INTO challenge (id, user_id, habit_id, title, length_days, bonus_points, started_on, run_start, "
                        + "restarts, status, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 'ACTIVE', ?, ?)",
                id,
                userId,
                habit.getId(),
                title,
                lengthDays,
                bonusPoints,
                Date.valueOf(today),
                Date.valueOf(today),
                now,
                now);
        return view(userId, requireRow(userId, id), today);
    }

    /**
     * Starts a 30-day exercise challenge. Its habit pays nothing and is hidden from the
     * Habits board: a day is ticked only by hitting that day's target here. Finishing pays
     * the EXERCISE_CHALLENGE amount, fixed now so a later change doesn't move the goalposts.
     */
    @Transactional
    public View createExercise(UUID userId, UUID exerciseId) {
        Exercise exercise = exercises.requireVisible(exerciseId, userId);
        ExercisePlan.Unit unit = ExercisePlan.Unit.of(exercise.getMeasure());
        if (unit == null) {
            throw ApiException.outOfRange("exerciseId", "Pick a timed or rep exercise; distance doesn't fit a daily target.");
        }
        LocalDate today = today(userId);
        int bonus = rules.get("EXERCISE_CHALLENGE", userId).getInt("finishPoints");
        String name = exercise.getName().trim();
        String title = (name.length() > 60 ? name.substring(0, 60) : name) + " 30-day challenge";
        Habit habit = habits.create(
                userId, title, "timer", 0, HabitType.NORMAL, 0, null, null, ScheduleDays.EVERY_DAY, today);
        // save() merges, so the managed copy is the one to change.
        habits.requireOwned(habit.getId(), userId).setHidden(true);
        entityManager.flush();
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update(
                "INSERT INTO challenge (id, user_id, habit_id, title, length_days, bonus_points, started_on, run_start, "
                        + "restarts, status, kind, exercise_id, unit, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 'ACTIVE', 'EXERCISE', ?, ?, ?, ?)",
                id, userId, habit.getId(), title, ExercisePlan.LENGTH_DAYS, bonus,
                Date.valueOf(today), Date.valueOf(today), exercise.getId(), unit.name(), now, now);
        return view(userId, requireRow(userId, id), today);
    }

    /**
     * Logs today's hold (seconds) or reps for an exercise challenge. The first log is the
     * max test, which counts as day 1. After that the day counts once the best of the day
     * reaches its target; logging again keeps the best. On an optional rest day it counts
     * the same way.
     */
    @Transactional
    public Attempt logAttempt(UUID userId, UUID id, int value) {
        if (value < 1 || value > 3600) {
            throw ApiException.outOfRange("value", "That looks out of range.");
        }
        LocalDate today = today(userId);
        View v = view(userId, requireRow(userId, id), today);
        if (v.kind() != Kind.EXERCISE || v.status() != Status.ACTIVE) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "This challenge isn't running.");
        }
        Integer previous = attemptValue(id, today);
        int best = previous == null ? value : Math.max(previous, value);
        boolean isTest = v.testValue() == null;
        Integer target = isTest ? null : v.targetToday();
        boolean met = isTest || best >= target;
        Timestamp now = Timestamp.from(Instant.now());
        if (isTest) {
            jdbc.update("UPDATE challenge SET test_value = ?, updated_at = ? WHERE id = ?", best, now, id);
        }
        // Checked first, never insert-and-catch: a failed insert aborts a PostgreSQL transaction.
        if (previous == null) {
            jdbc.update(
                    "INSERT INTO challenge_attempt (id, challenge_id, on_date, day_number, amount, target, met, created_at, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), id, Date.valueOf(today), v.dayNumber(), best, target, met, now, now);
        } else {
            jdbc.update(
                    "UPDATE challenge_attempt SET amount = ?, target = ?, met = ?, updated_at = ? WHERE challenge_id = ? AND on_date = ?",
                    best, target, met, now, id, Date.valueOf(today));
        }
        PointsResult paid = met && !v.doneToday()
                ? habitLogService.log(v.habitId(), userId, today)
                : new PointsResult(List.of(), 0, points.snapshot(userId, zoneOf(userId)).total(), List.of());
        return new Attempt(view(userId, requireRow(userId, id), today), met, paid);
    }

    private Integer attemptValue(UUID challengeId, LocalDate on) {
        List<Integer> found = jdbc.queryForList(
                "SELECT amount FROM challenge_attempt WHERE challenge_id = ? AND on_date = ?", Integer.class, challengeId, Date.valueOf(on));
        return found.isEmpty() ? null : found.get(0);
    }

    /** Active and reached challenges first, then finished ones, newest first. */
    @Transactional
    public List<View> list(UUID userId) {
        LocalDate today = today(userId);
        return rows(userId).stream().map(r -> view(userId, r, today)).toList();
    }

    @Transactional
    public Claim claim(UUID userId, UUID id) {
        LocalDate today = today(userId);
        View v = view(userId, requireRow(userId, id), today);
        if (v.status() != Status.REACHED) {
            throw new ApiException(
                    ErrorCode.CONFLICT, HttpStatus.CONFLICT, "This challenge isn't finished yet, or was already claimed.");
        }
        jdbc.update(
                "UPDATE challenge SET status = 'COMPLETED', claimed_at = ?, updated_at = ? WHERE id = ?",
                Timestamp.from(Instant.now()),
                Timestamp.from(Instant.now()),
                id);
        PointsResult paid = v.bonusPoints() <= 0
                ? new PointsResult(List.of(), 0, points.snapshot(userId, zoneOf(userId)).total(), List.of())
                : points.award(new AwardCommand(
                        userId,
                        today,
                        PointsCategory.GOAL,
                        "CHALLENGE_COMPLETE",
                        v.bonusPoints(),
                        SOURCE_TYPE,
                        id,
                        "Challenge: " + v.title() + " (" + v.lengthDays() + " days)",
                        "challenge-complete:" + id));
        return new Claim(view(userId, requireRow(userId, id), today), paid);
    }

    /** Ends a challenge early. Its habit stays, with its history; points earned are kept. */
    @Transactional
    public View abandon(UUID userId, UUID id) {
        Row row = requireRow(userId, id);
        if (row.status() == Status.ACTIVE || row.status() == Status.REACHED) {
            jdbc.update("UPDATE challenge SET status = 'ABANDONED', updated_at = ? WHERE id = ?", Timestamp.from(Instant.now()), id);
        }
        return view(userId, requireRow(userId, id), today(userId));
    }

    /** Settles an active challenge against today (restart on a missed day, freeze on reaching it), then describes it. */
    private View view(UUID userId, Row row, LocalDate today) {
        Set<LocalDate> done = habitLogs.findAllByHabitIdAndOccurredOnGreaterThanEqualOrderByOccurredOnAsc(row.habitId(), row.startedOn())
                .stream()
                .filter(l -> l.getState() == HabitLogState.DONE)
                .map(HabitLog::getOccurredOn)
                .collect(Collectors.toSet());

        Row current = row;
        int dayNumber;
        int inARow;
        if (row.status() == Status.ACTIVE) {
            Set<LocalDate> frozen = frozenDays.forHabit(row.habitId());
            int restEvery = row.kind() == Kind.EXERCISE ? ExercisePlan.REST_EVERY : 0;
            ChallengeRun.Settled s = ChallengeRun.settle(row.runStart(), today, done, frozen, restEvery);
            if (!frozen.isEmpty()) {
                // A freeze bought for yesterday after the run already restarted on it:
                // walking again from the first day puts the run back where it was.
                ChallengeRun.Settled whole = ChallengeRun.settle(row.startedOn(), today, done, frozen, restEvery);
                if (whole.runStart().isBefore(row.runStart())) {
                    jdbc.update(
                            "UPDATE challenge SET run_start = ?, restarts = GREATEST(restarts - 1, 0), updated_at = ? WHERE id = ?",
                            Date.valueOf(whole.runStart()),
                            Timestamp.from(Instant.now()),
                            row.id());
                    row = new Row(row.id(), row.habitId(), row.title(), row.lengthDays(), row.bonusPoints(),
                            row.startedOn(), whole.runStart(), Math.max(row.restarts() - 1, 0), row.status(),
                            row.kind(), row.exerciseId(), row.unit(), row.testValue());
                    s = whole;
                }
            }
            if (s.restarted() && s.runStart().isAfter(row.runStart())) {
                jdbc.update(
                        "UPDATE challenge SET run_start = ?, restarts = restarts + 1, updated_at = ? WHERE id = ?",
                        Date.valueOf(s.runStart()),
                        Timestamp.from(Instant.now()),
                        row.id());
            }
            Status status = Status.ACTIVE;
            if (s.doneInARow() >= row.lengthDays()) {
                status = Status.REACHED;
                jdbc.update(
                        "UPDATE challenge SET status = 'REACHED', reached_on = ?, updated_at = ? WHERE id = ?",
                        Date.valueOf(today),
                        Timestamp.from(Instant.now()),
                        row.id());
            }
            current = new Row(row.id(), row.habitId(), row.title(), row.lengthDays(), row.bonusPoints(), row.startedOn(),
                    s.runStart(), row.restarts() + (s.runStart().isAfter(row.runStart()) ? 1 : 0), status,
                    row.kind(), row.exerciseId(), row.unit(), row.testValue());
            dayNumber = Math.min(s.dayNumber(), row.lengthDays());
            inARow = Math.min(s.doneInARow(), row.lengthDays());
        } else {
            // Reached, completed or abandoned: the run is frozen where it stopped.
            inARow = row.status() == Status.ABANDONED ? 0 : row.lengthDays();
            dayNumber = row.status() == Status.ABANDONED ? 0 : row.lengthDays();
        }
        String icon = habits.requireOwned(row.habitId(), userId).getIcon();
        boolean exercise = current.kind() == Kind.EXERCISE;
        boolean live = current.status() == Status.ACTIVE;
        boolean restToday = exercise && live && current.testValue() != null && ExercisePlan.isRest(dayNumber);
        Integer target = exercise && live && current.testValue() != null
                ? ExercisePlan.target(current.unit(), current.testValue(), dayNumber)
                : null;
        Integer todayValue = exercise ? attemptValue(current.id(), today) : null;
        return new View(
                current.id(),
                current.habitId(),
                current.title(),
                icon,
                current.lengthDays(),
                current.bonusPoints(),
                current.startedOn(),
                current.runStart(),
                current.restarts(),
                current.status(),
                dayNumber,
                inARow,
                done.contains(today),
                current.kind(),
                current.exerciseId(),
                current.unit(),
                current.testValue(),
                target,
                restToday,
                todayValue);
    }

    private List<Row> rows(UUID userId) {
        return jdbc.query(
                "SELECT id, habit_id, title, length_days, bonus_points, started_on, run_start, restarts, status, kind, exercise_id, "
                        + "unit, test_value FROM challenge "
                        + "WHERE user_id = ? ORDER BY CASE status WHEN 'REACHED' THEN 0 WHEN 'ACTIVE' THEN 1 ELSE 2 END, created_at DESC",
                (rs, i) -> new Row(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        rs.getInt(4),
                        rs.getInt(5),
                        rs.getDate(6).toLocalDate(),
                        rs.getDate(7).toLocalDate(),
                        rs.getInt(8),
                        Status.valueOf(rs.getString(9)),
                        Kind.valueOf(rs.getString(10)),
                        rs.getObject(11, UUID.class),
                        rs.getString(12) == null ? null : ExercisePlan.Unit.valueOf(rs.getString(12)),
                        (Integer) rs.getObject(13)),
                userId);
    }

    private Row requireRow(UUID userId, UUID id) {
        return rows(userId).stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseThrow(() -> ApiException.notFound("That challenge"));
    }

    private ZoneId zoneOf(UUID userId) {
        return dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
    }
}
