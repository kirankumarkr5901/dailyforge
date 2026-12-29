package com.dailyforge.spend.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.forge.domain.ForgeService;
import com.dailyforge.habit.domain.Habit;
import com.dailyforge.habit.domain.HabitLog;
import com.dailyforge.habit.domain.HabitLogState;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.habit.domain.HabitStreakCalculator;
import com.dailyforge.habit.domain.HabitStreakService;
import com.dailyforge.habit.repo.HabitLogRepository;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.ReconcileScope;
import com.dailyforge.points.domain.RuleConfig;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Streak freezes (points idea 3, owner decisions 2026-12-12): spend points to protect one
 * streak for one day, today (you know you will miss it) or yesterday (you already did).
 * Covers habit streaks, challenges (a challenge is a habit underneath) and the Forge 66
 * streak. Priced and capped by the {@code STREAK_FREEZE} rule: 150 points, 2 a month.
 *
 * <p>A freeze only makes sense on a streak that exists, so it is offered only where the
 * streak going into that day is above zero, and never on a day already done.
 */
@Service
public class StreakFreezeService {

    static final String RULE = "STREAK_FREEZE";
    static final String SOURCE_TYPE = "STREAK_FREEZE";

    public enum Kind { HABIT, FORGE }

    /** One streak that can be frozen right now, and for which day. */
    public record Offer(Kind kind, UUID targetId, String name, LocalDate date, int streak) {}

    public record Status(int price, int perMonth, int usedThisMonth, boolean enabled, List<Offer> offers) {}

    private final JdbcTemplate jdbc;
    private final HabitService habits;
    private final HabitLogRepository habitLogs;
    private final HabitStreakService habitStreaks;
    private final ForgeService forge;
    private final FrozenDays frozenDays;
    private final PointsService points;
    private final PointsRuleConfigService rules;
    private final DayService dayService;
    private final IdentityService identity;

    public StreakFreezeService(
            JdbcTemplate jdbc,
            HabitService habits,
            HabitLogRepository habitLogs,
            HabitStreakService habitStreaks,
            ForgeService forge,
            FrozenDays frozenDays,
            PointsService points,
            PointsRuleConfigService rules,
            DayService dayService,
            IdentityService identity) {
        this.jdbc = jdbc;
        this.habits = habits;
        this.habitLogs = habitLogs;
        this.habitStreaks = habitStreaks;
        this.forge = forge;
        this.frozenDays = frozenDays;
        this.points = points;
        this.rules = rules;
        this.dayService = dayService;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        LocalDate today = today(userId);
        RuleConfig rule = rules.get(RULE, userId);
        List<Offer> offers = new ArrayList<>();
        for (Habit habit : habits.listActive(userId)) {
            habitOffer(habit, today).ifPresent(offers::add);
        }
        forgeOffer(userId, today).ifPresent(offers::add);
        return new Status(rule.getInt("points"), rule.getInt("perMonth"), usedInMonth(userId, today), rule.enabled(), offers);
    }

    @Transactional
    public PointsResult freeze(UUID userId, Kind kind, UUID targetId, LocalDate date) {
        LocalDate today = today(userId);
        if (!date.equals(today) && !date.equals(today.minusDays(1))) {
            throw ApiException.outOfRange("date", "A freeze is for today or yesterday.");
        }
        RuleConfig rule = rules.get(RULE, userId);
        if (!rule.enabled()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Streak freezes are turned off.");
        }
        int price = rule.getInt("points");
        int perMonth = rule.getInt("perMonth");
        if (usedInMonth(userId, today) >= perMonth) {
            throw new ApiException(
                    ErrorCode.CONFLICT, HttpStatus.CONFLICT, "You've used your " + perMonth + " freezes this month.");
        }

        String name;
        Habit habit = null;
        if (kind == Kind.HABIT) {
            habit = habits.requireOwned(targetId, userId);
            Offer offer = habitOffer(habit, today)
                    .filter(o -> o.date().equals(date))
                    .orElseThrow(() -> notFreezable());
            name = offer.name();
        } else {
            Offer offer = forgeOffer(userId, today).filter(o -> o.date().equals(date)).orElseThrow(() -> notFreezable());
            name = offer.name();
            targetId = null;
        }

        ZoneId zone = zone(userId);
        int balance = points.snapshot(userId, zone).total();
        if (balance < price) {
            throw new ApiException(
                    ErrorCode.OUT_OF_RANGE, HttpStatus.UNPROCESSABLE_CONTENT, "A freeze costs " + price + ". You have " + balance + ".");
        }

        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO streak_freeze (id, user_id, kind, target_id, frozen_on, cost, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                id, userId, kind.name(), targetId, Date.valueOf(date), price, Timestamp.from(Instant.now()));

        PointsResult paid = points.award(new AwardCommand(
                userId, today, PointsCategory.REWARD, "STREAK_FREEZE_BUY", -price, SOURCE_TYPE, id,
                "Streak freeze: " + name, "streak-freeze:" + id));

        if (habit != null) {
            // A strict habit's penalty for that day comes back off, and the streak shown
            // on the board is rebuilt with the day passed over.
            PointsResult settled = points.reconcile(userId, new ReconcileScope.Habit(habit.getId(), habit.getActiveFrom()));
            habitStreaks.rebuildCache(habit);
            return PointsResult.combine(List.of(paid, settled));
        }
        return paid;
    }

    private java.util.Optional<Offer> habitOffer(Habit habit, LocalDate today) {
        if (habit.isWeekly()) {
            return java.util.Optional.empty(); // it has no single day to save
        }
        Map<LocalDate, HabitLogState> logs =
                habitLogs.findAllByHabitIdAndOccurredOnGreaterThanEqualOrderByOccurredOnAsc(habit.getId(), habit.getActiveFrom())
                        .stream()
                        .collect(Collectors.toMap(HabitLog::getOccurredOn, HabitLog::getState));
        Set<LocalDate> frozen = frozenDays.forHabit(habit.getId());
        for (LocalDate date : List.of(today.minusDays(1), today)) {
            if (date.isBefore(habit.getActiveFrom())
                    || !habit.isScheduledOn(date)
                    || logs.get(date) == HabitLogState.DONE
                    || frozen.contains(date)) {
                continue;
            }
            // Walking up to the day itself stops there (it is treated as still open), so
            // this is the streak as it stood going into that day.
            int streak = HabitStreakCalculator.compute(habit.getScheduleDays(), habit.getActiveFrom(), date, logs, frozen)
                    .currentStreak();
            if (streak > 0) {
                return java.util.Optional.of(new Offer(Kind.HABIT, habit.getId(), habit.getName(), date, streak));
            }
        }
        return java.util.Optional.empty();
    }

    private java.util.Optional<Offer> forgeOffer(UUID userId, LocalDate today) {
        Set<LocalDate> frozen = frozenDays.forForge(userId);
        for (LocalDate date : List.of(today.minusDays(1), today)) {
            if (frozen.contains(date) || forge.freezableProgram(userId, date).isEmpty()) {
                continue;
            }
            int streak = forge.streakGoingInto(userId, date);
            if (streak > 0) {
                return java.util.Optional.of(new Offer(Kind.FORGE, null, "Forge 66", date, streak));
            }
        }
        return java.util.Optional.empty();
    }

    private int usedInMonth(UUID userId, LocalDate today) {
        LocalDate first = today.withDayOfMonth(1);
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM streak_freeze WHERE user_id = ? AND frozen_on >= ? AND frozen_on <= ?",
                Integer.class, userId, Date.valueOf(first), Date.valueOf(first.plusMonths(1).minusDays(1)));
        return n == null ? 0 : n;
    }

    private static ApiException notFreezable() {
        return new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That streak can't be frozen for that day.");
    }

    private LocalDate today(UUID userId) {
        return dayService.today(zone(userId));
    }

    private ZoneId zone(UUID userId) {
        return identity.zoneOf(userId);
    }
}
