package com.dailyforge.workout.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * One exercise, shared across every plan that uses it (spec §6: "Exercises are shared
 * across plans and reusable across future plans"). {@code ownerUserId} is null for the
 * system catalog and set for a user's own custom exercise, visible only to them.
 */
@Entity
@Table(name = "exercise")
public class Exercise {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "owner_user_id")
    private UUID ownerUserId;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "search_name", nullable = false, length = 120)
    private String searchName;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10)
    private ExerciseKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "equipment", nullable = false, length = 12)
    private Equipment equipment;

    /** The main (direct) muscles, comma-joined, as tracked muscle keys (see MainMuscles). */
    @Column(name = "muscle_groups", nullable = false, length = 200)
    private String muscleGroups = "";

    /** The helper (indirect) muscles, comma-joined (V62, owner request). Never counted for sets. */
    @Column(name = "secondary_muscles", nullable = false, length = 200)
    private String secondaryMuscles = "";

    @Column(name = "is_elite", nullable = false)
    private boolean elite;

    /** What a set counts: reps, seconds or metres (V63, owner request). */
    @Enumerated(EnumType.STRING)
    @Column(name = "measure", nullable = false, length = 10)
    private ExerciseMeasure measure = ExerciseMeasure.REPS;

    @Enumerated(EnumType.STRING)
    @Column(name = "exercise_type", nullable = false, length = 12)
    private ExerciseType type = ExerciseType.COMPOUND;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic-concurrency guard for multi-device editing (see StaleWrite). */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Exercise() {
        // for JPA
    }

    public static Exercise create(
            UUID ownerUserId,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            boolean elite) {
        Exercise exercise = new Exercise();
        exercise.id = UUID.randomUUID();
        exercise.ownerUserId = ownerUserId;
        exercise.name = name;
        exercise.searchName = normalise(name);
        exercise.kind = kind;
        exercise.equipment = equipment;
        exercise.muscleGroups = String.join(",", MainMuscles.normalise(muscleGroups));
        exercise.elite = elite;
        exercise.type = ExerciseType.guess(name, kind, ExerciseMeasure.REPS);
        return exercise;
    }

    /** As {@link #create}, with helper muscles too. */
    public static Exercise create(
            UUID ownerUserId,
            String name,
            ExerciseKind kind,
            Equipment equipment,
            List<String> muscleGroups,
            List<String> secondaryMuscles,
            boolean elite) {
        Exercise exercise = create(ownerUserId, name, kind, equipment, muscleGroups, elite);
        exercise.setSecondary(secondaryMuscles);
        return exercise;
    }

    /** Sets the main and helper muscles; a muscle that's main isn't also a helper. */
    public void setMuscles(List<String> primary, List<String> secondary) {
        this.muscleGroups = String.join(",", MainMuscles.normalise(primary));
        setSecondary(secondary);
    }

    private void setSecondary(List<String> secondary) {
        List<String> main = getMuscleGroups();
        this.secondaryMuscles = String.join(",",
                MainMuscles.normalise(secondary).stream().filter(m -> !main.contains(m)).toList());
    }

    public static String normalise(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    public void update(String name, ExerciseKind kind, Equipment equipment, List<String> muscleGroups, boolean elite) {
        this.name = name;
        this.searchName = normalise(name);
        this.kind = kind;
        this.equipment = equipment;
        this.muscleGroups = String.join(",", MainMuscles.normalise(muscleGroups));
        setSecondary(getSecondaryMuscles());
        this.elite = elite;
    }

    public void archive(Instant when) {
        if (this.archivedAt == null) {
            this.archivedAt = when;
        }
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    public boolean isOwnedBy(UUID userId) {
        return ownerUserId != null && ownerUserId.equals(userId);
    }

    public boolean isVisibleTo(UUID userId) {
        return ownerUserId == null || ownerUserId.equals(userId);
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getOwnerUserId() {
        return ownerUserId;
    }

    public String getName() {
        return name;
    }

    public String getSearchName() {
        return searchName;
    }

    public ExerciseKind getKind() {
        return kind;
    }

    public Equipment getEquipment() {
        return equipment;
    }

    /** The main muscles, as tracked keys (older names like "back" are read as their muscle). */
    public List<String> getMuscleGroups() {
        return muscleGroups.isBlank() ? List.of() : MainMuscles.normalise(List.of(muscleGroups.split(",")));
    }

    /** The helper muscles, as tracked keys. */
    public ExerciseMeasure getMeasure() {
        return measure == null ? ExerciseMeasure.REPS : measure;
    }

    public ExerciseType getType() {
        return type;
    }

    /** Null means "guess from the name, kind and unit". */
    public void setType(ExerciseType type) {
        this.type = type != null ? type : ExerciseType.guess(name, kind, measure);
    }

    public void setMeasure(ExerciseMeasure measure) {
        this.measure = measure == null ? ExerciseMeasure.REPS : measure;
    }

    public List<String> getSecondaryMuscles() {
        return secondaryMuscles == null || secondaryMuscles.isBlank()
                ? List.of()
                : MainMuscles.normalise(List.of(secondaryMuscles.split(",")));
    }

    public boolean isElite() {
        return elite;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }
    public long getVersion() {
        return version;
    }

}
