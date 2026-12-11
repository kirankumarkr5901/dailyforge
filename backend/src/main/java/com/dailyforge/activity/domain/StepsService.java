package com.dailyforge.activity.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.DesiredEntry;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.ReconcileScope;
import com.dailyforge.points.domain.ReconciliationCalculator;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Daily steps (owner request): one number a day, typed in from the phone's step counter.
 * Reaching the target pays {@code STEPS_TARGET} once that day, like water; the steps also
 * feed the daily burn estimate.
 */
@Service
public class StepsService {

    public static final String RULE_CODE = "STEPS_TARGET";
    public static final int DEFAULT_TARGET = 8000;
    public static final int MAX_STEPS = 100_000;

    /** {@code earnsPoints}: the day can still earn the target's points (today or yesterday). */
    public record Day(LocalDate date, int steps, int target, boolean earnsPoints) {}

    public record Write(Day day, PointsResult points) {}

    private final JdbcTemplate jdbc;
    private final PointsService points;
    private final PointsRuleConfigService ruleConfigs;
    private final DayService days;
    private final IdentityService identity;

    private final com.dailyforge.nutrition.domain.TargetHistoryService targetHistory;

    public StepsService(
            JdbcTemplate jdbc,
            PointsService points,
            PointsRuleConfigService ruleConfigs,
            DayService days,
            IdentityService identity,
            com.dailyforge.nutrition.domain.TargetHistoryService targetHistory) {
        this.targetHistory = targetHistory;
        this.jdbc = jdbc;
        this.points = points;
        this.ruleConfigs = ruleConfigs;
        this.days = days;
        this.identity = identity;
    }

    public LocalDate today(UUID userId) {
        return days.today(days.zoneOf(identity.requireSettings(userId).getTimeZone()));
    }

    /** The person's own target (Settings), 8,000 unless changed, as it was on {@code date}. */
    int target(UUID userId, LocalDate date) {
        return targetHistory.targetOn(userId, com.dailyforge.nutrition.domain.NutritionHistoryService.Metric.STEPS, date,
                identity.requireSettings(userId).getStepsTarget());
    }

    @Transactional(readOnly = true)
    public Day get(UUID userId, LocalDate date) {
        return new Day(date, steps(userId, date), target(userId, date), inWindow(date, today(userId)));
    }

    /** Today and yesterday can earn the target's points (owner decision); older days can't. */
    static boolean inWindow(LocalDate date, LocalDate today) {
        return !date.isBefore(today.minusDays(1));
    }

    private int steps(UUID userId, LocalDate date) {
        List<Integer> rows = jdbc.queryForList(
                "SELECT steps FROM daily_steps WHERE user_id = ? AND occurred_on = ?", Integer.class, userId, date);
        return rows.isEmpty() ? 0 : rows.get(0);
    }

    /** Days with steps entered between the two dates (inclusive). */
    @Transactional(readOnly = true)
    public Map<LocalDate, Integer> between(UUID userId, LocalDate from, LocalDate to) {
        Map<LocalDate, Integer> out = new TreeMap<>();
        jdbc.query("SELECT occurred_on, steps FROM daily_steps WHERE user_id = ? AND occurred_on BETWEEN ? AND ?",
                rs -> {
                    out.put(rs.getDate(1).toLocalDate(), rs.getInt(2));
                }, userId, from, to);
        return out;
    }

    /** Sets the day's steps (the phone's count for that day, not an addition). */
    /** How many days between two dates, inclusive, reached the step target: a step-days goal's progress. */
    @Transactional(readOnly = true)
    public int daysReached(UUID userId, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            return 0;
        }
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM daily_steps WHERE user_id = ? AND occurred_on BETWEEN ? AND ? AND reached_on IS NOT NULL",
                Integer.class, userId, from, to);
        return n == null ? 0 : n;
    }

    @Transactional
    public Write set(UUID userId, LocalDate date, int steps) {
        LocalDate today = today(userId);
        if (date == null || date.isAfter(today)) {
            throw ApiException.outOfRange("date", "Pick today or an earlier day.");
        }
        if (steps < 0 || steps > MAX_STEPS) {
            throw ApiException.outOfRange("steps", "Steps go from 0 to 100,000.");
        }
        Timestamp now = Timestamp.from(Instant.now());
        int target = target(userId, date);
        boolean reached = steps >= target;
        // reached_on: the first day the count was at the target; cleared when it drops below.
        String update = "UPDATE daily_steps SET steps = ?, updated_at = ?, "
                + "reached_on = CASE WHEN ? THEN COALESCE(reached_on, ?) ELSE NULL END "
                + "WHERE user_id = ? AND occurred_on = ?";
        Object[] updateArgs = {steps, now, reached, today, userId, date};
        if (jdbc.update(update, updateArgs) == 0) {
            // ON CONFLICT, not a caught error: on PostgreSQL a failed INSERT aborts the whole
            // transaction, so the update after a lost race would fail too.
            int inserted = jdbc.update(
                    "INSERT INTO daily_steps (user_id, occurred_on, steps, reached_on, updated_at) VALUES (?, ?, ?, ?, ?) "
                            + "ON CONFLICT DO NOTHING",
                    userId, date, steps, reached ? today : null, now);
            if (inserted == 0) {
                jdbc.update(update, updateArgs);
            }
        }
        PointsResult paid = points.reconcile(userId, new ReconcileScope.StepsDay(userId, date));
        return new Write(new Day(date, steps, target, inWindow(date, today)), paid);
    }

    /** A day whose steps reached the target holds one {@code STEPS_TARGET} entry; any other day, none. */
    @Component
    public static class StepsDayCalculator implements ReconciliationCalculator<ReconcileScope.StepsDay> {

        public static final String SOURCE_TYPE = "STEPS_DAY";

        private final JdbcTemplate jdbc;
        private final PointsRuleConfigService ruleConfigs;
        private final com.dailyforge.nutrition.domain.TargetHistoryService targetHistory;

        public StepsDayCalculator(
                JdbcTemplate jdbc,
                PointsRuleConfigService ruleConfigs,
                com.dailyforge.nutrition.domain.TargetHistoryService targetHistory) {
            this.targetHistory = targetHistory;
            this.jdbc = jdbc;
            this.ruleConfigs = ruleConfigs;
        }

        static UUID sourceIdFor(UUID userId, LocalDate date) {
            return UUID.nameUUIDFromBytes(("steps-day:" + userId + ":" + date).getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public Class<ReconcileScope.StepsDay> scopeType() {
            return ReconcileScope.StepsDay.class;
        }

        @Override
        public String sourceType() {
            return SOURCE_TYPE;
        }

        @Override
        public List<DesiredEntry> desiredEntries(ReconcileScope.StepsDay scope) {
            var config = ruleConfigs.getSystemDefault(RULE_CODE);
            int amount = config.enabled() ? config.getInt("points") : 0;
            List<Integer> own = jdbc.queryForList(
                    "SELECT steps_target FROM user_settings WHERE user_id = ?", Integer.class, scope.userId());
            // The target the day had then, not today's.
            int target = targetHistory.targetOn(scope.userId(),
                    com.dailyforge.nutrition.domain.NutritionHistoryService.Metric.STEPS, scope.date(),
                    own.isEmpty() ? DEFAULT_TARGET : own.get(0));
            if (amount <= 0) {
                return List.of();
            }
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT steps, reached_on FROM daily_steps WHERE user_id = ? AND occurred_on = ?",
                    scope.userId(), scope.date());
            if (rows.isEmpty() || ((Number) rows.get(0).get("steps")).intValue() < target) {
                return List.of();
            }
            // Filled in late (owner decision): only reaching it on the day or the day after pays.
            LocalDate reachedOn = toDate(rows.get(0).get("reached_on"));
            if (reachedOn == null || reachedOn.isAfter(scope.date().plusDays(1))) {
                return List.of();
            }
            return List.of(new DesiredEntry(
                    scope.date(),
                    PointsCategory.ACTIVITY,
                    RULE_CODE,
                    amount,
                    SOURCE_TYPE,
                    sourceIdFor(scope.userId(), scope.date()),
                    "Steps target reached"));
        }

        private static LocalDate toDate(Object v) {
            if (v == null) {
                return null;
            }
            return v instanceof java.sql.Date d ? d.toLocalDate() : (LocalDate) v;
        }

        @Override
        public Set<UUID> sourceIdsInScope(ReconcileScope.StepsDay scope) {
            return Set.of(sourceIdFor(scope.userId(), scope.date()));
        }
    }
}
