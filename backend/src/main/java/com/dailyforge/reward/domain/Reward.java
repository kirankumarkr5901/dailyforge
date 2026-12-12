package com.dailyforge.reward.domain;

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
import java.util.UUID;

/** Something points can be spent on (spec §8.9). */
@Entity
@Table(name = "reward")
public class Reward {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "cost", nullable = false)
    private int cost;

    @Column(name = "icon", nullable = false, length = 40)
    private String icon;

    @Enumerated(EnumType.STRING)
    @Column(name = "tier", nullable = false, length = 10)
    private RewardTier tier;

    @Column(name = "is_repeatable", nullable = false)
    private boolean repeatable;

    @Column(name = "stock")
    private Integer stock;

    @Column(name = "archived_at")
    private Instant archivedAt;

    /** A real achievement needed as well as the points (points idea 13); null for none. */
    @Column(name = "condition_metric", length = 20)
    private String conditionMetric;

    @Column(name = "condition_target", precision = 8, scale = 2)
    private java.math.BigDecimal conditionTarget;

    /** What the condition is about: a habit or exercise id, or a benchmark test key. */
    @Column(name = "condition_ref", length = 60)
    private String conditionRef;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic-concurrency guard for multi-device editing (see StaleWrite). */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Reward() {
        // for JPA
    }

    public static Reward create(
            UUID userId, String name, int cost, String icon, RewardTier tier, boolean repeatable, Integer stock) {
        Reward reward = new Reward();
        reward.id = UUID.randomUUID();
        reward.userId = userId;
        reward.name = name;
        reward.cost = cost;
        reward.icon = icon;
        reward.tier = tier;
        reward.repeatable = repeatable;
        reward.stock = stock;
        return reward;
    }

    /**
     * Edits the definition, never the history (owner feedback: "Rewards also should be
     * editable"). Past redemptions keep the cost they were actually charged — that is a
     * ledger fact, and the ledger is append-only (non-negotiable #2) — so changing the
     * price here only ever affects the next redemption, not one already made.
     */
    public void update(String name, int cost, String icon, RewardTier tier, boolean repeatable, Integer stock) {
        this.name = name;
        this.cost = cost;
        this.icon = icon;
        this.tier = tier;
        this.repeatable = repeatable;
        this.stock = stock;
    }

    public void setCondition(String metric, java.math.BigDecimal target, String ref) {
        this.conditionMetric = metric;
        this.conditionTarget = metric == null ? null : target;
        this.conditionRef = metric == null ? null : ref;
    }

    public String getConditionMetric() {
        return conditionMetric;
    }

    public java.math.BigDecimal getConditionTarget() {
        return conditionTarget;
    }

    public String getConditionRef() {
        return conditionRef;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void archive(Instant when) {
        if (this.archivedAt == null) {
            this.archivedAt = when;
        }
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    /**
     * Whether this reward has a limit at all. Null stock means unlimited; a number is
     * an allowance <em>per period</em>, not a pool that drains once — how much of it is
     * left right now is derived from the redemptions inside the current period, which
     * is RewardService's job because only it knows the user's time zone.
     */
    public boolean hasStockLimit() {
        return stock != null;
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

    public String getName() {
        return name;
    }

    public int getCost() {
        return cost;
    }

    public String getIcon() {
        return icon;
    }

    public RewardTier getTier() {
        return tier;
    }

    public boolean isRepeatable() {
        return repeatable;
    }

    public Integer getStock() {
        return stock;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }
    public long getVersion() {
        return version;
    }

}
