package com.dailyforge.points.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.points.repo.PointsEntryRepository;
import com.dailyforge.points.repo.UserScoreCacheRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The engine. Every method here runs inside a single transaction that covers both the
 * ledger write and the cache update — the two must never be visible out of step with
 * each other (spec §5.1: "updated in the same transaction").
 */
@Service
public class PointsServiceImpl implements PointsService {

    private static final Logger log = LoggerFactory.getLogger(PointsServiceImpl.class);

    private final PointsEntryRepository entries;
    private final UserScoreCacheRepository caches;
    private final DayService dayService;
    private final PointsRuleConfigService ruleConfigs;
    private final List<ReconciliationCalculator<?>> calculators;

    public PointsServiceImpl(
            PointsEntryRepository entries,
            UserScoreCacheRepository caches,
            DayService dayService,
            PointsRuleConfigService ruleConfigs,
            List<ReconciliationCalculator<?>> calculators) {
        this.entries = entries;
        this.caches = caches;
        this.dayService = dayService;
        this.ruleConfigs = ruleConfigs;
        this.calculators = calculators;
    }

    @Override
    @Transactional
    public PointsResult award(AwardCommand cmd) {
        Optional<PointsEntry> existing = entries.findByUserIdAndIdempotencyKey(cmd.userId(), cmd.idempotencyKey());
        if (existing.isPresent()) {
            return replayOrConflict(existing.get(), cmd);
        }

        int amount = cmd.amount();
        if (amount > 0) {
            Integer room = roomLeft(cmd.userId(), cmd.category(), cmd.occurredOn());
            if (room != null && room == 0) {
                log.info("Nothing awarded to user {} for {}: the day's {} ceiling is full", cmd.userId(), cmd.ruleCode(), cmd.category());
                return nothing(cmd.userId());
            }
            amount = room == null ? amount : Math.min(amount, room);
        }

        PointsEntry entry =
                PointsEntry.create(
                        cmd.userId(),
                        cmd.occurredOn(),
                        cmd.category(),
                        cmd.ruleCode(),
                        amount,
                        cmd.sourceType(),
                        cmd.sourceId(),
                        null,
                        cmd.description(),
                        cmd.idempotencyKey());

        if (entries.insertIfAbsent(entry) == 0) {
            // Two requests carrying the same key arrived together; the loser here is the
            // winner of an idempotent retry, not a failure.
            PointsEntry theWinner = entries.findByUserIdAndIdempotencyKey(cmd.userId(), cmd.idempotencyKey())
                    .orElseThrow(() -> new IllegalStateException("Points entry vanished: " + cmd.idempotencyKey()));
            return replayOrConflict(theWinner, cmd);
        }
        entry = entries.findById(entry.getId()).orElseThrow();

        int newTotal = applyToCache(cmd.userId(), amount);
        log.info(
                "Awarded {} {} to user {} (rule={}, source={}/{})",
                amount,
                cmd.category(),
                cmd.userId(),
                cmd.ruleCode(),
                cmd.sourceType(),
                cmd.sourceId());

        return new PointsResult(
                List.of(entry), amount, newTotal, celebrationsFor(cmd.ruleCode(), amount));
    }

    /** An idempotency key already used. Either a safe replay, or a genuine conflict. */
    private PointsResult replayOrConflict(PointsEntry existing, AwardCommand cmd) {
        boolean matches =
                existing.getUserId().equals(cmd.userId())
                        && existing.getCategory() == cmd.category()
                        && existing.getRuleCode().equals(cmd.ruleCode())
                        && (existing.getAmount() == cmd.amount() || paidUpToTheCeiling(existing, cmd))
                        && existing.getOccurredOn().equals(cmd.occurredOn())
                        && Objects.equals(existing.getSourceType(), cmd.sourceType())
                        && Objects.equals(existing.getSourceId(), cmd.sourceId());

        if (!matches) {
            throw new ApiException(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    HttpStatus.CONFLICT,
                    "That action was already recorded differently. Refresh and try again.");
        }

        int currentTotal = caches.findById(cmd.userId()).map(UserScoreCache::getTotalPoints).orElse(0);
        return new PointsResult(
                List.of(existing), existing.getAmount(), currentTotal, celebrationsFor(existing.getRuleCode(), existing.getAmount()));
    }

    /** The same award, paid short because the day's ceiling was reached. */
    private boolean paidUpToTheCeiling(PointsEntry existing, AwardCommand cmd) {
        return existing.getAmount() > 0 && existing.getAmount() < cmd.amount() && dailyCap(cmd.category()) != null;
    }

    @Override
    @Transactional
    public void reverseBySource(String sourceType, UUID sourceId, String reason) {
        List<PointsEntry> toReverse = entries.findAllBySourceTypeAndSourceIdAndReversedFalseAndReversesIdIsNull(sourceType, sourceId);
        for (PointsEntry original : toReverse) {
            reverseOne(original, reason);
        }
    }

    private PointsResult reverseOne(PointsEntry original, String reason) {
        String key = IdempotencyKeys.forReversal(original.getId());

        // Idempotent on its own terms: this key can only ever exist as the reversal of
        // exactly this entry, so finding it already present means the work is done.
        if (entries.findByUserIdAndIdempotencyKey(original.getUserId(), key).isPresent()) {
            return nothing(original.getUserId());
        }

        PointsEntry reversal =
                PointsEntry.create(
                        original.getUserId(),
                        original.getOccurredOn(),
                        original.getCategory(),
                        original.getRuleCode(),
                        -original.getAmount(),
                        original.getSourceType(),
                        original.getSourceId(),
                        original.getId(),
                        reason,
                        key);

        if (entries.insertIfAbsent(reversal) == 0) {
            return nothing(original.getUserId()); // a concurrent call already wrote this exact reversal
        }
        reversal = entries.findById(reversal.getId()).orElseThrow();

        int newTotal = applyToCache(original.getUserId(), -original.getAmount());
        original.markReversed();
        entries.save(original);

        log.info(
                "Reversed {} {} for user {} ({}: {})",
                original.getAmount(),
                original.getCategory(),
                original.getUserId(),
                original.getRuleCode(),
                reason);

        // A reversal never celebrates — the animation already played once, for the
        // entry being undone.
        return new PointsResult(List.of(reversal), -original.getAmount(), newTotal, List.of());
    }

    @Override
    @Transactional(readOnly = true)
    public PointsResult nothing(UUID userId) {
        return PointsResult.none(caches.findById(userId).map(UserScoreCache::getTotalPoints).orElse(0));
    }

    @Override
    @Transactional
    @SuppressWarnings("unchecked")
    public PointsResult reconcile(UUID userId, ReconcileScope scope) {
        ReconciliationCalculator<ReconcileScope> calculator =
                calculators.stream()
                        .filter(c -> c.scopeType().isInstance(scope))
                        .map(c -> (ReconciliationCalculator<ReconcileScope>) c)
                        .findFirst()
                        .orElse(null);

        if (calculator == null) {
            // No module owns this scope yet (habits arrive at M3, workouts at M4, …).
            // A scope with nothing registered against it is not an error — it is every
            // scope, until its owning module exists.
            log.debug("No reconciliation calculator registered for {}", scope.getClass().getSimpleName());
            return nothing(userId);
        }

        String sourceType = calculator.sourceType();
        List<DesiredEntry> desired = calculator.desiredEntries(scope);
        java.util.Set<UUID> sourceIdsInScope = calculator.sourceIdsInScope(scope);
        // An empty scope has nothing to diff against; some JPA providers reject an
        // empty IN-clause outright, so this is also a correctness guard, not just an
        // optimisation.
        List<PointsEntry> existing =
                sourceIdsInScope.isEmpty()
                        ? List.of()
                        : entries.findAllByUserIdAndSourceTypeAndSourceIdInAndReversedFalseAndReversesIdIsNull(
                                userId, sourceType, sourceIdsInScope);

        Map<ReconcileKey, DesiredEntry> wantedByKey = new java.util.LinkedHashMap<>();
        for (DesiredEntry d : desired) {
            wantedByKey.put(new ReconcileKey(d.sourceId(), d.ruleCode()), d);
        }
        Map<ReconcileKey, DesiredEntry> desiredByKey = withinCeilings(userId, wantedByKey, existing);

        Map<ReconcileKey, PointsEntry> existingByKey = new java.util.HashMap<>();
        for (PointsEntry e : existing) {
            existingByKey.put(new ReconcileKey(e.getSourceId(), e.getRuleCode()), e);
        }

        List<PointsResult> changes = new ArrayList<>();

        // Exists but should not (or should, at a different amount): reverse it.
        for (Map.Entry<ReconcileKey, PointsEntry> entry : existingByKey.entrySet()) {
            DesiredEntry stillWanted = desiredByKey.get(entry.getKey());
            if (stillWanted == null || stillWanted.amount() != entry.getValue().getAmount()) {
                changes.add(reverseOne(entry.getValue(), "Reconciliation: recomputed from current data"));
            }
        }

        // Should exist but doesn't (or existed at a different amount, just reversed above).
        for (Map.Entry<ReconcileKey, DesiredEntry> entry : desiredByKey.entrySet()) {
            PointsEntry already = existingByKey.get(entry.getKey());
            DesiredEntry d = entry.getValue();
            if (already == null || already.getAmount() != d.amount()) {
                // The generation number is what lets this same (source, rule) slot be
                // awarded again after an earlier occasion was reversed, without colliding
                // with that earlier occasion's permanent ledger row.
                long generation = entries.countBySourceTypeAndSourceIdAndRuleCode(d.sourceType(), d.sourceId(), d.ruleCode());
                changes.add(
                        award(
                                new AwardCommand(
                                        userId,
                                        d.occurredOn(),
                                        d.category(),
                                        d.ruleCode(),
                                        d.amount(),
                                        d.sourceType(),
                                        d.sourceId(),
                                        d.description(),
                                        IdempotencyKeys.forReconciledAward(d.sourceType(), d.sourceId(), d.ruleCode(), generation))));
            }
        }

        return changes.isEmpty() ? nothing(userId) : PointsResult.combine(changes);
    }

    private record ReconcileKey(UUID sourceId, String ruleCode) {}

    /**
     * Spec §5.7: a per-category ceiling on how many points a single day can earn. It limits
     * the points, never the logging (owner request 2026-12-22): what is over the ceiling is
     * simply not paid. Reversals and charges never reach it, since it exists to stop earning
     * past a limit, not to obstruct correcting one.
     *
     * @return how much more the category can earn that day; null when it has no ceiling
     */
    private Integer roomLeft(UUID userId, PointsCategory category, LocalDate on) {
        Integer cap = dailyCap(category);
        return cap == null ? null : Math.max(0, cap - entries.sumAmountByCategoryOnDate(userId, category, on));
    }

    private Integer dailyCap(PointsCategory category) {
        RuleConfig dailyCap = ruleConfigs.getSystemDefault("DAILY_CAP");
        return dailyCap.enabled() ? dailyCap.getIntOrNull(category.name()) : null;
    }

    /**
     * What each wanted entry can really be paid under the day's ceiling, handed out in the
     * calculator's own order. Working it out before touching the ledger makes a recompute
     * repeatable: the same data always gives the same amounts, and an entry once paid short
     * is topped up as soon as an edit or a delete leaves room.
     */
    private Map<ReconcileKey, DesiredEntry> withinCeilings(
            UUID userId, Map<ReconcileKey, DesiredEntry> wanted, List<PointsEntry> existing) {
        record Day(PointsCategory category, LocalDate on) {}
        Map<Day, Integer> room = new java.util.HashMap<>();
        Map<ReconcileKey, DesiredEntry> payable = new java.util.LinkedHashMap<>();
        wanted.forEach((key, d) -> {
            Integer cap = dailyCap(d.category());
            if (cap == null) {
                payable.put(key, d);
                return;
            }
            Day day = new Day(d.category(), d.occurredOn());
            int left = room.computeIfAbsent(day, x -> {
                int ours = existing.stream()
                        .filter(e -> e.getCategory() == x.category() && e.getOccurredOn().equals(x.on()))
                        .mapToInt(PointsEntry::getAmount)
                        .sum();
                return cap - (entries.sumAmountByCategoryOnDate(userId, x.category(), x.on()) - ours);
            });
            int amount = d.amount() > 0 ? Math.min(d.amount(), Math.max(0, left)) : d.amount();
            room.put(day, left - amount);
            if (amount != 0 || d.amount() == 0) {
                payable.put(key, new DesiredEntry(
                        d.occurredOn(), d.category(), d.ruleCode(), amount, d.sourceType(), d.sourceId(), d.description()));
            }
        });
        return payable;
    }

    @Override
    @Transactional(readOnly = true)
    public ScoreSnapshot snapshot(UUID userId, ZoneId zone) {
        LocalDate today = dayService.today(zone);
        LocalDate weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate monthStart = today.withDayOfMonth(1);

        int total = caches.findById(userId).map(UserScoreCache::getTotalPoints).orElse(0);
        int todayTotal = entries.sumAmountBetween(userId, today, today);
        int weekTotal = entries.sumAmountBetween(userId, weekStart, today);
        int monthTotal = entries.sumAmountBetween(userId, monthStart, today);

        Map<PointsCategory, Integer> byCategory = new EnumMap<>(PointsCategory.class);
        Map<PointsCategory, Integer> byCategoryToday = new EnumMap<>(PointsCategory.class);
        Map<PointsCategory, Integer> byCategoryWeek = new EnumMap<>(PointsCategory.class);
        for (PointsCategory category : PointsCategory.values()) {
            byCategory.put(category, entries.sumAmountByCategoryBetween(userId, category, monthStart, today));
            byCategoryToday.put(category, entries.sumAmountByCategoryBetween(userId, category, today, today));
            byCategoryWeek.put(category, entries.sumAmountByCategoryBetween(userId, category, weekStart, today));
        }

        return new ScoreSnapshot(total, todayTotal, weekTotal, monthTotal, byCategory, byCategoryToday, byCategoryWeek);
    }

    @Override
    @Transactional
    public void recalculate(UUID userId) {
        UserScoreCache cache = caches.lockForUpdate(userId).orElseGet(() -> UserScoreCache.empty(userId));
        cache.rebuild(entries.sumAmountForUser(userId), entries.countForUser(userId));
        caches.save(cache);
    }

    /** Locks the cache row (creating it on first use) and applies one signed delta. */
    private int applyToCache(UUID userId, int delta) {
        UserScoreCache cache = lockOrCreateCache(userId);
        cache.apply(delta);
        caches.save(cache);
        return cache.getTotalPoints();
    }

    private UserScoreCache lockOrCreateCache(UUID userId) {
        return caches.lockForUpdate(userId)
                .orElseGet(
                        () -> {
                            // A first award for this user; another may be making it at the same
                            // moment, so the insert skips a duplicate rather than failing.
                            caches.createIfAbsent(userId, java.time.Instant.now());
                            return caches.lockForUpdate(userId)
                                    .orElseThrow(() -> new IllegalStateException("Score cache vanished for " + userId));
                        });
    }

    private List<Celebration> celebrationsFor(String ruleCode, int amount) {
        // A negative amount is a penalty or a reversal, and neither should replay a
        // celebration. Zero is deliberately allowed through: WORKOUT_SESSION_COMPLETE
        // is worth zero points and its whole purpose is the celebration (spec §5.4).
        if (amount < 0) {
            return List.of();
        }
        List<Celebration> celebrations = new ArrayList<>();
        Celebration.typeFor(ruleCode).ifPresent(type -> celebrations.add(Celebration.of(type)));
        return celebrations;
    }
}
