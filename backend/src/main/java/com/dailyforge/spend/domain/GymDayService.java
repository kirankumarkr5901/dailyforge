package com.dailyforge.spend.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.habit.domain.ScheduleDays;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.RolloverParticipant;
import com.dailyforge.points.domain.RuleConfig;
import com.dailyforge.workout.repo.WorkoutSetRepository;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gym weekdays (points ideas 11 and 16, owner decisions 2026-12-12). The user picks the
 * weekdays they train; a picked day that closes with no workout set logged costs
 * {@code GYM_MISSED} points, unless it was skipped first. The first skip of a week is a
 * free rest swap; after that a skip costs {@code GYM_SKIP} points, less than missing it.
 * Days before the schedule was first set never count.
 */
@Service
public class GymDayService implements RolloverParticipant {

    static final String SKIP_SOURCE = "GYM_SKIP";

    public record Day(LocalDate date, boolean gymDay, boolean trained, boolean skipped, int skipCost) {}

    public record Status(
            Integer days, LocalDate since, int missedCost, int skipCost, int freeSkipsPerWeek, int freeSkipsLeft, List<Day> week) {}

    private final JdbcTemplate jdbc;
    private final WorkoutSetRepository sets;
    private final PointsService points;
    private final PointsRuleConfigService rules;
    private final DayService dayService;
    private final IdentityService identity;

    public GymDayService(
            JdbcTemplate jdbc,
            WorkoutSetRepository sets,
            PointsService points,
            PointsRuleConfigService rules,
            DayService dayService,
            IdentityService identity) {
        this.jdbc = jdbc;
        this.sets = sets;
        this.points = points;
        this.rules = rules;
        this.dayService = dayService;
        this.identity = identity;
    }

    /** The schedule, and today plus the 6 days after it with what a skip would cost. */
    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        LocalDate today = today(userId);
        Optional<int[]> schedule = schedule(userId);
        Optional<LocalDate> since = since(userId);
        RuleConfig skip = rules.get("GYM_SKIP", userId);
        RuleConfig missed = rules.get("GYM_MISSED", userId);
        int freePerWeek = skip.getInt("freePerWeek");

        Set<LocalDate> trained = new HashSet<>(sets.findTrainingDays(userId, today, today.plusDays(6)));
        Map<LocalDate, Integer> skips = skips(userId, today.minusDays(7), today.plusDays(13));
        List<Day> week = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate d = today.plusDays(i);
            boolean gymDay = schedule.isPresent() && ScheduleDays.isScheduled(schedule.get()[0], d);
            week.add(new Day(d, gymDay, trained.contains(d), skips.containsKey(d), skipCost(skips, d, freePerWeek, skip.getInt("points"))));
        }
        int freeLeft = Math.max(0, freePerWeek - freeSkipsUsed(skips, StakeService.weekStart(today)));
        return new Status(
                schedule.map(s -> s[0]).orElse(null), since.orElse(null), missed.getInt("points"), skip.getInt("points"),
                freePerWeek, freeLeft, week);
    }

    /** Sets the gym weekdays; 0 turns the feature off. The first schedule counts from tomorrow. */
    @Transactional
    public Status setDays(UUID userId, int days) {
        if (days == 0) {
            jdbc.update("DELETE FROM gym_schedule WHERE user_id = ?", userId);
            return status(userId);
        }
        try {
            ScheduleDays.validate(days);
        } catch (IllegalArgumentException e) {
            throw ApiException.outOfRange("days", "Pick at least one weekday.");
        }
        Timestamp now = Timestamp.from(Instant.now());
        if (schedule(userId).isPresent()) {
            jdbc.update("UPDATE gym_schedule SET days = ?, updated_at = ? WHERE user_id = ?", days, now, userId);
        } else {
            jdbc.update("INSERT INTO gym_schedule (user_id, days, since_date, updated_at) VALUES (?, ?, ?, ?)",
                    userId, days, Date.valueOf(today(userId).plusDays(1)), now);
        }
        return status(userId);
    }

    /** Skips a picked gym day, today or within the next 6 days. Free once a week, then paid. */
    @Transactional
    public PointsResult skip(UUID userId, LocalDate date) {
        LocalDate today = today(userId);
        if (date.isBefore(today) || date.isAfter(today.plusDays(6))) {
            throw ApiException.outOfRange("date", "You can skip today or a day in the coming week.");
        }
        int days = schedule(userId).map(s -> s[0])
                .orElseThrow(() -> new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Pick your gym days in Settings first."));
        if (!ScheduleDays.isScheduled(days, date)) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That isn't one of your gym days.");
        }
        Map<LocalDate, Integer> skips = skips(userId, date.minusDays(7), date.plusDays(7));
        if (skips.containsKey(date)) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That day is already skipped.");
        }
        if (!sets.findTrainingDays(userId, date, date).isEmpty()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "You already trained that day.");
        }
        RuleConfig rule = rules.get("GYM_SKIP", userId);
        int cost = skipCost(skips, date, rule.getInt("freePerWeek"), rule.getInt("points"));
        ZoneId zone = zone(userId);
        if (cost > 0 && points.snapshot(userId, zone).total() < cost) {
            throw new ApiException(ErrorCode.OUT_OF_RANGE, HttpStatus.UNPROCESSABLE_CONTENT, "A skip costs " + cost + ".");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO gym_skip_day (id, user_id, skip_date, cost, created_at) VALUES (?, ?, ?, ?, ?)",
                id, userId, Date.valueOf(date), cost, Timestamp.from(Instant.now()));
        if (cost == 0) {
            return new PointsResult(List.of(), 0, points.snapshot(userId, zone).total(), List.of());
        }
        return points.award(new AwardCommand(
                userId, today, PointsCategory.WORKOUT, "GYM_SKIP", -cost, SKIP_SOURCE, id,
                "Skipped gym day " + date, "gym-skip:" + id));
    }

    /** Takes a skip back, while the day has not passed. A paid skip is refunded. */
    @Transactional
    public PointsResult unskip(UUID userId, LocalDate date) {
        LocalDate today = today(userId);
        if (date.isBefore(today)) {
            throw new ApiException(ErrorCode.ENTRY_LOCKED, HttpStatus.FORBIDDEN, "That day has passed.");
        }
        List<UUID> ids = jdbc.query("SELECT id FROM gym_skip_day WHERE user_id = ? AND skip_date = ?",
                (rs, i) -> rs.getObject(1, UUID.class), userId, Date.valueOf(date));
        if (ids.isEmpty()) {
            throw ApiException.notFound("That skip");
        }
        points.reverseBySource(SKIP_SOURCE, ids.get(0), "Gym skip taken back");
        jdbc.update("DELETE FROM gym_skip_day WHERE id = ?", ids.get(0));
        return new PointsResult(List.of(), 0, points.snapshot(userId, zone(userId)).total(), List.of());
    }

    @Override
    @Transactional
    public void onDayClosed(UUID userId, LocalDate closedDate) {
        Optional<int[]> schedule = schedule(userId);
        Optional<LocalDate> since = since(userId);
        if (schedule.isEmpty() || since.isEmpty() || closedDate.isBefore(since.get())
                || !ScheduleDays.isScheduled(schedule.get()[0], closedDate)) {
            return;
        }
        RuleConfig rule = rules.get("GYM_MISSED", userId);
        if (!rule.enabled()
                || !skips(userId, closedDate, closedDate).isEmpty()
                || !sets.findTrainingDays(userId, closedDate, closedDate).isEmpty()) {
            return;
        }
        points.award(AwardCommand.withoutSource(
                userId, closedDate, PointsCategory.WORKOUT, "GYM_MISSED", -rule.getInt("points"),
                "Missed gym day " + closedDate, "gym-missed:" + userId + ":" + closedDate));
    }

    /** A skip's price: free while the week's free swaps are not used up (counting skips before it). */
    private static int skipCost(Map<LocalDate, Integer> skips, LocalDate date, int freePerWeek, int price) {
        if (skips.containsKey(date)) {
            return skips.get(date);
        }
        return freeSkipsUsed(skips, StakeService.weekStart(date)) < freePerWeek ? 0 : price;
    }

    private static int freeSkipsUsed(Map<LocalDate, Integer> skips, LocalDate weekStart) {
        return (int) skips.entrySet().stream()
                .filter(e -> !e.getKey().isBefore(weekStart) && !e.getKey().isAfter(weekStart.plusDays(6)) && e.getValue() == 0)
                .count();
    }

    private Map<LocalDate, Integer> skips(UUID userId, LocalDate from, LocalDate to) {
        Map<LocalDate, Integer> out = new HashMap<>();
        jdbc.query("SELECT skip_date, cost FROM gym_skip_day WHERE user_id = ? AND skip_date BETWEEN ? AND ?",
                rs -> {
                    out.put(rs.getDate(1).toLocalDate(), rs.getInt(2));
                },
                userId, Date.valueOf(from), Date.valueOf(to));
        return out;
    }

    private Optional<int[]> schedule(UUID userId) {
        return jdbc.query("SELECT days FROM gym_schedule WHERE user_id = ?", (rs, i) -> new int[] {rs.getInt(1)}, userId)
                .stream().findFirst();
    }

    private Optional<LocalDate> since(UUID userId) {
        return jdbc.query("SELECT since_date FROM gym_schedule WHERE user_id = ?", (rs, i) -> rs.getDate(1).toLocalDate(), userId)
                .stream().findFirst();
    }

    private LocalDate today(UUID userId) {
        return dayService.today(zone(userId));
    }

    private ZoneId zone(UUID userId) {
        return dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
    }
}
