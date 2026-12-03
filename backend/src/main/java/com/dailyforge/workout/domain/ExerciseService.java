package com.dailyforge.workout.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.workout.repo.ExerciseRepository;
import com.dailyforge.workout.repo.WorkoutSetRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The shared exercise catalog (spec §6): a system row (owner null) is visible to
 * everyone, a user's own row only to them. Both live in the same table and the same
 * search, so adding an exercise to a plan never has to care which kind it picked.
 */
@Service
public class ExerciseService {

    private final ExerciseRepository exercises;
    private final WorkoutSetRepository sets;

    public ExerciseService(ExerciseRepository exercises, WorkoutSetRepository sets) {
        this.exercises = exercises;
        this.sets = sets;
    }

    @Transactional(readOnly = true)
    public List<Exercise> search(UUID userId, String query) {
        return query == null || query.isBlank()
                ? exercises.findAllVisible(userId)
                : exercises.search(userId, Exercise.normalise(query));
    }

    @Transactional
    public Exercise create(
            UUID userId, String name, ExerciseKind kind, Equipment equipment, List<String> muscleGroups, boolean elite) {
        return create(userId, name, kind, equipment, muscleGroups, List.of(), elite);
    }

    @Transactional
    public Exercise create(
            UUID userId,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            boolean elite) {
        return create(userId, name, kind, equipment, muscleGroups, secondaryMuscles, elite, null);
    }

    @Transactional
    public Exercise create(
            UUID userId,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            boolean elite,
            ExerciseMeasure measure) {
        Exercise exercise = Exercise.create(userId, name, kind, equipment, muscleGroups,
                secondaryMuscles == null ? List.of() : secondaryMuscles, elite);
        exercise.setMeasure(measure);
        return exercises.save(exercise);
    }

    @Transactional
    public Exercise update(
            UUID id,
            UUID userId,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            Boolean elite) {
        return update(id, userId, name, kind, equipment, muscleGroups, null, elite, null);
    }

    @Transactional
    public Exercise update(
            UUID id,
            UUID userId,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            Boolean elite) {
        return update(id, userId, name, kind, equipment, muscleGroups, secondaryMuscles, elite, null);
    }

    /** {@code secondaryMuscles} null keeps the helpers as they are. */
    @Transactional
    public Exercise update(
            UUID id,
            UUID userId,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            Boolean elite,
            ExerciseMeasure measure) {
        Exercise exercise = requireOwned(id, userId);
        exercise.update(
                name != null ? name : exercise.getName(),
                kind != null ? kind : exercise.getKind(),
                equipment != null ? equipment : exercise.getEquipment(),
                muscleGroups != null ? muscleGroups : exercise.getMuscleGroups(),
                elite != null ? elite : exercise.isElite());
        if (secondaryMuscles != null) {
            exercise.setMuscles(exercise.getMuscleGroups(), secondaryMuscles);
        }
        if (measure != null) {
            exercise.setMeasure(measure);
        }
        return exercises.save(exercise);
    }

    /** Hard-deletes an exercise with no logs; archives (keeps history and PRs) one that has any. */
    @Transactional
    public void deleteOrArchive(UUID id, UUID userId) {
        Exercise exercise = requireOwned(id, userId);
        boolean hasLogs = !sets.findAllForUserAndExercise(userId, id).isEmpty();
        if (hasLogs) {
            exercise.archive(Instant.now());
            exercises.save(exercise);
        } else {
            exercises.delete(exercise);
        }
    }

    public Exercise requireVisible(UUID id, UUID userId) {
        Exercise exercise =
                exercises.findByIdAndArchivedAtIsNull(id).orElseThrow(() -> ApiException.notFound("That exercise"));
        if (!exercise.isVisibleTo(userId)) {
            throw ApiException.forbidden();
        }
        return exercise;
    }

    /** Public so the controller can read the current version for the stale-write check. */
    public Exercise requireOwned(UUID id, UUID userId) {
        Exercise exercise = exercises.findByIdAndArchivedAtIsNull(id).orElseThrow(() -> ApiException.notFound("That exercise"));
        if (!exercise.isOwnedBy(userId)) {
            // A system catalog exercise (owner null) is visible to everyone but owned
            // by no one — nobody may edit or delete it, only add their own instead.
            throw ApiException.forbidden();
        }
        return exercise;
    }
}
