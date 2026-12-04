package com.dailyforge.body.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One weight log. No points anywhere in this module (spec §8.8). */
@Entity
@Table(name = "body_metric")
public class BodyMetric {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "occurred_on", nullable = false)
    private LocalDate occurredOn;

    @Column(name = "weight_kg", nullable = false, precision = 5, scale = 2)
    private BigDecimal weightKg;

    @Column(name = "height_cm", precision = 5, scale = 1)
    private BigDecimal heightCm;

    @Column(name = "body_fat_pct", precision = 4, scale = 1)
    private BigDecimal bodyFatPct;

    @Column(name = "note", length = 280)
    private String note;

    // Tape measurements, centimetres, all optional (V37, V51; both sides for limbs, V57).
    @Column(name = "neck_cm", precision = 5, scale = 1)
    private BigDecimal neckCm;

    @Column(name = "shoulders_cm", precision = 5, scale = 1)
    private BigDecimal shouldersCm;

    @Column(name = "chest_cm", precision = 5, scale = 1)
    private BigDecimal chestCm;

    @Column(name = "waist_cm", precision = 5, scale = 1)
    private BigDecimal waistCm;

    @Column(name = "hips_cm", precision = 5, scale = 1)
    private BigDecimal hipsCm;

    @Column(name = "biceps_left_cm", precision = 5, scale = 1)
    private BigDecimal bicepsLeftCm;

    @Column(name = "biceps_right_cm", precision = 5, scale = 1)
    private BigDecimal bicepsRightCm;

    @Column(name = "forearm_left_cm", precision = 5, scale = 1)
    private BigDecimal forearmLeftCm;

    @Column(name = "forearm_right_cm", precision = 5, scale = 1)
    private BigDecimal forearmRightCm;

    @Column(name = "thigh_left_cm", precision = 5, scale = 1)
    private BigDecimal thighLeftCm;

    @Column(name = "thigh_right_cm", precision = 5, scale = 1)
    private BigDecimal thighRightCm;

    @Column(name = "calf_left_cm", precision = 5, scale = 1)
    private BigDecimal calfLeftCm;

    @Column(name = "calf_right_cm", precision = 5, scale = 1)
    private BigDecimal calfRightCm;

    /**
     * Every tape measurement together; any of them may be null. Limbs are measured on
     * both sides (owner request), biceps flexed.
     */
    public record Measurements(
            BigDecimal neckCm,
            BigDecimal shouldersCm,
            BigDecimal chestCm,
            BigDecimal waistCm,
            BigDecimal hipsCm,
            BigDecimal bicepsLeftCm,
            BigDecimal bicepsRightCm,
            BigDecimal forearmLeftCm,
            BigDecimal forearmRightCm,
            BigDecimal thighLeftCm,
            BigDecimal thighRightCm,
            BigDecimal calfLeftCm,
            BigDecimal calfRightCm) {
        public static final Measurements NONE = new Measurements(null, null, null, null, null, null, null, null, null, null, null, null, null);

        /** Each site's name and how to read it, in the order they're shown. */
        public static final java.util.List<java.util.Map.Entry<String, java.util.function.Function<Measurements, BigDecimal>>> SITES =
                java.util.List.of(
                        java.util.Map.entry("Neck", Measurements::neckCm),
                        java.util.Map.entry("Shoulders", Measurements::shouldersCm),
                        java.util.Map.entry("Chest", Measurements::chestCm),
                        java.util.Map.entry("Waist", Measurements::waistCm),
                        java.util.Map.entry("Hips", Measurements::hipsCm),
                        java.util.Map.entry("Biceps, left (flexed)", Measurements::bicepsLeftCm),
                        java.util.Map.entry("Biceps, right (flexed)", Measurements::bicepsRightCm),
                        java.util.Map.entry("Forearm, left", Measurements::forearmLeftCm),
                        java.util.Map.entry("Forearm, right", Measurements::forearmRightCm),
                        java.util.Map.entry("Thigh, left", Measurements::thighLeftCm),
                        java.util.Map.entry("Thigh, right", Measurements::thighRightCm),
                        java.util.Map.entry("Calf, left", Measurements::calfLeftCm),
                        java.util.Map.entry("Calf, right", Measurements::calfRightCm));
    }

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BodyMetric() {
        // for JPA
    }

    public static BodyMetric create(
            UUID userId, LocalDate occurredOn, BigDecimal weightKg, BigDecimal heightCm, BigDecimal bodyFatPct, String note) {
        BodyMetric metric = new BodyMetric();
        metric.id = UUID.randomUUID();
        metric.userId = userId;
        metric.occurredOn = occurredOn;
        metric.apply(weightKg, heightCm, bodyFatPct, note);
        return metric;
    }

    /** Only the weight: a scale reading's weight carried over, leaving the day's other figures alone. */
    public void setWeightKg(BigDecimal weightKg) {
        this.weightKg = weightKg;
    }

    public void apply(BigDecimal weightKg, BigDecimal heightCm, BigDecimal bodyFatPct, String note) {
        this.weightKg = weightKg;
        this.heightCm = heightCm;
        this.bodyFatPct = bodyFatPct;
        this.note = note;
    }

    /**
     * Sets the measurements given; a null one keeps what the day already had, so logging
     * the weight again later that day never wipes a waist measured that morning.
     */
    public void applyMeasurements(Measurements m) {
        if (m.neckCm() != null) this.neckCm = m.neckCm();
        if (m.shouldersCm() != null) this.shouldersCm = m.shouldersCm();
        if (m.chestCm() != null) this.chestCm = m.chestCm();
        if (m.waistCm() != null) this.waistCm = m.waistCm();
        if (m.hipsCm() != null) this.hipsCm = m.hipsCm();
        if (m.bicepsLeftCm() != null) this.bicepsLeftCm = m.bicepsLeftCm();
        if (m.bicepsRightCm() != null) this.bicepsRightCm = m.bicepsRightCm();
        if (m.forearmLeftCm() != null) this.forearmLeftCm = m.forearmLeftCm();
        if (m.forearmRightCm() != null) this.forearmRightCm = m.forearmRightCm();
        if (m.thighLeftCm() != null) this.thighLeftCm = m.thighLeftCm();
        if (m.thighRightCm() != null) this.thighRightCm = m.thighRightCm();
        if (m.calfLeftCm() != null) this.calfLeftCm = m.calfLeftCm();
        if (m.calfRightCm() != null) this.calfRightCm = m.calfRightCm();
    }

    public Measurements getMeasurements() {
        return new Measurements(neckCm, shouldersCm, chestCm, waistCm, hipsCm, bicepsLeftCm, bicepsRightCm, forearmLeftCm, forearmRightCm, thighLeftCm, thighRightCm, calfLeftCm, calfRightCm);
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

    public LocalDate getOccurredOn() {
        return occurredOn;
    }

    public BigDecimal getWeightKg() {
        return weightKg;
    }

    public BigDecimal getHeightCm() {
        return heightCm;
    }

    public BigDecimal getBodyFatPct() {
        return bodyFatPct;
    }

    public String getNote() {
        return note;
    }
}
