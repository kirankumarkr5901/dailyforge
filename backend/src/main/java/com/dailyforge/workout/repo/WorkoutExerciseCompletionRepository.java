package com.dailyforge.workout.repo;

import com.dailyforge.workout.domain.WorkoutExerciseCompletion;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WorkoutExerciseCompletionRepository extends JpaRepository<WorkoutExerciseCompletion, UUID> {

    List<WorkoutExerciseCompletion> findAllBySessionId(UUID sessionId);

    Optional<WorkoutExerciseCompletion> findBySessionIdAndExerciseId(UUID sessionId, UUID exerciseId);

    void deleteBySessionIdAndExerciseId(UUID sessionId, UUID exerciseId);

    /** Marks it done unless a second tap just did; never an error that aborts the transaction. */
    @Modifying
    @Query(value = "INSERT INTO workout_exercise_completion (id, session_id, exercise_id, completed_at) "
            + "VALUES (:id, :sessionId, :exerciseId, :at) ON CONFLICT DO NOTHING", nativeQuery = true)
    int insertIfAbsent(
            @Param("id") UUID id,
            @Param("sessionId") UUID sessionId,
            @Param("exerciseId") UUID exerciseId,
            @Param("at") java.time.Instant at);

    /** Skips it unless a second tap just did; never an error that aborts the transaction. */
    @Modifying
    @Query(value = "INSERT INTO workout_exercise_completion (id, session_id, exercise_id, completed_at, skipped, skip_reason) "
            + "VALUES (:id, :sessionId, :exerciseId, :at, TRUE, :reason) ON CONFLICT DO NOTHING", nativeQuery = true)
    int insertSkipIfAbsent(
            @Param("id") UUID id,
            @Param("sessionId") UUID sessionId,
            @Param("exerciseId") UUID exerciseId,
            @Param("at") java.time.Instant at,
            @Param("reason") String reason);

    /** A skipped exercise that gets done after all becomes an ordinary completion. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE workout_exercise_completion SET skipped = FALSE, skip_reason = NULL, completed_at = :at "
            + "WHERE session_id = :sessionId AND exercise_id = :exerciseId AND skipped", nativeQuery = true)
    int unskipAsDone(@Param("sessionId") UUID sessionId, @Param("exerciseId") UUID exerciseId, @Param("at") java.time.Instant at);
}
