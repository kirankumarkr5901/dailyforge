package com.dailyforge.workout.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.workout.repo.PlanExerciseRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a session's plan day looks like today: the plan's exercises with any one-session
 * swaps applied, and which exercises are paired as supersets (in the plan or for this
 * session only). Everything that asks "what is planned today" (the board, finishing the
 * session, skipping, the set that reaches its target) asks here, so a swap counts the
 * same everywhere.
 */
@Service
public class SessionPlanService {

    /**
     * One planned exercise today. {@code exerciseId} is what is done: the planned one, or
     * its substitute, in which case {@code swappedFrom} is the planned one. Targets come
     * from {@code planExercise} either way.
     */
    public record Slot(PlanExercise planExercise, UUID exerciseId, UUID swappedFrom) {}

    /** An exercise's superset partner today; {@code inPlan} when the pair is kept in the plan. */
    public record Partner(UUID exerciseId, boolean inPlan) {}

    private final PlanExerciseRepository planExercises;
    private final JdbcTemplate jdbc;
    private final com.dailyforge.workout.repo.WorkoutSessionRepository sessions;
    private final com.dailyforge.workout.repo.WorkoutSetRepository sets;
    private final com.dailyforge.workout.repo.WorkoutExerciseCompletionRepository completions;
    private final ExerciseService exercises;

    public SessionPlanService(
            PlanExerciseRepository planExercises,
            JdbcTemplate jdbc,
            com.dailyforge.workout.repo.WorkoutSessionRepository sessions,
            com.dailyforge.workout.repo.WorkoutSetRepository sets,
            com.dailyforge.workout.repo.WorkoutExerciseCompletionRepository completions,
            ExerciseService exercises) {
        this.planExercises = planExercises;
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.sets = sets;
        this.completions = completions;
        this.exercises = exercises;
    }

    // ------------------------------------------------------------ user actions

    @Transactional
    public void swapFor(UUID userId, UUID sessionId, UUID plannedExerciseId, UUID substituteExerciseId) {
        WorkoutSession session = requireOwnedSession(sessionId, userId);
        exercises.requireVisible(substituteExerciseId, userId);
        boolean plannedStarted = started(session, plannedExerciseId);
        boolean onBoard = slots(session).stream().anyMatch(s -> s.exerciseId().equals(substituteExerciseId)
                        || substituteExerciseId.equals(s.swappedFrom()))
                || hasSets(session, substituteExerciseId);
        swap(session, plannedExerciseId, substituteExerciseId, plannedStarted, onBoard);
    }

    /** Takes a swap back; only while the substitute has nothing logged and isn't finished. */
    @Transactional
    public void unswapFor(UUID userId, UUID sessionId, UUID exerciseId) {
        WorkoutSession session = requireOwnedSession(sessionId, userId);
        UUID substitute = slots(session).stream()
                .filter(s -> s.swappedFrom() != null && (s.exerciseId().equals(exerciseId) || s.swappedFrom().equals(exerciseId)))
                .map(Slot::exerciseId)
                .findFirst()
                .orElseThrow(() -> conflict("That exercise isn't swapped today."));
        if (started(session, substitute)) {
            throw conflict("The swapped-in exercise has sets or is finished; it stays for today.");
        }
        unswap(session, exerciseId);
    }

    @Transactional
    public void pairFor(UUID userId, UUID sessionId, UUID first, UUID second) {
        WorkoutSession session = requireOwnedSession(sessionId, userId);
        java.util.Set<UUID> onBoard = new java.util.HashSet<>();
        slots(session).forEach(s -> onBoard.add(s.exerciseId()));
        sets.findAllBySessionIdAndDeletedAtIsNullOrderBySetNumberAsc(sessionId).forEach(s -> onBoard.add(s.getExerciseId()));
        if (!onBoard.contains(first) || !onBoard.contains(second)) {
            throw conflict("Both exercises have to be on today's list.");
        }
        pair(session, first, second);
    }

    @Transactional
    public void unpairFor(UUID userId, UUID sessionId, UUID exerciseId) {
        unpair(requireOwnedSession(sessionId, userId), exerciseId);
    }

    private boolean hasSets(WorkoutSession session, UUID exerciseId) {
        return sets.countBySessionIdAndExerciseIdAndDeletedAtIsNull(session.getId(), exerciseId) > 0;
    }

    private boolean started(WorkoutSession session, UUID exerciseId) {
        return hasSets(session, exerciseId) || completions.findBySessionIdAndExerciseId(session.getId(), exerciseId).isPresent();
    }

    private WorkoutSession requireOwnedSession(UUID sessionId, UUID userId) {
        return sessions.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, HttpStatus.NOT_FOUND, "That session does not exist."));
    }

    static boolean isPlanDay(WorkoutSession session) {
        return session.getPlanId() != null && session.getDayIndex() != null && session.getDayIndex() != 0;
    }

    @Transactional(readOnly = true)
    public List<Slot> slots(WorkoutSession session) {
        if (session.getPlanId() == null || session.getDayIndex() == null) {
            return List.of();
        }
        Map<UUID, UUID> swaps = swaps(session.getId());
        return planExercises.findAllByPlanIdAndDayIndexOrderBySortOrderAsc(session.getPlanId(), session.getDayIndex()).stream()
                .map(pe -> {
                    UUID sub = swaps.get(pe.getExerciseId());
                    return sub == null ? new Slot(pe, pe.getExerciseId(), null) : new Slot(pe, sub, pe.getExerciseId());
                })
                .toList();
    }

    /** planned exercise id -> substitute exercise id. */
    private Map<UUID, UUID> swaps(UUID sessionId) {
        Map<UUID, UUID> out = new HashMap<>();
        jdbc.query("SELECT planned_exercise_id, substitute_exercise_id FROM workout_session_swap WHERE session_id = ?",
                rs -> {
                    out.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class));
                },
                sessionId);
        return out;
    }

    /** Each exercise's superset partner today, both ways round. */
    @Transactional(readOnly = true)
    public Map<UUID, Partner> partners(WorkoutSession session) {
        Map<UUID, Partner> out = new HashMap<>();
        Map<UUID, UUID> byKey = new HashMap<>();
        for (Slot slot : slots(session)) {
            UUID key = slot.planExercise().getSupersetKey();
            if (key == null) continue;
            UUID other = byKey.putIfAbsent(key, slot.exerciseId());
            if (other != null) {
                out.put(other, new Partner(slot.exerciseId(), true));
                out.put(slot.exerciseId(), new Partner(other, true));
            }
        }
        jdbc.query("SELECT first_exercise_id, second_exercise_id FROM workout_session_superset WHERE session_id = ?",
                rs -> {
                    UUID a = rs.getObject(1, UUID.class);
                    UUID b = rs.getObject(2, UUID.class);
                    out.put(a, new Partner(b, false));
                    out.put(b, new Partner(a, false));
                },
                session.getId());
        return out;
    }

    /** Replaces a planned exercise with another for this session only. */
    @Transactional
    public void swap(WorkoutSession session, UUID plannedExerciseId, UUID substituteExerciseId, boolean plannedStarted, boolean substituteOnBoard) {
        if (!isPlanDay(session)) {
            throw conflict("Only an exercise of a plan day can be swapped.");
        }
        if (plannedExerciseId.equals(substituteExerciseId)) {
            throw conflict("Pick a different exercise.");
        }
        boolean planned = slots(session).stream().anyMatch(s -> s.exerciseId().equals(plannedExerciseId) && s.swappedFrom() == null);
        if (!planned) {
            throw conflict("That exercise isn't on today's plan, or is already swapped.");
        }
        if (plannedStarted) {
            throw conflict("It has sets or is finished already; swap an exercise you haven't started.");
        }
        if (substituteOnBoard) {
            throw conflict("That exercise is already on today's list.");
        }
        // The pair rows are checked above; ON CONFLICT covers a double tap without aborting the transaction.
        jdbc.update("INSERT INTO workout_session_swap (session_id, planned_exercise_id, substitute_exercise_id, created_at) "
                        + "VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
                session.getId(), plannedExerciseId, substituteExerciseId, Timestamp.from(Instant.now()));
        // A today-only pair that held the planned exercise now holds its substitute.
        jdbc.update("UPDATE workout_session_superset SET first_exercise_id = ? WHERE session_id = ? AND first_exercise_id = ?",
                substituteExerciseId, session.getId(), plannedExerciseId);
        jdbc.update("UPDATE workout_session_superset SET second_exercise_id = ? WHERE session_id = ? AND second_exercise_id = ?",
                substituteExerciseId, session.getId(), plannedExerciseId);
    }

    /** Takes a swap back, by either the planned or the substitute exercise. Returns the planned one, or null. */
    @Transactional
    public UUID unswap(WorkoutSession session, UUID exerciseId) {
        List<UUID[]> rows = jdbc.query(
                "SELECT planned_exercise_id, substitute_exercise_id FROM workout_session_swap "
                        + "WHERE session_id = ? AND (planned_exercise_id = ? OR substitute_exercise_id = ?)",
                (rs, i) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)},
                session.getId(), exerciseId, exerciseId);
        if (rows.isEmpty()) {
            return null;
        }
        UUID planned = rows.get(0)[0];
        UUID substitute = rows.get(0)[1];
        jdbc.update("DELETE FROM workout_session_swap WHERE session_id = ? AND planned_exercise_id = ?", session.getId(), planned);
        jdbc.update("UPDATE workout_session_superset SET first_exercise_id = ? WHERE session_id = ? AND first_exercise_id = ?",
                planned, session.getId(), substitute);
        jdbc.update("UPDATE workout_session_superset SET second_exercise_id = ? WHERE session_id = ? AND second_exercise_id = ?",
                planned, session.getId(), substitute);
        return planned;
    }

    /** Pairs two exercises on today's board for this session only. */
    @Transactional
    public void pair(WorkoutSession session, UUID first, UUID second) {
        if (first.equals(second)) {
            throw conflict("Pick a different exercise to pair with.");
        }
        Map<UUID, Partner> partners = partners(session);
        if (partners.containsKey(first) || partners.containsKey(second)) {
            throw conflict("One of them is already in a superset. Unpair it first.");
        }
        jdbc.update("INSERT INTO workout_session_superset (id, session_id, first_exercise_id, second_exercise_id) VALUES (?, ?, ?, ?) "
                        + "ON CONFLICT DO NOTHING",
                UUID.randomUUID(), session.getId(), first, second);
    }

    /** Removes this session's own pair holding {@code exerciseId}; a plan pair is unpaired in the plan. */
    @Transactional
    public void unpair(WorkoutSession session, UUID exerciseId) {
        jdbc.update("DELETE FROM workout_session_superset WHERE session_id = ? AND (first_exercise_id = ? OR second_exercise_id = ?)",
                session.getId(), exerciseId, exerciseId);
    }

    private static ApiException conflict(String message) {
        return new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, message);
    }
}
