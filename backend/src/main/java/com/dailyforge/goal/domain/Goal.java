package com.dailyforge.goal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One goal (spec §8.6). See the migration's own note on why the target lives on this row directly. */
@Entity
@Table(name = "goal")
public class Goal {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "title", nullable = false, length = 120)
    private String title;

    @Column(name = "description", length = 500)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private GoalKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "period_type", nullable = false, length = 20)
    private GoalPeriodType periodType;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "reward_points", nullable = false)
    private int rewardPoints;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private GoalStatus status;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "habit_id")
    private UUID habitId;

    @Column(name = "exercise_id")
    private UUID exerciseId;

    @Column(name = "target_value", precision = 10, scale = 2)
    private BigDecimal targetValue;

    @Column(name = "current_value", nullable = false, precision = 10, scale = 2)
    private BigDecimal currentValue = BigDecimal.ZERO;

    /** A weight goal's weight when it was set: a target below it means losing. */
    @Column(name = "start_value", precision = 10, scale = 2)
    private BigDecimal startValue;

    /** The day a habit goal's streak reached its target. Once set it stays claimable. */
    @Column(name = "reached_on")
    private LocalDate reachedOn;

    /** What a custom goal counts ("books"); null for a plain done/not-done goal. */
    @Column(name = "unit", length = 20)
    private String unit;

    /** Which days a NUTRITION_DAYS goal counts. */
    @Enumerated(EnumType.STRING)
    @Column(name = "nutrition_metric", length = 10)
    private NutritionMetric nutritionMetric;

    /** What missing the deadline costs, fixed when the goal is made (points idea 17). */
    @Column(name = "miss_penalty", nullable = false)
    private int missPenalty;

    /** The day the "ends soon" push went out. */
    @Column(name = "nudged_on")
    private LocalDate nudgedOn;

    /** Why this goal matters, in the user's own words; shown when they fall behind. */
    @Column(name = "why", length = 200)
    private String why;

    /** The day it was finished, or the deadline it missed. */
    @Column(name = "ended_on")
    private LocalDate endedOn;

    /** Whether the full-screen ending has been shown. */
    @Column(name = "ending_seen", nullable = false)
    private boolean endingSeen;

    @Enumerated(EnumType.STRING)
    @Column(name = "miss_reason", length = 20)
    private MissReason missReason;

    /** One of the (up to three) goals for a whole year, with quarterly checkpoints. */
    @Column(name = "year_goal", nullable = false)
    private boolean yearGoal;

    public enum MissReason {
        TOO_BIG,
        NO_TIME,
        INJURY,
        LOST_INTEREST
    }

    public enum NutritionMetric {
        PROTEIN,
        CALORIES
    }

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Goal() {
        // for JPA
    }

    public static Goal create(
            UUID userId,
            String title,
            String description,
            GoalKind kind,
            GoalPeriodType periodType,
            LocalDate startDate,
            LocalDate endDate,
            int rewardPoints,
            UUID habitId,
            UUID exerciseId,
            BigDecimal targetValue) {
        Goal goal = new Goal();
        goal.id = UUID.randomUUID();
        goal.userId = userId;
        goal.title = title;
        goal.description = description;
        goal.kind = kind;
        goal.periodType = periodType;
        goal.startDate = startDate;
        goal.endDate = endDate;
        goal.rewardPoints = rewardPoints;
        goal.status = GoalStatus.ACTIVE;
        goal.habitId = habitId;
        goal.exerciseId = exerciseId;
        goal.targetValue = targetValue;
        goal.currentValue = BigDecimal.ZERO;
        return goal;
    }

    public void updateProgress(BigDecimal currentValue) {
        this.currentValue = currentValue;
    }

    /**
     * The fields a goal can change without becoming a different goal: what it is called,
     * when it ends, what it pays, and how much counts as done. Kind, period, start date
     * and what it measures are fixed — changing what a goal counts halfway through would
     * mean its progress so far was measuring something else.
     *
     * Every argument is optional: a PATCH changes only what it names.
     */
    public void update(String title, String description, LocalDate endDate, Integer rewardPoints, BigDecimal targetValue) {
        if (title != null) this.title = title;
        if (description != null) this.description = description;
        if (endDate != null) this.endDate = endDate;
        if (rewardPoints != null) this.rewardPoints = rewardPoints;
        if (targetValue != null) {
            if (kind == GoalKind.HABIT_ADHERENCE && targetValue.compareTo(this.targetValue) != 0) {
                this.reachedOn = null; // a new streak length is reached afresh
            }
            this.targetValue = targetValue;
        }
    }

    public void complete(Instant when, LocalDate day) {
        this.status = GoalStatus.COMPLETED;
        this.completedAt = when;
        this.endedOn = day;
    }

    private void clearEnding() {
        this.endedOn = null;
        this.endingSeen = false;
        this.missReason = null;
    }

    /** The ending was shown; a missed goal may say what got in the way. */
    public void seeEnding(MissReason reason) {
        this.endingSeen = true;
        if (reason != null && status == GoalStatus.FAILED) {
            this.missReason = reason;
        }
    }

    /** Blank clears it. */
    public void setWhy(String why) {
        this.why = why == null || why.isBlank() ? null : why.trim();
    }

    public void markYearGoal() {
        this.yearGoal = true;
    }

    /** A goal set ahead for next year counts nothing until its first day. */
    public boolean notStarted(LocalDate today) {
        return today.isBefore(startDate);
    }

    public String getWhy() {
        return why;
    }

    public LocalDate getEndedOn() {
        return endedOn;
    }

    public boolean isEndingSeen() {
        return endingSeen;
    }

    public MissReason getMissReason() {
        return missReason;
    }

    public boolean isYearGoal() {
        return yearGoal;
    }

    public void reopen() {
        this.status = GoalStatus.ACTIVE;
        this.completedAt = null;
        clearEnding();
    }

    public int getMissPenalty() {
        return missPenalty;
    }

    public void setMissPenalty(int missPenalty) {
        this.missPenalty = Math.max(0, missPenalty);
    }

    public void fail() {
        this.status = GoalStatus.FAILED;
        this.endedOn = endDate;
    }

    public void archive() {
        this.status = GoalStatus.ARCHIVED;
    }

    /** Brings a hidden goal back with the status it would have had. */
    public void unarchive(GoalStatus status) {
        this.status = status;
    }

    public void extend(LocalDate newEndDate) {
        this.status = GoalStatus.ACTIVE;
        this.endDate = newEndDate;
        clearEnding();
    }

    /** Sets what only some kinds have; called once, right after {@link #create}. */
    public void setExtras(BigDecimal startValue, String unit, NutritionMetric nutritionMetric) {
        this.startValue = startValue;
        this.unit = unit;
        this.nutritionMetric = nutritionMetric;
    }

    /** A weight goal set below the weight it started from: done when the weight comes down to it. */
    public boolean lowering() {
        return kind == GoalKind.BODY_METRIC && startValue != null && targetValue != null && targetValue.compareTo(startValue) < 0;
    }

    public boolean isComplete() {
        if (kind == GoalKind.HABIT_ADHERENCE) {
            return reachedOn != null;
        }
        if (targetValue == null) {
            return false;
        }
        if (lowering()) {
            return currentValue.signum() > 0 && currentValue.compareTo(targetValue) <= 0;
        }
        return currentValue.compareTo(targetValue) >= 0;
    }

    /** How far along, 0 to 1. Weight and lift goals measure from where they started. */
    public double progressFraction() {
        if (status == GoalStatus.COMPLETED || isComplete()) {
            return 1.0;
        }
        if (targetValue == null || targetValue.signum() <= 0) {
            return 0.0;
        }
        double current = currentValue.doubleValue();
        double target = targetValue.doubleValue();
        double fraction;
        if (kind == GoalKind.BODY_METRIC && startValue != null) {
            double start = startValue.doubleValue();
            fraction = current <= 0 || target == start ? 0 : (current - start) / (target - start);
        } else if (kind == GoalKind.EXERCISE_TARGET && startValue != null && startValue.compareTo(targetValue) < 0) {
            double start = startValue.doubleValue();
            fraction = (current - start) / (target - start);
        } else {
            fraction = current / target;
        }
        return Math.max(0, Math.min(1, fraction));
    }

    /** Days left counting today: 1 on the last day, 0 or less once it has ended. Null without an end. */
    public Integer daysLeft(LocalDate today) {
        return endDate == null ? null : (int) (endDate.toEpochDay() - today.toEpochDay() + 1);
    }

    /**
     * Where the goal would be by today at an even pace, or null where pace means nothing:
     * a streak, a best lift, a goal without a number or an end, or one already done.
     */
    public BigDecimal expectedValue(LocalDate today) {
        if (status != GoalStatus.ACTIVE || isComplete() || targetValue == null || endDate == null
                || kind == GoalKind.HABIT_ADHERENCE || kind == GoalKind.EXERCISE_TARGET) {
            return null;
        }
        if (kind == GoalKind.BODY_METRIC && startValue == null) {
            return null;
        }
        // Only finished days count: today is still going, so on day one nothing is expected yet.
        long total = endDate.toEpochDay() - startDate.toEpochDay() + 1;
        long elapsed = Math.min(total, Math.max(0, today.toEpochDay() - startDate.toEpochDay()));
        if (total <= 0 || elapsed == 0) {
            return null;
        }
        double share = (double) elapsed / total;
        if (kind == GoalKind.BODY_METRIC) {
            double expected = startValue.doubleValue() + (targetValue.doubleValue() - startValue.doubleValue()) * share;
            return BigDecimal.valueOf(expected).setScale(1, java.math.RoundingMode.HALF_UP);
        }
        double expected = targetValue.doubleValue() * share;
        // Days and custom counts come whole: "2 days behind", not "1.4 days".
        boolean whole = kind == GoalKind.STEP_DAYS || kind == GoalKind.NUTRITION_DAYS || kind == GoalKind.WORKOUT_DAYS
                || kind == GoalKind.CUSTOM;
        return whole
                ? BigDecimal.valueOf(Math.floor(expected))
                : BigDecimal.valueOf(expected).setScale(1, java.math.RoundingMode.HALF_UP);
    }

    public void markReached(LocalDate day) {
        if (reachedOn == null) {
            this.reachedOn = day;
        }
    }

    /** A custom goal's own count, moved by the +/- buttons; never below zero. */
    public void adjust(BigDecimal delta) {
        BigDecimal next = currentValue.add(delta);
        this.currentValue = next.signum() < 0 ? BigDecimal.ZERO : next;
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

    public UUID getUserId() {
        return userId;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public GoalKind getKind() {
        return kind;
    }

    public GoalPeriodType getPeriodType() {
        return periodType;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public int getRewardPoints() {
        return rewardPoints;
    }

    public GoalStatus getStatus() {
        return status;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public UUID getHabitId() {
        return habitId;
    }

    public UUID getExerciseId() {
        return exerciseId;
    }

    public BigDecimal getTargetValue() {
        return targetValue;
    }

    public BigDecimal getCurrentValue() {
        return currentValue;
    }

    public BigDecimal getStartValue() {
        return startValue;
    }

    public LocalDate getReachedOn() {
        return reachedOn;
    }

    public String getUnit() {
        return unit;
    }

    public NutritionMetric getNutritionMetric() {
        return nutritionMetric;
    }

    public LocalDate getNudgedOn() {
        return nudgedOn;
    }
}
