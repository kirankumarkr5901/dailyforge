package com.dailyforge.play.domain;

import com.dailyforge.adventure.domain.AdventureMetrics;
import com.dailyforge.adventure.domain.AdventureSupport;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.RolloverParticipant;
import com.dailyforge.points.domain.RuleConfig;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Predict your week (fun idea F8): on Monday or Tuesday, predict the week's workout days
 * and km run; after Sunday it's scored. Spot on: workout days exact and km within 10%
 * (or 1 km). Close: workout days within one and km within 25% (or 3 km).
 */
@Service
public class PredictionService implements RolloverParticipant {

    static final String RULE = "PREDICT_WEEK";

    public enum Result { EXACT, CLOSE, MISS }

    public record Prediction(LocalDate weekStart, int workouts, double km, Integer actualWorkouts, Double actualKm,
                             Result result) {}

    public record Status(LocalDate weekStart, boolean canPredict, Prediction current, double workoutsSoFar, double kmSoFar,
                         Prediction last, int exactPoints, int closePoints) {}

    private final JdbcTemplate jdbc;
    private final AdventureMetrics metrics;
    private final AdventureSupport support;
    private final PointsService points;
    private final PointsRuleConfigService rules;

    public PredictionService(JdbcTemplate jdbc, AdventureMetrics metrics, AdventureSupport support, PointsService points,
                             PointsRuleConfigService rules) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.support = support;
        this.points = points;
        this.rules = rules;
    }

    static LocalDate weekStart(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    static boolean canPredict(LocalDate today) {
        return today.getDayOfWeek() == DayOfWeek.MONDAY || today.getDayOfWeek() == DayOfWeek.TUESDAY;
    }

    static Result score(int predictedWorkouts, double predictedKm, int workouts, double km) {
        double kmOff = Math.abs(predictedKm - km);
        int daysOff = Math.abs(predictedWorkouts - workouts);
        if (daysOff == 0 && kmOff <= Math.max(1.0, km * 0.10)) return Result.EXACT;
        if (daysOff <= 1 && kmOff <= Math.max(3.0, km * 0.25)) return Result.CLOSE;
        return Result.MISS;
    }

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        LocalDate today = support.today(userId);
        LocalDate week = weekStart(today);
        RuleConfig rule = rules.get(RULE, userId);
        return new Status(week, canPredict(today) && find(userId, week) == null, find(userId, week),
                metrics.workoutDays(userId, week, today), round1(metrics.runKm(userId, week, today)),
                find(userId, week.minusWeeks(1)), rule.getInt("exactPoints"), rule.getInt("closePoints"));
    }

    @Transactional
    public Status predict(UUID userId, int workouts, double km) {
        LocalDate today = support.today(userId);
        if (!canPredict(today)) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Predictions open on Monday and Tuesday.");
        }
        if (workouts < 0 || workouts > 7) {
            throw ApiException.outOfRange("workouts", "Between 0 and 7 days.");
        }
        if (km < 0 || km > 300) {
            throw ApiException.outOfRange("km", "Between 0 and 300 km.");
        }
        LocalDate week = weekStart(today);
        if (find(userId, week) != null) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "You've already predicted this week.");
        }
        jdbc.update("INSERT INTO week_prediction (user_id, week_start, workouts, km, created_at) VALUES (?, ?, ?, ?, ?)",
                userId, Date.valueOf(week), workouts, BigDecimal.valueOf(km).setScale(1, RoundingMode.HALF_UP),
                Timestamp.from(Instant.now()));
        return status(userId);
    }

    /** After Sunday closes, scores that week's prediction and pays once. */
    @Override
    @Transactional
    public void onDayClosed(UUID userId, LocalDate closedDate) {
        if (closedDate.getDayOfWeek() == DayOfWeek.SUNDAY) {
            settle(userId, weekStart(closedDate));
        }
    }

    @Transactional
    public PointsResult settle(UUID userId, LocalDate week) {
        Prediction p = find(userId, week);
        if (p == null || p.result() != null) {
            return support.none(userId);
        }
        LocalDate end = week.plusDays(6);
        int workouts = metrics.workoutDays(userId, week, end);
        double km = round1(metrics.runKm(userId, week, end));
        Result result = score(p.workouts(), p.km(), workouts, km);
        jdbc.update("UPDATE week_prediction SET actual_workouts = ?, actual_km = ?, result = ? WHERE user_id = ? AND week_start = ?",
                workouts, BigDecimal.valueOf(km).setScale(1, RoundingMode.HALF_UP), result.name(), userId, Date.valueOf(week));
        RuleConfig rule = rules.get(RULE, userId);
        int amount = result == Result.EXACT ? rule.getInt("exactPoints") : result == Result.CLOSE ? rule.getInt("closePoints") : 0;
        if (amount <= 0 || !rule.enabled()) {
            return support.none(userId);
        }
        return points.award(AwardCommand.withoutSource(userId, end, PointsCategory.GOAL, RULE, amount,
                result == Result.EXACT ? "Predicted your week spot on" : "Predicted your week closely",
                "predict:" + userId + ":" + week));
    }

    private Prediction find(UUID userId, LocalDate week) {
        List<Prediction> rows = jdbc.query(
                "SELECT week_start, workouts, km, actual_workouts, actual_km, result FROM week_prediction WHERE user_id = ? AND week_start = ?",
                (rs, i) -> new Prediction(rs.getDate(1).toLocalDate(), rs.getInt(2), rs.getDouble(3),
                        rs.getObject(4) == null ? null : rs.getInt(4),
                        rs.getObject(5) == null ? null : rs.getDouble(5),
                        rs.getString(6) == null ? null : Result.valueOf(rs.getString(6))),
                userId, Date.valueOf(week));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
