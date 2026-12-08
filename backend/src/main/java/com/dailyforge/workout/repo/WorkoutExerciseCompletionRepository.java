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
}
