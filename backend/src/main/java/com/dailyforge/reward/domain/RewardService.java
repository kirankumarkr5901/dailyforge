package com.dailyforge.reward.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.reward.repo.RewardRedemptionRepository;
import com.dailyforge.reward.repo.RewardRepository;
import com.dailyforge.spend.domain.RewardConditionService;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spending points (spec §5.4, §8.9) — the sink the plan's own first line promises. A
 * redemption is a source-tracked award of a negative amount, exactly like any other
 * award, which is what lets {@link #refund} reverse it cleanly via the same
 * {@code reverseBySource} every other reversible action in this app uses.
 */
@Service
public class RewardService {

    private static final String SOURCE_TYPE = "REWARD_REDEMPTION";

    /** Points put into, or taken back out of, savings toward a reward (points idea 4). */
    private static final String SAVING_SOURCE = "REWARD_SAVING";

    private final RewardRepository rewards;
    private final RewardRedemptionRepository redemptions;
    private final PointsService points;
    private final PointsRuleConfigService ruleConfigs;
    private final DayService dayService;
    private final IdentityService identity;
    private final JdbcTemplate jdbc;
    private final RewardConditionService conditions;

    public RewardService(
            RewardRepository rewards,
            RewardRedemptionRepository redemptions,
            PointsService points,
            PointsRuleConfigService ruleConfigs,
            DayService dayService,
            IdentityService identity,
            JdbcTemplate jdbc,
            RewardConditionService conditions) {
        this.jdbc = jdbc;
        this.conditions = conditions;
        this.rewards = rewards;
        this.redemptions = redemptions;
        this.points = points;
        this.ruleConfigs = ruleConfigs;
        this.dayService = dayService;
        this.identity = identity;
    }

    @Transactional
    public Reward create(
            UUID userId, String name, int cost, String icon, RewardTier tier, boolean repeatable, Integer stock) {
        return rewards.save(Reward.create(userId, name, cost, icon, tier, repeatable, stock));
    }

    /** A reward's condition (points idea 13): a metric, a target, and what it is about. Null metric for none. */
    public record Condition(RewardConditionService.Metric metric, BigDecimal target, String ref) {
        public static final Condition NONE = new Condition(null, null, null);
    }

    @Transactional
    public Reward create(
            UUID userId, String name, int cost, String icon, RewardTier tier, boolean repeatable, Integer stock, Condition condition) {
        Reward reward = Reward.create(userId, name, cost, icon, tier, repeatable, stock);
        applyCondition(reward, condition);
        return rewards.save(reward);
    }

    @Transactional
    public Reward update(
            UUID id, UUID userId, String name, int cost, String icon, RewardTier tier, boolean repeatable, Integer stock,
            Condition condition) {
        Reward reward = update(id, userId, name, cost, icon, tier, repeatable, stock);
        applyCondition(reward, condition);
        return rewards.save(reward);
    }

    private void applyCondition(Reward reward, Condition condition) {
        Condition c = condition == null ? Condition.NONE : condition;
        conditions.validate(c.metric(), c.target(), c.ref());
        reward.setCondition(c.metric() == null ? null : c.metric().name(), c.target(), c.ref());
    }

    @Transactional
    public Reward update(
            UUID id, UUID userId, String name, int cost, String icon, RewardTier tier, boolean repeatable, Integer stock) {
        Reward reward = requireOwned(id, userId);
        if (reward.isArchived()) {
            throw ApiException.notFound("That reward");
        }
        reward.update(name, cost, icon, tier, repeatable, stock);
        return rewards.save(reward);
    }

    @Transactional(readOnly = true)
    public List<Reward> list(UUID userId) {
        return rewards.findAllByUserIdAndArchivedAtIsNullOrderByCostAsc(userId);
    }

    /**
     * A reward plus how much of this period's allowance is left.
     *
     * {@code remaining} is null when the reward has no limit at all. {@code refreshesOn}
     * is the day the allowance comes back — the day after this period ends.
     */
    public record RewardView(
            Reward reward,
            Integer remaining,
            LocalDate periodStart,
            LocalDate refreshesOn,
            /** Points set aside toward this reward. */
            int saved,
            /** The condition's figure now and whether it is met; null when there is no condition. */
            RewardConditionService.Progress condition) {
        public boolean soldOutForNow() {
            return remaining != null && remaining <= 0;
        }

        public boolean conditionMet() {
            return condition == null || condition.met();
        }
    }

    /**
     * The reward list, each with what is left of its allowance for the current period.
     *
     * Derived on read rather than reset on a schedule: a scheduled reset would miss its
     * window every time this free-tier host slept through it, which is exactly the
     * failure the daily rollover needed a watermark to avoid. Reading it from the
     * redemptions cannot drift, because there is nothing to drift from.
     */
    @Transactional(readOnly = true)
    public List<RewardView> listWithAllowance(UUID userId) {
        LocalDate today = dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
        return list(userId).stream().map(reward -> view(reward, userId, today)).toList();
    }

    private RewardView view(Reward reward, UUID userId, LocalDate today) {
        RewardTier tier = reward.getTier();
        LocalDate start = tier.periodStart(today);
        LocalDate end = tier.periodEnd(today);
        Integer remaining =
                reward.hasStockLimit()
                        ? Math.max(0, reward.getStock() - (int) usedThisPeriod(reward.getId(), userId, start, end))
                        : null;
        return new RewardView(reward, remaining, start, tier.nextRefresh(today), saved(reward.getId()), conditionProgress(reward, userId, today));
    }

    private RewardConditionService.Progress conditionProgress(Reward reward, UUID userId, LocalDate today) {
        if (reward.getConditionMetric() == null) {
            return null;
        }
        // Counting conditions start the day after the reward was last taken, or the day it was made.
        LocalDate from = jdbc.query(
                        "SELECT MAX(occurred_on) FROM reward_redemption WHERE reward_id = ? AND refunded_at IS NULL",
                        (rs, i) -> rs.getDate(1), reward.getId())
                .stream().filter(java.util.Objects::nonNull).findFirst()
                .map(d -> d.toLocalDate().plusDays(1))
                .orElseGet(() -> reward.getCreatedAt() == null ? today
                        : reward.getCreatedAt().atZone(dayService.zoneOf(identity.requireSettings(userId).getTimeZone())).toLocalDate());
        return conditions.progress(
                userId, RewardConditionService.Metric.valueOf(reward.getConditionMetric()), reward.getConditionTarget(),
                reward.getConditionRef(), from, today);
    }

    /** Points currently set aside toward a reward (not yet used by a redemption). */
    private int saved(UUID rewardId) {
        Integer n = jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM reward_saving WHERE reward_id = ? AND redemption_id IS NULL", Integer.class, rewardId);
        return n == null ? 0 : n;
    }

    private long usedThisPeriod(UUID rewardId, UUID userId, LocalDate start, LocalDate end) {
        return redemptions.countByRewardIdAndUserIdAndRefundedAtIsNullAndOccurredOnBetween(rewardId, userId, start, end);
    }

    @Transactional(readOnly = true)
    public List<RewardRedemption> listRedemptions(UUID userId) {
        return redemptions.findAllByUserIdOrderByRedeemedAtDesc(userId);
    }

    @Transactional
    public void archive(UUID id, UUID userId) {
        Reward reward = requireOwned(id, userId);
        // Savings toward it go back to the balance rather than vanishing with it.
        if (saved(reward.getId()) > 0) {
            withdrawSavings(id, userId);
        }
        reward.archive(Instant.now());
        rewards.save(reward);
    }

    /** Sets points aside toward a reward. They leave the balance, so small treats can't spend them. */
    @Transactional
    public PointsResult depositSavings(UUID rewardId, UUID userId, int amount) {
        Reward reward = requireOwned(rewardId, userId);
        if (reward.isArchived()) {
            throw ApiException.notFound("That reward");
        }
        int room = reward.getCost() - saved(rewardId);
        if (amount < 1 || amount > room) {
            throw ApiException.outOfRange("amount", room <= 0 ? "This reward is fully saved for." : "Put in between 1 and " + room + ".");
        }
        ZoneId zone = dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
        int balance = points.snapshot(userId, zone).total();
        if (amount > balance) {
            throw new ApiException(ErrorCode.OUT_OF_RANGE, HttpStatus.UNPROCESSABLE_CONTENT, "You have " + balance + ".");
        }
        LocalDate today = dayService.today(zone);
        UUID id = insertSaving(rewardId, userId, amount, today);
        return points.award(new AwardCommand(
                userId, today, PointsCategory.REWARD, "REWARD_SAVE", -amount, SAVING_SOURCE, id,
                "Saved toward " + reward.getName(), "reward-save:" + id));
    }

    /** Takes everything saved toward a reward back to the balance. */
    @Transactional
    public PointsResult withdrawSavings(UUID rewardId, UUID userId) {
        Reward reward = requireOwned(rewardId, userId);
        int saved = saved(rewardId);
        ZoneId zone = dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
        if (saved <= 0) {
            return new PointsResult(List.of(), 0, points.snapshot(userId, zone).total(), List.of());
        }
        LocalDate today = dayService.today(zone);
        UUID id = insertSaving(rewardId, userId, -saved, today);
        return points.award(new AwardCommand(
                userId, today, PointsCategory.REWARD, "REWARD_SAVE_BACK", saved, SAVING_SOURCE, id,
                "Savings back from " + reward.getName(), "reward-save-back:" + id));
    }

    private UUID insertSaving(UUID rewardId, UUID userId, int amount, LocalDate on) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO reward_saving (id, reward_id, user_id, amount, occurred_on, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                id, rewardId, userId, amount, Date.valueOf(on), Timestamp.from(Instant.now()));
        return id;
    }

    /** What a mystery box pick returns: the reward it landed on, and the redemption. */
    public record MysteryPick(Reward reward, RewardRedemption redemption, PointsResult points) {}

    /**
     * The mystery box (points idea 7): pay the MYSTERY_BOX price for a random reward from
     * the user's own list. Only rewards that could be redeemed right now can come out:
     * not used up for the period, not a one-off already taken, and any condition met.
     */
    @Transactional
    public MysteryPick mystery(UUID userId) {
        var rule = ruleConfigs.get("MYSTERY_BOX", userId);
        if (!rule.enabled()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "The mystery box is turned off.");
        }
        int price = rule.getInt("points");
        ZoneId zone = dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
        LocalDate today = dayService.today(zone);
        List<Reward> eligible = list(userId).stream()
                .map(r -> view(r, userId, today))
                .filter(v -> !v.soldOutForNow() && v.conditionMet())
                .map(RewardView::reward)
                .filter(r -> r.isRepeatable() || !redemptions.existsByRewardIdAndUserIdAndRefundedAtIsNull(r.getId(), userId))
                .toList();
        if (eligible.isEmpty()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Nothing can come out of the box right now.");
        }
        int balance = points.snapshot(userId, zone).total();
        if (balance < price) {
            throw new ApiException(ErrorCode.OUT_OF_RANGE, HttpStatus.UNPROCESSABLE_CONTENT, "The box costs " + price + ". You have " + balance + ".");
        }
        Reward picked = eligible.get(ThreadLocalRandom.current().nextInt(eligible.size()));
        RewardRedemption redemption = redemptions.save(RewardRedemption.mystery(picked.getId(), userId, today, price));
        PointsResult result = points.award(new AwardCommand(
                userId, today, PointsCategory.REWARD, "MYSTERY_BOX", -price, SOURCE_TYPE, redemption.getId(),
                "Mystery box: " + picked.getName(), "reward-redeem:" + redemption.getId()));
        return new MysteryPick(picked, redemption, result);
    }

    public int mysteryPrice(UUID userId) {
        return ruleConfigs.get("MYSTERY_BOX", userId).getInt("points");
    }

    public Reward requireOwned(UUID id, UUID userId) {
        return rewards.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("That reward"));
    }

    public record Redemption(RewardRedemption redemption, PointsResult points) {}

    @Transactional
    public Redemption redeem(UUID rewardId, UUID userId) {
        Reward reward = requireOwned(rewardId, userId);
        if (reward.isArchived()) {
            throw ApiException.notFound("That reward");
        }
        if (!reward.isRepeatable() && redemptions.existsByRewardIdAndUserIdAndRefundedAtIsNull(rewardId, userId)) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That reward has already been redeemed.");
        }

        ZoneId zone = dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
        LocalDate today = dayService.today(zone);

        // Against this period's allowance, not a counter that drains once. Out of stock
        // is now a temporary condition, so the message says when it lifts rather than
        // implying the reward is finished forever.
        RewardView view = view(reward, userId, today);
        if (view.soldOutForNow()) {
            throw new ApiException(
                    ErrorCode.OUT_OF_RANGE,
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "You have used this " + reward.getTier().windowLabel() + ". It comes back on " + view.refreshesOn() + ".");
        }

        if (!view.conditionMet()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "This reward's condition isn't met yet.");
        }

        // Savings pay first; the balance covers the rest.
        int fromSavings = Math.min(view.saved(), reward.getCost());
        int fromBalance = reward.getCost() - fromSavings;
        int currentTotal = points.snapshot(userId, zone).total();
        if (currentTotal < fromBalance) {
            throw new ApiException(
                    ErrorCode.OUT_OF_RANGE,
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "Costs " + fromBalance + (fromSavings > 0 ? " more" : "") + ". You have " + currentTotal + ".");
        }

        var config = ruleConfigs.getSystemDefault("REWARD_REDEEM");
        if (!config.enabled()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Rewards are turned off.");
        }

        RewardRedemption created = RewardRedemption.create(reward.getId(), userId, today, reward.getCost());
        created.setFromSavings(fromSavings);
        RewardRedemption redemption = redemptions.save(created);
        int leftOver = view.saved() - fromSavings;
        if (view.saved() > 0) {
            jdbc.update("UPDATE reward_saving SET redemption_id = ? WHERE reward_id = ? AND redemption_id IS NULL",
                    redemption.getId(), reward.getId());
        }
        if (fromBalance == 0) {
            // Paid in full from savings: the points already left the balance when saved.
            PointsResult result = leftOver > 0
                    ? points.award(new AwardCommand(userId, today, PointsCategory.REWARD, "REWARD_SAVE_BACK", leftOver,
                            SOURCE_TYPE, redemption.getId(), "Savings left over — " + reward.getName(),
                            "reward-leftover:" + redemption.getId()))
                    : new PointsResult(List.of(), 0, currentTotal, List.of());
            return new Redemption(redemption, result);
        }

        PointsResult result =
                points.award(
                        new AwardCommand(
                                userId,
                                today,
                                PointsCategory.REWARD,
                                "REWARD_REDEEM",
                                -fromBalance,
                                SOURCE_TYPE,
                                redemption.getId(),
                                "Redeemed — " + reward.getName(),
                                "reward-redeem:" + redemption.getId()));

        // Stock is not touched: it is the allowance, and what is left of it is counted
        // from the redemptions themselves.
        return new Redemption(redemption, result);
    }

    /** "Undo within the same day refunds" (spec §8.9) — compared against occurredOn, never redeemedAt. */
    @Transactional
    public PointsResult refund(UUID redemptionId, UUID userId) {
        RewardRedemption redemption =
                redemptions.findByIdAndUserId(redemptionId, userId).orElseThrow(() -> ApiException.notFound("That redemption"));
        if (redemption.isRefunded()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That redemption was already refunded.");
        }

        ZoneId zone = dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
        LocalDate today = dayService.today(zone);
        if (!redemption.getOccurredOn().isEqual(today)) {
            throw new ApiException(ErrorCode.ENTRY_LOCKED, HttpStatus.FORBIDDEN, "This can only be undone on the day it happened.");
        }

        int before = points.snapshot(userId, zone).total();
        points.reverseBySource(SOURCE_TYPE, redemption.getId(), "Reward redemption refunded");
        redemption.refund(Instant.now());
        redemptions.save(redemption);
        // Whatever savings paid for it go back into the pot.
        jdbc.update("UPDATE reward_saving SET redemption_id = NULL WHERE redemption_id = ?", redemption.getId());

        // The allowance restores itself: a refunded redemption stops counting against
        // the period the moment it is marked refunded.

        int newTotal = points.snapshot(userId, zone).total();
        return new PointsResult(List.of(), newTotal - before, newTotal, List.of());
    }
}
