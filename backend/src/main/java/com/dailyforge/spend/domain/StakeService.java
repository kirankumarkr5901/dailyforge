package com.dailyforge.spend.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.RolloverParticipant;
import com.dailyforge.points.domain.RuleConfig;
import com.dailyforge.run.domain.Run;
import com.dailyforge.run.repo.RunRepository;
import com.dailyforge.workout.repo.WorkoutSetRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stakes (points idea 2, owner decisions 2026-12-12): bet points on this week's goal.
 * The stake leaves the balance when placed; reaching the goal pays back double (the
 * {@code STAKE} rule's multiplier) the first time anyone looks after it is reached, and a
 * week that ends short keeps the stake. One bet a week, placed on Monday or Tuesday, so
 * nobody bets on a goal already in the bag. Weeks run Monday to Sunday.
 */
@Service
public class StakeService implements RolloverParticipant {

    static final String RULE = "STAKE";
    static final String SOURCE_TYPE = "STAKE";

    public enum Metric { WORKOUTS, RUNS, RUN_KM }

    public enum State { ACTIVE, WON, LOST }

    public record Stake(
            UUID id, LocalDate weekStart, Metric metric, BigDecimal target, int amount, State state,
            LocalDate settledOn, BigDecimal progress, int payout) {}

    public record Status(
            boolean canPlace, String cannotPlaceReason, int minAmount, int multiplier, Stake current, List<Stake> recent) {}

    private record Row(UUID id, LocalDate weekStart, Metric metric, BigDecimal target, int amount, State state, LocalDate settledOn) {}

    private final JdbcTemplate jdbc;
    private final WorkoutSetRepository sets;
    private final RunRepository runs;
    private final PointsService points;
    private final PointsRuleConfigService rules;
    private final DayService dayService;
    private final IdentityService identity;

    public StakeService(
            JdbcTemplate jdbc,
            WorkoutSetRepository sets,
            RunRepository runs,
            PointsService points,
            PointsRuleConfigService rules,
            DayService dayService,
            IdentityService identity) {
        this.jdbc = jdbc;
        this.sets = sets;
        this.runs = runs;
        this.points = points;
        this.rules = rules;
        this.dayService = dayService;
        this.identity = identity;
    }

    /** Settles first, so a goal reached since the last look pays out now. */
    @Transactional
    public Status status(UUID userId) {
        LocalDate today = today(userId);
        settle(userId, today);
        RuleConfig rule = rules.get(RULE, userId);
        LocalDate week = weekStart(today);
        List<Stake> all = rows(userId).stream().map(r -> view(userId, r, today, rule)).toList();
        Stake current = all.stream().filter(s -> s.weekStart().equals(week)).findFirst().orElse(null);
        String reason = !rule.enabled() ? "Stakes are turned off."
                : current != null ? "You already have a bet on this week."
                : today.getDayOfWeek().getValue() > 2 ? "Bets open on Monday and Tuesday."
                : null;
        List<Stake> recent = all.stream().filter(s -> !s.weekStart().equals(week)).limit(8).toList();
        return new Status(reason == null, reason, rule.getInt("minAmount"), rule.getInt("payoutMultiplier"), current, recent);
    }

    @Transactional
    public PointsResult place(UUID userId, Metric metric, BigDecimal target, int amount) {
        LocalDate today = today(userId);
        Status status = status(userId);
        if (!status.canPlace()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, status.cannotPlaceReason());
        }
        BigDecimal max = switch (metric) {
            case WORKOUTS -> BigDecimal.valueOf(7);
            case RUNS -> BigDecimal.valueOf(14);
            case RUN_KM -> BigDecimal.valueOf(300);
        };
        if (target == null || target.signum() <= 0 || target.compareTo(max) > 0) {
            throw ApiException.outOfRange("target", "Pick a goal between 1 and " + max.toPlainString() + ".");
        }
        if (amount < status.minAmount()) {
            throw ApiException.outOfRange("amount", "The smallest bet is " + status.minAmount() + ".");
        }
        int balance = points.snapshot(userId, zone(userId)).total();
        if (amount > balance) {
            throw new ApiException(
                    ErrorCode.OUT_OF_RANGE, HttpStatus.UNPROCESSABLE_CONTENT, "You have " + balance + " to bet with.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO stake (id, user_id, week_start, metric, target, amount, status, created_at) VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?)",
                id, userId, Date.valueOf(weekStart(today)), metric.name(), target.setScale(2, RoundingMode.HALF_UP), amount,
                Timestamp.from(Instant.now()));
        PointsResult placed = points.award(new AwardCommand(
                userId, today, PointsCategory.GOAL, "STAKE_PLACE", -amount, SOURCE_TYPE, id,
                "Bet: " + describe(metric, target) + " this week", "stake-place:" + id));
        // A goal already met on Monday evening pays out straight away.
        PointsResult won = settle(userId, today);
        return won.delta() == 0 ? placed : PointsResult.combine(List.of(placed, won));
    }

    /** Pays a reached goal, and keeps the stake of a week that ended short. */
    @Override
    @Transactional
    public void onDayClosed(UUID userId, LocalDate closedDate) {
        settle(userId, closedDate.plusDays(1));
    }

    private PointsResult settle(UUID userId, LocalDate today) {
        RuleConfig rule = rules.get(RULE, userId);
        List<PointsResult> paid = new ArrayList<>();
        for (Row row : rows(userId)) {
            if (row.state() != State.ACTIVE) {
                continue;
            }
            LocalDate weekEnd = row.weekStart().plusDays(6);
            BigDecimal progress = progress(userId, row, today);
            if (progress.compareTo(row.target()) >= 0) {
                LocalDate on = today.isAfter(weekEnd) ? weekEnd : today;
                jdbc.update("UPDATE stake SET status = 'WON', settled_on = ? WHERE id = ? AND status = 'ACTIVE'", Date.valueOf(on), row.id());
                paid.add(points.award(new AwardCommand(
                        userId, on, PointsCategory.GOAL, "STAKE_WIN", row.amount() * rule.getInt("payoutMultiplier"),
                        SOURCE_TYPE, row.id(), "Bet won: " + describe(row.metric(), row.target()), "stake-win:" + row.id())));
            } else if (today.isAfter(weekEnd)) {
                jdbc.update("UPDATE stake SET status = 'LOST', settled_on = ? WHERE id = ? AND status = 'ACTIVE'",
                        Date.valueOf(weekEnd), row.id());
            }
        }
        if (paid.isEmpty()) {
            return new PointsResult(List.of(), 0, points.snapshot(userId, zone(userId)).total(), List.of());
        }
        return PointsResult.combine(paid);
    }

    private BigDecimal progress(UUID userId, Row row, LocalDate today) {
        LocalDate end = row.weekStart().plusDays(6);
        LocalDate to = today.isBefore(end) ? today : end;
        if (to.isBefore(row.weekStart())) {
            return BigDecimal.ZERO;
        }
        return switch (row.metric()) {
            case WORKOUTS -> BigDecimal.valueOf(sets.findTrainingDays(userId, row.weekStart(), to).size());
            case RUNS -> BigDecimal.valueOf(weekRuns(userId, row.weekStart(), to).size());
            case RUN_KM -> BigDecimal.valueOf(weekRuns(userId, row.weekStart(), to).stream().mapToInt(Run::getDistanceMeters).sum())
                    .divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP);
        };
    }

    private List<Run> weekRuns(UUID userId, LocalDate from, LocalDate to) {
        return runs.findAllByUserIdAndDeletedAtIsNullAndOccurredOnBetweenOrderByOccurredOnDescCreatedAtDesc(userId, from, to);
    }

    private Stake view(UUID userId, Row row, LocalDate today, RuleConfig rule) {
        int payout = row.state() == State.LOST ? 0 : row.amount() * rule.getInt("payoutMultiplier");
        return new Stake(row.id(), row.weekStart(), row.metric(), row.target(), row.amount(), row.state(), row.settledOn(),
                progress(userId, row, today), payout);
    }

    static String describe(Metric metric, BigDecimal target) {
        String n = target.stripTrailingZeros().toPlainString();
        return switch (metric) {
            case WORKOUTS -> n + (target.compareTo(BigDecimal.ONE) == 0 ? " workout" : " workouts");
            case RUNS -> n + (target.compareTo(BigDecimal.ONE) == 0 ? " run" : " runs");
            case RUN_KM -> n + " km run";
        };
    }

    private List<Row> rows(UUID userId) {
        return jdbc.query(
                "SELECT id, week_start, metric, target, amount, status, settled_on FROM stake WHERE user_id = ? ORDER BY week_start DESC",
                (rs, i) -> new Row(
                        rs.getObject(1, UUID.class),
                        rs.getDate(2).toLocalDate(),
                        Metric.valueOf(rs.getString(3)),
                        rs.getBigDecimal(4),
                        rs.getInt(5),
                        State.valueOf(rs.getString(6)),
                        Optional.ofNullable(rs.getDate(7)).map(Date::toLocalDate).orElse(null)),
                userId);
    }

    static LocalDate weekStart(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private LocalDate today(UUID userId) {
        return dayService.today(zone(userId));
    }

    private ZoneId zone(UUID userId) {
        return dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
    }
}
