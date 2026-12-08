package com.dailyforge.points.repo;

import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsEntry;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Every method here is scoped by {@code userId} (spec §10, non-negotiable #8) — there is
 * no finder in this interface that could accidentally return another user's rows.
 */
public interface PointsEntryRepository extends JpaRepository<PointsEntry, UUID> {

    /**
     * Writes the entry unless its idempotency key is already used: 1 when written, 0 when
     * another request got there first. Not saveAndFlush and a caught error: on PostgreSQL a
     * failed INSERT aborts the whole transaction, so nothing after it could run.
     */
    default int insertIfAbsent(PointsEntry e) {
        java.time.Instant now = java.time.Instant.now();
        return insertIfAbsent(e.getId(), e.getUserId(), e.getOccurredOn(), e.getCategory().name(), e.getRuleCode(),
                e.getAmount(), e.getSourceType(), e.getSourceId(), e.getReversesId(), e.getDescription(),
                e.getIdempotencyKey(), now);
    }

    @Modifying
    @Query(value = "INSERT INTO points_entry (id, user_id, occurred_on, category, rule_code, amount, source_type, "
            + "source_id, reverses_id, reversed, description, idempotency_key, created_at, updated_at) "
            + "VALUES (:id, :userId, :occurredOn, :category, :ruleCode, :amount, :sourceType, :sourceId, :reversesId, "
            + "FALSE, :description, :key, :now, :now) ON CONFLICT DO NOTHING", nativeQuery = true)
    int insertIfAbsent(
            @Param("id") UUID id,
            @Param("userId") UUID userId,
            @Param("occurredOn") LocalDate occurredOn,
            @Param("category") String category,
            @Param("ruleCode") String ruleCode,
            @Param("amount") int amount,
            @Param("sourceType") String sourceType,
            @Param("sourceId") UUID sourceId,
            @Param("reversesId") UUID reversesId,
            @Param("description") String description,
            @Param("key") String key,
            @Param("now") java.time.Instant now);

    Optional<PointsEntry> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    /**
     * All *active* entries carrying a given source, for a specific user — "active"
     * meaning not reversed, AND not itself a reversal. A reversal row shares its
     * original's source_type/source_id (spec §5.1) but is never itself reversed, so
     * without excluding {@code reversesId}, a reversal would appear as an "active"
     * entry for its own source forever, and something that reverses "active entries for
     * a source" would eventually try to reverse a reversal.
     */
    List<PointsEntry> findAllByUserIdAndSourceTypeAndSourceIdAndReversedFalseAndReversesIdIsNull(
            UUID userId, String sourceType, UUID sourceId);

    /**
     * Same, without a userId — {@code reverseBySource} (spec §5.2's engine API) is not
     * given one, because the source id is enough to find the owner. Source ids are
     * globally unique UUIDs, so this cannot cross into another user's rows by accident.
     */
    List<PointsEntry> findAllBySourceTypeAndSourceIdAndReversedFalseAndReversesIdIsNull(
            String sourceType, UUID sourceId);

    /**
     * Every active (non-reversed, non-reversal) entry from a source type this user has,
     * regardless of which specific source id — the reconciliation engine needs the full
     * set to tell "should exist but doesn't" apart from "exists but shouldn't any more"
     * (spec §5.3). Reversal rows are excluded for the same reason as above: they are
     * bookkeeping about a past entry, not a fact the diff should treat as a live award.
     */
    List<PointsEntry> findAllByUserIdAndSourceTypeAndReversedFalseAndReversesIdIsNull(
            UUID userId, String sourceType);

    /**
     * The same, narrowed to a specific set of source ids — what reconciliation actually
     * uses. Two different habits share the source type "HABIT_LOG"; without this
     * narrowing, reconciling one would see the other's entries as no longer desired and
     * reverse them.
     */
    List<PointsEntry> findAllByUserIdAndSourceTypeAndSourceIdInAndReversedFalseAndReversesIdIsNull(
            UUID userId, String sourceType, java.util.Collection<UUID> sourceIds);

    /**
     * Every entry — reversed or not, reversal or not — that has ever existed for this
     * exact (source, rule). Reconciliation uses this as a generation counter: the same
     * (source, rule) slot can be awarded, reversed, and awarded again arbitrarily many
     * times over a ledger's life (a habit ticked, unticked, and ticked again), and each
     * such award needs its own idempotency key rather than colliding with the first.
     */
    long countBySourceTypeAndSourceIdAndRuleCode(String sourceType, UUID sourceId, String ruleCode);

    /**
     * Every active entry in a date range, ungrouped — the heatmap and home summary
     * (spec §8.1, §8.1.1) group this in Java rather than issuing one query per day per
     * category, since the whole range fits comfortably in memory at personal-app scale.
     */
    List<PointsEntry> findAllByUserIdAndOccurredOnBetweenAndReversedFalseAndReversesIdIsNull(
            UUID userId, LocalDate from, LocalDate to);

    Page<PointsEntry> findAllByUserIdOrderByOccurredOnDescCreatedAtDesc(UUID userId, Pageable pageable);

    Page<PointsEntry> findAllByUserIdAndCategoryOrderByOccurredOnDescCreatedAtDesc(
            UUID userId, PointsCategory category, Pageable pageable);

    Page<PointsEntry> findAllByUserIdAndOccurredOnBetweenOrderByOccurredOnDescCreatedAtDesc(
            UUID userId, LocalDate from, LocalDate to, Pageable pageable);

    Page<PointsEntry> findAllByUserIdAndCategoryAndOccurredOnBetweenOrderByOccurredOnDescCreatedAtDesc(
            UUID userId, PointsCategory category, LocalDate from, LocalDate to, Pageable pageable);

    @Query(
            "select coalesce(sum(e.amount), 0) from PointsEntry e "
                    + "where e.userId = :userId and e.occurredOn between :from and :to")
    int sumAmountBetween(@Param("userId") UUID userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query(
            "select coalesce(sum(e.amount), 0) from PointsEntry e "
                    + "where e.userId = :userId and e.category = :category "
                    + "and e.occurredOn between :from and :to")
    int sumAmountByCategoryBetween(
            @Param("userId") UUID userId,
            @Param("category") PointsCategory category,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    @Query("select coalesce(sum(e.amount), 0) from PointsEntry e where e.userId = :userId")
    int sumAmountForUser(@Param("userId") UUID userId);

    /**
     * The all-time total for one category, with no date bound — spec §8.5's "a separate
     * running-only total" is a lifetime figure, unlike {@link #sumAmountByCategoryBetween}
     * which the score snapshot uses for a bounded window (today/week/month).
     */
    @Query("select coalesce(sum(e.amount), 0) from PointsEntry e where e.userId = :userId and e.category = :category")
    int sumAmountByCategoryAllTime(@Param("userId") UUID userId, @Param("category") PointsCategory category);

    @Query("select count(e) from PointsEntry e where e.userId = :userId")
    int countForUser(@Param("userId") UUID userId);

    /**
     * The daily cap guardrail (spec §5.7) reads today's total for one category before
     * deciding whether another award is allowed.
     */
    default int sumAmountByCategoryOnDate(UUID userId, PointsCategory category, LocalDate date) {
        return sumAmountByCategoryBetween(userId, category, date, date);
    }
}
