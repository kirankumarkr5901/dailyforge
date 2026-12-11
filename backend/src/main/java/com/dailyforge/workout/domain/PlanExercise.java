package com.dailyforge.workout.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One exercise's placement in a plan, on one day. {@code dayIndex} 0 is the Extras
 * bucket (spec §8.2). An elite exercise (spec §8.2) placed on several days is several
 * rows sharing the same {@code exerciseId} — the log it produces is still keyed by
 * {@code (user, exercise, date)}, not by which of those rows it came from.
 */
@Entity
@Table(name = "plan_exercise")
public class PlanExercise {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "plan_id", nullable = false)
    private UUID planId;

    @Column(name = "exercise_id", nullable = false)
    private UUID exerciseId;

    @Column(name = "day_index", nullable = false)
    private int dayIndex;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "target_sets")
    private Integer targetSets;

    /** The low end of the rep range, or the only number when there is no range. */
    @Column(name = "target_reps")
    private Integer targetReps;

    /** The top of the rep range; null for a single target number. */
    @Column(name = "target_reps_max")
    private Integer targetRepsMax;

    @Column(name = "notes", length = 200)
    private String notes;

    /** Rest between sets for this exercise; null means the user's default rest. */
    @Column(name = "rest_seconds")
    private Integer restSeconds;

    /** Two plan rows of one day sharing a key are a superset. */
    @Column(name = "superset_key")
    private UUID supersetKey;

    /** Stand-ins by name, closest first ("Swap 1", "Swap 2"); null when unset. */
    @Column(name = "swap_1", length = 80)
    private String swap1;

    @Column(name = "swap_2", length = 80)
    private String swap2;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PlanExercise() {
        // for JPA
    }

    public static PlanExercise create(
            UUID planId, UUID exerciseId, int dayIndex, int sortOrder, Integer targetSets, Integer targetReps, String notes) {
        PlanExercise pe = new PlanExercise();
        pe.id = UUID.randomUUID();
        pe.planId = planId;
        pe.exerciseId = exerciseId;
        pe.dayIndex = dayIndex;
        pe.sortOrder = sortOrder;
        pe.targetSets = targetSets;
        pe.targetReps = targetReps;
        pe.notes = notes;
        return pe;
    }

    public void moveTo(int dayIndex, int sortOrder) {
        this.dayIndex = dayIndex;
        this.sortOrder = sortOrder;
    }

    public void updateSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public void updateTargets(Integer targetSets, Integer targetReps, String notes) {
        this.targetSets = targetSets;
        this.targetReps = targetReps;
        this.notes = notes;
    }

    public void updateRestSeconds(Integer restSeconds) {
        this.restSeconds = restSeconds;
    }

    public void updateTargetRepsMax(Integer targetRepsMax) {
        this.targetRepsMax = targetRepsMax;
    }

    /** The number every set has to reach before going up in weight: the top of the range. */
    public Integer repsToProgress() {
        return targetRepsMax != null ? targetRepsMax : targetReps;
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

    public UUID getPlanId() {
        return planId;
    }

    public UUID getExerciseId() {
        return exerciseId;
    }

    public int getDayIndex() {
        return dayIndex;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public Integer getTargetSets() {
        return targetSets;
    }

    public Integer getTargetReps() {
        return targetReps;
    }

    public String getNotes() {
        return notes;
    }

    public Integer getRestSeconds() {
        return restSeconds;
    }

    public UUID getSupersetKey() {
        return supersetKey;
    }

    public void setSupersetKey(UUID supersetKey) {
        this.supersetKey = supersetKey;
    }

    public Integer getTargetRepsMax() {
        return targetRepsMax;
    }

    /** Up to two names, closest match first. */
    public List<String> getSwaps() {
        List<String> out = new java.util.ArrayList<>();
        if (swap1 != null) {
            out.add(swap1);
        }
        if (swap2 != null) {
            out.add(swap2);
        }
        return out;
    }

    /** Trimmed, blanks and repeats dropped, the first two kept. */
    public void setSwaps(List<String> names) {
        List<String> clean = new java.util.ArrayList<>();
        for (String n : names == null ? List.<String>of() : names) {
            String t = n == null ? "" : n.trim();
            if (!t.isEmpty() && clean.stream().noneMatch(c -> c.equalsIgnoreCase(t))) {
                clean.add(t.length() > 80 ? t.substring(0, 80).trim() : t);
            }
        }
        this.swap1 = clean.size() > 0 ? clean.get(0) : null;
        this.swap2 = clean.size() > 1 ? clean.get(1) : null;
    }
}
