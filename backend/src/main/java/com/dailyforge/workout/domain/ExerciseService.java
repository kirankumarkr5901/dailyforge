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
        return create(userId, name, kind, equipment, muscleGroups, secondaryMuscles, elite, measure, null);
    }

    /** {@code type} null is guessed from the name, kind and unit. */
    @Transactional
    public Exercise create(
            UUID userId,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            boolean elite,
            ExerciseMeasure measure,
            ExerciseType type) {
        Exercise exercise = Exercise.create(userId, name, kind, equipment, muscleGroups,
                secondaryMuscles == null ? List.of() : secondaryMuscles, elite);
        exercise.setMeasure(measure);
        exercise.setType(type);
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
        return update(id, userId, name, kind, equipment, muscleGroups, secondaryMuscles, elite, measure, null);
    }

    /** {@code type} null keeps the tag as it is. */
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
            ExerciseMeasure measure,
            ExerciseType type) {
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
        if (type != null) {
            exercise.setType(type);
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

    /** The exercise's name, archived or not; null if there is none. */
    @Transactional(readOnly = true)
    public String findName(UUID id) {
        return exercises.findById(id).map(Exercise::getName).orElse(null);
    }

    /**
     * The exercise a swap names: the user's own of that name, else the shared one, else a new
     * one of theirs that works like {@code likeId} (same kind, unit and muscles; equipment
     * from the name when it says, e.g. "Dumbbell RDL", otherwise the original's).
     */
    @Transactional
    public Exercise resolveLike(UUID userId, String name, UUID likeId) {
        String n = Exercise.normalise(name);
        if (n.isEmpty()) {
            throw ApiException.outOfRange("name", "Name the exercise.");
        }
        Exercise like = requireVisible(likeId, userId);
        List<Exercise> visible = exercises.findAllVisible(userId);
        return visible.stream()
                .filter(e -> e.isOwnedBy(userId) && Exercise.normalise(e.getName()).equals(n))
                .findFirst()
                .or(() -> visible.stream().filter(e -> Exercise.normalise(e.getName()).equals(n)).findFirst())
                .orElseGet(() -> create(userId, name.trim(), like.getKind(), equipmentFor(n, like.getEquipment()),
                        like.getMuscleGroups(), like.getSecondaryMuscles(), false, like.getMeasure()));
    }

    static Equipment equipmentFor(String name, Equipment fallback) {
        if (name.contains("dumbbell")) {
            return Equipment.DUMBBELL;
        }
        if (name.contains("cable") || name.contains("rope")) {
            return Equipment.CABLE;
        }
        if (name.contains("smith") || name.contains("machine") || name.contains("hack") || name.contains("t-bar")
                || name.contains("pulldown") || name.contains("leg press")) {
            return Equipment.MACHINE;
        }
        if (name.contains("barbell") || name.contains("ez-bar") || name.contains("straight-bar")) {
            return Equipment.BARBELL;
        }
        if (name.contains("band") || name.contains("plank") || name.contains("pull-up") || name.contains("hang")
                || name.contains("crunch") || name.contains("bodyweight")) {
            return Equipment.BODYWEIGHT;
        }
        return fallback;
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
