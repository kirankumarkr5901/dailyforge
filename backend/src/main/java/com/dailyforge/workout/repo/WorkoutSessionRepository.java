package com.dailyforge.workout.repo;

import com.dailyforge.workout.domain.WorkoutSession;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkoutSessionRepository extends JpaRepository<WorkoutSession, UUID> {

    Optional<WorkoutSession> findByUserIdAndOccurredOnAndPlanIdAndDayIndex(
            UUID userId, LocalDate occurredOn, UUID planId, Integer dayIndex);

    Optional<WorkoutSession> findByIdAndUserId(UUID id, UUID userId);

    /** Earlier sessions of the same plan day, latest first: the summary compares with the last one trained. */
    java.util.List<WorkoutSession> findTop5ByUserIdAndPlanIdAndDayIndexAndOccurredOnBeforeOrderByOccurredOnDesc(
            UUID userId, UUID planId, Integer dayIndex, java.time.LocalDate before);
}
